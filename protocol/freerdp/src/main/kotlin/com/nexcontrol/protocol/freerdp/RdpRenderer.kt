package com.nexcontrol.protocol.freerdp

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.view.Choreographer
import android.view.Surface
import com.nexcontrol.core.logging.NexLog
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Where the desktop is drawn in the view: desktop pixel (0,0) at [originX],[originY], [scale] view px per desktop
 * px. The pointer image is drawn at [cursorScale] view px per image px.
 */
data class ViewTransform(
    val scale: Float = 0f,
    val originX: Float = 0f,
    val originY: Float = 0f,
    val viewWidth: Int = 0,
    val viewHeight: Int = 0,
    val cursorScale: Float = 1f,
)

/**
 * Presents FreeRDP's framebuffer, and the local pointer, on a SurfaceView with OpenGL ES.
 *
 * FreeRDP reports changed rectangles ([invalidate], any thread). A dedicated render thread keeps the desktop in a
 * GL texture: at most once per display frame (Choreographer) it uploads only the merged changed rectangle and
 * draws the texture with the view's zoom and pan ([setTransform]) and the pointer on top ([setCursor],
 * [setCursorPosition]). Zooming, panning and moving the pointer are a GPU redraw and never an upload, and the
 * app's own window does not redraw at all while you drag or move the pointer. Frames go straight to the system
 * compositor. Every frame is complete (the whole texture is drawn), so the surface runs non-blocking: a frame the
 * display has not shown yet is simply replaced by the newer one, and the render thread never waits for it.
 * While [paused] (the view is not visible) nothing is drawn; changes accumulate until it is shown again.
 */
class RdpRenderer(private val instance: Long, private val onDrawn: (drawNanos: Long) -> Unit = {}) {
    private val thread = HandlerThread("rdp-render", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val handler = Handler(thread.looper)
    private val lock = Any()

    // Guarded by lock.
    private val dirty = DirtyRegion()
    private var transform = ViewTransform()
    private var cursor: PointerShape? = null
    private var cursorX = 0f
    private var cursorY = 0f
    private var redraw = false
    private var cursorImageChanged = false

    // Render thread only.
    private var frameScheduled = false
    private var target: GlTarget? = null
    private var choreographer: Choreographer? = null
    private val frameInfo = IntArray(FRAME_INFO_SIZE)
    private var glErrorLogged = false
    private var unsettledFrames = 0

    @Volatile
    private var released = false

    /** True while the view is not visible: no drawing, changes accumulate. */
    @Volatile
    var paused = false
        set(value) {
            field = value
            if (!value) requestFrame()
        }

    private val frameCallback = Choreographer.FrameCallback {
        frameScheduled = false
        drawFrame()
    }

    init {
        handler.post { choreographer = Choreographer.getInstance() }
    }

    /** A changed desktop rectangle (FreeRDP thread). */
    fun invalidate(x: Int, y: Int, width: Int, height: Int) {
        synchronized(lock) { dirty.add(x, y, x + width, y + height) }
        requestFrame()
    }

    /** Redraw everything (new surface, desktop resized). */
    fun invalidateAll() = invalidate(0, 0, FULL, FULL)

    /** The view's zoom and pan changed (UI thread): redraw without uploading anything. */
    fun setTransform(value: ViewTransform) = changed {
        if (transform == value) return@changed false
        transform = value
        true
    }

    /** The pointer image ([image] null: no pointer is drawn). */
    fun setCursor(image: PointerShape?) = changed {
        if (cursor === image) return@changed false
        cursor = image
        cursorImageChanged = true
        true
    }

    /** The pointer position in desktop pixels (UI thread): drawn on the next display frame. */
    fun setCursorPosition(x: Float, y: Float) = changed {
        if (cursorX == x && cursorY == y) return@changed false
        cursorX = x
        cursorY = y
        cursor != null
    }

    private inline fun changed(block: () -> Boolean) {
        val needsFrame = synchronized(lock) {
            val result = block()
            if (result) redraw = true
            result
        }
        if (needsFrame) requestFrame()
    }

    /** Starts presenting into [surface] (UI thread, from surfaceCreated). */
    fun attach(surface: Surface) {
        handler.post {
            if (released) return@post
            detachNow()
            target = GlTarget.create(surface)
            if (target == null) {
                NexLog.w(TAG) { "OpenGL ES setup failed; nothing can be shown" }
                return@post
            }
            synchronized(lock) { cursorImageChanged = true }
            invalidateAll()
        }
    }

    /**
     * Stops presenting into [surface] (UI thread, from surfaceDestroyed). Returns once the render thread no longer
     * uses it: the surface becomes invalid when surfaceDestroyed returns.
     */
    fun detach(surface: Surface) {
        val done = CountDownLatch(1)
        val posted = handler.post {
            if (target?.surface === surface) detachNow()
            done.countDown()
        }
        if (posted && !done.await(DETACH_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            NexLog.w(TAG) { "Render thread did not release the surface in time" }
        }
    }

    fun release() {
        released = true
        handler.post {
            detachNow()
            thread.quitSafely()
        }
    }

    private fun requestFrame() {
        handler.post {
            if (frameScheduled || released) return@post
            val c = choreographer ?: return@post
            frameScheduled = true
            c.postFrameCallback(frameCallback)
        }
    }

    private fun drawFrame() {
        val gl = target ?: return
        if (paused || released) return
        var boxes: List<DirtyRegion.Box>
        val view: ViewTransform
        val pointer: PointerShape?
        val pointerX: Float
        val pointerY: Float
        val newPointerImage: Boolean
        synchronized(lock) {
            if (dirty.isEmpty && !redraw) return
            boxes = dirty.take()
            redraw = false
            view = transform
            pointer = cursor
            pointerX = cursorX
            pointerY = cursorY
            newPointerImage = cursorImageChanged
            cursorImageChanged = false
        }
        val start = SystemClock.elapsedRealtimeNanos()
        if (!NexRdpBridge.nativeFrameInfo(instance, frameInfo)) {
            // No framebuffer yet (connecting): keep the areas for when there is one.
            keepDirty(boxes)
            return
        }
        val width = frameInfo[0]
        val height = frameInfo[1]
        if (width != gl.textureWidth || height != gl.textureHeight) {
            gl.allocate(width, height)
            boxes = listOf(DirtyRegion.Box(0, 0, width, height))
        }
        if (boxes.isNotEmpty()) gl.bindDesktopTexture()
        for ((index, b) in boxes.withIndex()) {
            when (NexRdpBridge.nativeUpload(instance, b.left, b.top, b.width, b.height, gl.textureWidth, gl.textureHeight)) {
                NexRdpBridge.UPLOAD_RESIZED -> {
                    invalidateAll()
                    return
                }
                NexRdpBridge.UPLOAD_NOT_READY -> {
                    keepDirty(boxes.drop(index))
                    return
                }
            }
        }
        if (newPointerImage) gl.setPointerShape(pointer?.bitmap)
        val sizeSettled = gl.draw(view, swapRedBlue = frameInfo[2] == 1)
        if (pointer != null) gl.drawCursor(view, pointerX, pointerY, pointer.hotX, pointer.hotY)
        if (!glErrorLogged) {
            val error = GLES20.glGetError()
            if (error != GLES20.GL_NO_ERROR) {
                glErrorLogged = true
                NexLog.w(TAG) { "OpenGL error 0x%x while drawing the desktop".format(error) }
            }
        }
        if (gl.swap()) onDrawn(SystemClock.elapsedRealtimeNanos() - start)
        unsettledFrames = if (sizeSettled) 0 else unsettledFrames + 1
        if (!sizeSettled && unsettledFrames <= MAX_UNSETTLED_FRAMES) {
            // The surface was resized (rotation) but EGL still reported the old buffer size: draw again once the
            // new size applies, otherwise the last frame would stay stretched.
            synchronized(lock) { redraw = true }
            requestFrame()
        }
    }

    private fun keepDirty(boxes: List<DirtyRegion.Box>) {
        if (boxes.isEmpty()) return
        synchronized(lock) { boxes.forEach(dirty::add) }
    }

    private fun detachNow() {
        target?.release()
        target = null
    }

    /** An EGL window surface on the session view's Surface and the GL objects that draw the desktop. */
    private class GlTarget private constructor(
        val surface: Surface,
        private val display: EGLDisplay,
        private val context: EGLContext,
        private val eglSurface: EGLSurface,
    ) {
        var textureWidth = 0
            private set
        var textureHeight = 0
            private set
        private val desktopTexture = newTexture()
        private val cursorTexture = newTexture()
        private var cursorWidth = 0
        private var cursorHeight = 0
        private val desktopProgram = Program(DESKTOP_FRAGMENT_SHADER)
        private val cursorProgram = Program(CURSOR_FRAGMENT_SHADER)
        private val uSwap = GLES20.glGetUniformLocation(desktopProgram.id, "uSwap")
        private val vertices: FloatBuffer =
            ByteBuffer.allocateDirect(VERTEX_FLOATS * FLOAT_BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer()
        private val size = IntArray(1)
        private var surfaceWidth = 0
        private var surfaceHeight = 0

        /** (Re)creates the desktop texture; its contents are uploaded next. */
        fun allocate(width: Int, height: Int) {
            bindDesktopTexture()
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
            textureWidth = width
            textureHeight = height
        }

        /** The native upload writes into the bound texture. */
        fun bindDesktopTexture() = GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, desktopTexture)

        fun setPointerShape(bitmap: Bitmap?) {
            if (bitmap == null || bitmap.isRecycled) {
                cursorWidth = 0
                cursorHeight = 0
                return
            }
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, cursorTexture)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
            cursorWidth = bitmap.width
            cursorHeight = bitmap.height
        }

        /** Draws the desktop; returns false while the surface size does not match the view yet (being resized). */
        fun draw(view: ViewTransform, swapRedBlue: Boolean): Boolean {
            surfaceWidth = surfaceSize(EGL14.EGL_WIDTH)
            surfaceHeight = surfaceSize(EGL14.EGL_HEIGHT)
            GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight)
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            val settled = surfaceWidth == view.viewWidth && surfaceHeight == view.viewHeight
            if (!visible(view)) return settled
            GLES20.glDisable(GLES20.GL_BLEND)
            GLES20.glUseProgram(desktopProgram.id)
            GLES20.glUniform1f(uSwap, if (swapRedBlue) 1f else 0f)
            quad(
                view,
                desktopProgram,
                desktopTexture,
                view.originX,
                view.originY,
                view.originX + textureWidth * view.scale,
                view.originY + textureHeight * view.scale,
            )
            return settled
        }

        fun drawCursor(view: ViewTransform, x: Float, y: Float, hotX: Int, hotY: Int) {
            if (!visible(view) || cursorWidth == 0) return
            val left = view.originX + x * view.scale - hotX * view.cursorScale
            val top = view.originY + y * view.scale - hotY * view.cursorScale
            // Android bitmaps are premultiplied.
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            GLES20.glUseProgram(cursorProgram.id)
            quad(view, cursorProgram, cursorTexture, left, top, left + cursorWidth * view.cursorScale, top + cursorHeight * view.cursorScale)
            GLES20.glDisable(GLES20.GL_BLEND)
        }

        fun swap(): Boolean = EGL14.eglSwapBuffers(display, eglSurface)

        fun release() {
            GLES20.glDeleteTextures(2, intArrayOf(desktopTexture, cursorTexture), 0)
            GLES20.glDeleteProgram(desktopProgram.id)
            GLES20.glDeleteProgram(cursorProgram.id)
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, eglSurface)
            EGL14.eglDestroyContext(display, context)
        }

        private fun visible(view: ViewTransform) =
            view.scale > 0f && view.viewWidth > 0 && view.viewHeight > 0 && surfaceWidth > 0 && surfaceHeight > 0

        /** Draws [texture] into the view rectangle left..right × top..bottom (view pixels). */
        private fun quad(view: ViewTransform, program: Program, texture: Int, left: Float, top: Float, right: Float, bottom: Float) {
            val kx = surfaceWidth / view.viewWidth.toFloat()
            val ky = surfaceHeight / view.viewHeight.toFloat()
            val l = left * kx / surfaceWidth * 2f - 1f
            val r = right * kx / surfaceWidth * 2f - 1f
            val t = 1f - top * ky / surfaceHeight * 2f
            val b = 1f - bottom * ky / surfaceHeight * 2f
            vertices.clear()
            vertices.put(l).put(t).put(0f).put(0f)
            vertices.put(l).put(b).put(0f).put(1f)
            vertices.put(r).put(t).put(1f).put(0f)
            vertices.put(r).put(b).put(1f).put(1f)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            vertices.position(0)
            GLES20.glVertexAttribPointer(program.aPosition, 2, GLES20.GL_FLOAT, false, STRIDE_BYTES, vertices)
            GLES20.glEnableVertexAttribArray(program.aPosition)
            vertices.position(2)
            GLES20.glVertexAttribPointer(program.aTexCoord, 2, GLES20.GL_FLOAT, false, STRIDE_BYTES, vertices)
            GLES20.glEnableVertexAttribArray(program.aTexCoord)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, VERTICES)
        }

        private fun surfaceSize(what: Int): Int {
            EGL14.eglQuerySurface(display, eglSurface, what, size, 0)
            return size[0]
        }

        private class Program(fragmentShader: String) {
            val id: Int = GLES20.glCreateProgram().also { program ->
                GLES20.glAttachShader(program, compile(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER))
                GLES20.glAttachShader(program, compile(GLES20.GL_FRAGMENT_SHADER, fragmentShader))
                GLES20.glLinkProgram(program)
                val status = IntArray(1)
                GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
                if (status[0] == 0) NexLog.w(TAG) { "Shader program failed to link: ${GLES20.glGetProgramInfoLog(program)}" }
            }
            val aPosition = GLES20.glGetAttribLocation(id, "aPosition")
            val aTexCoord = GLES20.glGetAttribLocation(id, "aTexCoord")

            private fun compile(type: Int, source: String): Int {
                val shader = GLES20.glCreateShader(type)
                GLES20.glShaderSource(shader, source.trimIndent())
                GLES20.glCompileShader(shader)
                val status = IntArray(1)
                GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
                if (status[0] == 0) NexLog.w(TAG) { "Shader failed to compile: ${GLES20.glGetShaderInfoLog(shader)}" }
                return shader
            }
        }

        companion object {
            /** Creates an OpenGL ES 2 context (all the drawing needs) and a window surface on [surface]. */
            fun create(surface: Surface): GlTarget? {
                val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
                val version = IntArray(2)
                if (display == EGL14.EGL_NO_DISPLAY || !EGL14.eglInitialize(display, version, 0, version, 1)) return null
                val config = chooseConfig(display) ?: return null
                val context = EGL14.eglCreateContext(
                    display,
                    config,
                    EGL14.EGL_NO_CONTEXT,
                    intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE),
                    0,
                )
                if (context == EGL14.EGL_NO_CONTEXT) return null
                val eglSurface = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
                if (eglSurface == EGL14.EGL_NO_SURFACE) {
                    EGL14.eglDestroyContext(display, context)
                    return null
                }
                if (!EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)) {
                    EGL14.eglDestroySurface(display, eglSurface)
                    EGL14.eglDestroyContext(display, context)
                    return null
                }
                // Non-blocking queue: a frame the display has not shown yet is replaced by the newer one.
                EGL14.eglSwapInterval(display, 0)
                return GlTarget(surface, display, context, eglSurface)
            }

            private fun chooseConfig(display: EGLDisplay): EGLConfig? {
                val attributes = intArrayOf(
                    EGL14.EGL_RED_SIZE, 8,
                    EGL14.EGL_GREEN_SIZE, 8,
                    EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                    EGL14.EGL_NONE,
                )
                val configs = arrayOfNulls<EGLConfig>(1)
                val count = IntArray(1)
                if (!EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0) || count[0] == 0) return null
                return configs[0]
            }

            private fun newTexture(): Int {
                val ids = IntArray(1)
                GLES20.glGenTextures(1, ids, 0)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
                return ids[0]
            }

            const val VERTICES = 4
            const val VERTEX_FLOATS = 16
            const val FLOAT_BYTES = 4
            const val STRIDE_BYTES = 4 * FLOAT_BYTES

            const val VERTEX_SHADER = """
                attribute vec2 aPosition;
                attribute vec2 aTexCoord;
                varying vec2 vTexCoord;
                void main() {
                    vTexCoord = aTexCoord;
                    gl_Position = vec4(aPosition, 0.0, 1.0);
                }
            """

            // highp texture coordinates: mediump cannot address every texel of a 2000+ pixel wide desktop.
            const val DESKTOP_FRAGMENT_SHADER = """
                #ifdef GL_FRAGMENT_PRECISION_HIGH
                precision highp float;
                #else
                precision mediump float;
                #endif
                varying vec2 vTexCoord;
                uniform sampler2D uTexture;
                uniform float uSwap;
                void main() {
                    vec3 c = texture2D(uTexture, vTexCoord).rgb;
                    gl_FragColor = vec4(mix(c, c.bgr, uSwap), 1.0);
                }
            """

            const val CURSOR_FRAGMENT_SHADER = """
                precision mediump float;
                varying vec2 vTexCoord;
                uniform sampler2D uTexture;
                void main() {
                    gl_FragColor = texture2D(uTexture, vTexCoord);
                }
            """
        }
    }

    private companion object {
        const val TAG = "RdpRenderer"

        /** Larger than any desktop; the native side clamps to the framebuffer. */
        const val FULL = 1 shl 16
        const val FRAME_INFO_SIZE = 3
        const val DETACH_TIMEOUT_MS = 2_000L

        /** Redraws while a resized surface still reports its old size (a few frames at most). */
        const val MAX_UNSETTLED_FRAMES = 10
    }
}
