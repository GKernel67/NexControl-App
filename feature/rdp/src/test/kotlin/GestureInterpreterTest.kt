import com.nexcontrol.core.model.RdpInputMode
import com.nexcontrol.feature.rdp.input.FrameAction
import com.nexcontrol.feature.rdp.input.GestureConfig
import com.nexcontrol.feature.rdp.input.GestureInterpreter
import com.nexcontrol.feature.rdp.input.InputFrame
import com.nexcontrol.feature.rdp.input.InputSource
import com.nexcontrol.feature.rdp.input.MouseButton
import com.nexcontrol.feature.rdp.input.PointerSink
import com.nexcontrol.feature.rdp.input.Touch
import com.nexcontrol.feature.rdp.input.Vec2
import com.nexcontrol.feature.rdp.input.Viewport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Recorded gesture sequences in, RDP pointer input out. */
class GestureInterpreterTest {
    private class FakeViewport : Viewport {
        override val desktopWidth = 2000
        override val desktopHeight = 1000
        override val scale = 0.5f // 1 view px = 2 desktop px
        val zooms = mutableListOf<Float>()
        val pans = mutableListOf<Pair<Float, Float>>()
        override fun toDesktop(viewX: Float, viewY: Float) = Vec2(viewX / scale, viewY / scale)
        override fun zoomBy(factor: Float, focusX: Float, focusY: Float) {
            zooms += factor
        }
        override fun panBy(dx: Float, dy: Float) {
            pans += dx to dy
        }
        override fun ensureVisible(desktopX: Float, desktopY: Float) = Unit
    }

    private class Recorder : PointerSink {
        val events = mutableListOf<String>()
        var cursor = Vec2(0f, 0f)
        var haptics = 0
        override fun move(x: Int, y: Int) {
            events += "move $x,$y"
        }
        override fun button(button: MouseButton, down: Boolean, x: Int, y: Int) {
            events += "${button.name.lowercase()} ${if (down) "down" else "up"} $x,$y"
        }
        override fun wheel(units: Int, horizontal: Boolean, x: Int, y: Int) {
            events += "${if (horizontal) "hwheel" else "wheel"} $units"
        }
        override fun cursorMoved(x: Float, y: Float) {
            cursor = Vec2(x, y)
        }
        override fun haptic() {
            haptics++
        }
        fun buttons() = events.filter { it.startsWith("left") || it.startsWith("right") || it.startsWith("middle") }
        fun wheelTotal() = events.filter { it.startsWith("wheel") }.sumOf { it.substringAfter(' ').toInt() }
    }

    private val viewport = FakeViewport()
    private val sink = Recorder()
    private val config = GestureConfig(touchSlopPx = 10f, wheelUnitsPerPx = 1f)

    private fun interpreter(mode: RdpInputMode) = GestureInterpreter(viewport, sink, config, mode).apply { setCursor(1000f, 500f) }

    private fun f(action: FrameAction, t: Long, vararg p: Pair<Float, Float>, changed: Int = 0, source: InputSource = InputSource.TOUCH) =
        InputFrame(action, t, p.mapIndexed { i, (x, y) -> Touch(i, x, y) }, changed, source)

    // --- Trackpad (mouse) mode ---

    @Test
    fun trackpadDragMovesTheCursorRelativelyWithoutClicking() {
        val g = interpreter(RdpInputMode.MOUSE)
        g.onFrame(f(FrameAction.DOWN, 0, 100f to 100f))
        for (i in 1..10) g.onFrame(f(FrameAction.MOVE, i * 16L, 100f + i * 5 to 100f))
        g.onFrame(f(FrameAction.UP, 200, 150f to 100f))
        // 50 view px slowly at scale 0.5 → 100 desktop px to the right; the finger position itself is irrelevant.
        assertEquals(1100f, sink.cursor.x, 0.5f)
        assertEquals(500f, sink.cursor.y, 0.5f)
        assertTrue(sink.buttons().isEmpty(), "dragging the trackpad must not click: ${sink.buttons()}")
    }

    @Test
    fun trackpadTapClicksAtTheCursorNotAtTheFinger() {
        val g = interpreter(RdpInputMode.MOUSE)
        g.onFrame(f(FrameAction.DOWN, 0, 300f to 300f))
        g.onFrame(f(FrameAction.UP, 80, 301f to 300f))
        assertEquals(listOf("left down 1000,500", "left up 1000,500"), sink.buttons())
    }

    @Test
    fun trackpadTwoFingerTapIsARightClick() {
        val g = interpreter(RdpInputMode.MOUSE)
        g.onFrame(f(FrameAction.DOWN, 0, 300f to 300f))
        g.onFrame(f(FrameAction.POINTER_DOWN, 10, 300f to 300f, 360f to 300f, changed = 1))
        g.onFrame(f(FrameAction.POINTER_UP, 90, 300f to 300f, 360f to 300f, changed = 1))
        g.onFrame(f(FrameAction.UP, 100, 300f to 300f))
        assertEquals(listOf("right down 1000,500", "right up 1000,500"), sink.buttons())
    }

    @Test
    fun trackpadTapThenHoldAndDragIsALeftDrag() {
        val g = interpreter(RdpInputMode.MOUSE)
        g.onFrame(f(FrameAction.DOWN, 0, 300f to 300f))
        g.onFrame(f(FrameAction.UP, 80, 300f to 300f))
        g.onFrame(f(FrameAction.DOWN, 200, 302f to 300f))
        for (i in 1..5) g.onFrame(f(FrameAction.MOVE, 200 + i * 16L, 302f + i * 10 to 300f))
        g.onFrame(f(FrameAction.UP, 400, 352f to 300f))
        val buttons = sink.buttons()
        assertEquals(listOf("left down", "left up", "left down", "left up"), buttons.map { it.substringBeforeLast(' ') })
        assertTrue(sink.cursor.x > 1050f, "the drag moved the cursor while the button was held")
    }

    @Test
    fun twoFingerDragScrollsProportionallyAndNaturally() {
        val g = interpreter(RdpInputMode.MOUSE)
        g.onFrame(f(FrameAction.DOWN, 0, 300f to 300f))
        g.onFrame(f(FrameAction.POINTER_DOWN, 10, 300f to 300f, 360f to 300f, changed = 1))
        for (i in 1..10) g.onFrame(f(FrameAction.MOVE, 10 + i * 16L, 300f to 300f + i * 20, 360f to 300f + i * 20))
        // Fingers moved down 200 px → content follows → wheel up (positive), 1 unit per px here.
        assertEquals(200, sink.wheelTotal())
        assertTrue(sink.events.count { it.startsWith("wheel") } >= 5, "smooth: many small deltas, not one notch")
        assertTrue(sink.buttons().isEmpty())

        val reversed = Recorder()
        val g2 = GestureInterpreter(viewport, reversed, config.copy(naturalScrolling = false), RdpInputMode.MOUSE)
        g2.onFrame(f(FrameAction.DOWN, 0, 300f to 300f))
        g2.onFrame(f(FrameAction.POINTER_DOWN, 10, 300f to 300f, 360f to 300f, changed = 1))
        for (i in 1..10) g2.onFrame(f(FrameAction.MOVE, 10 + i * 16L, 300f to 300f + i * 20, 360f to 300f + i * 20))
        assertEquals(-200, reversed.wheelTotal())
    }

    @Test
    fun pinchZoomsAndThreeFingersPan() {
        val g = interpreter(RdpInputMode.MOUSE)
        g.onFrame(f(FrameAction.DOWN, 0, 300f to 300f))
        g.onFrame(f(FrameAction.POINTER_DOWN, 10, 300f to 300f, 400f to 300f, changed = 1))
        for (i in 1..5) g.onFrame(f(FrameAction.MOVE, 10 + i * 16L, 300f - i * 20 to 300f, 400f + i * 20 to 300f))
        assertTrue(viewport.zooms.isNotEmpty() && viewport.zooms.all { it > 1f }, "spreading fingers zooms in")
        assertTrue(sink.events.none { it.startsWith("wheel") }, "a pinch is not a scroll")

        val pans = Recorder()
        val panViewport = FakeViewport()
        val g3 = GestureInterpreter(panViewport, pans, config, RdpInputMode.MOUSE)
        g3.onFrame(f(FrameAction.DOWN, 0, 300f to 300f))
        g3.onFrame(f(FrameAction.POINTER_DOWN, 5, 300f to 300f, 350f to 300f, changed = 1))
        g3.onFrame(f(FrameAction.POINTER_DOWN, 10, 300f to 300f, 350f to 300f, 400f to 300f, changed = 2))
        g3.onFrame(f(FrameAction.MOVE, 30, 300f to 350f, 350f to 350f, 400f to 350f))
        assertEquals(listOf(0f to 50f), panViewport.pans)
        assertTrue(pans.events.none { it.startsWith("wheel") || it.contains("down") })
    }

    @Test
    fun slowMovesAccumulateSubPixelPrecisely() {
        val g = GestureInterpreter(viewport, sink, config, RdpInputMode.MOUSE)
        g.setCursor(1000f, 500f)
        g.onFrame(f(FrameAction.DOWN, 0, 100f to 100f))
        g.onFrame(f(FrameAction.MOVE, 16, 111f to 100f)) // leaves the slop
        val start = sink.cursor.x
        for (i in 1..40) g.onFrame(f(FrameAction.MOVE, 16 + i * 16L, 111f + i * 0.1f to 100f))
        // 40 × 0.1 view px = 4 view px = 8 desktop px, even though each step is a fraction of a pixel.
        assertEquals(start + 8f, sink.cursor.x, 0.3f)
    }

    @Test
    fun fastSwipesAccelerate() {
        val slow = Recorder()
        val gs = GestureInterpreter(viewport, slow, config, RdpInputMode.MOUSE).apply { setCursor(0f, 500f) }
        gs.onFrame(f(FrameAction.DOWN, 0, 0f to 0f))
        for (i in 1..20) gs.onFrame(f(FrameAction.MOVE, i * 16L, i * 5f to 0f)) // 0.3 px/ms
        val fast = Recorder()
        val gf = GestureInterpreter(viewport, fast, config, RdpInputMode.MOUSE).apply { setCursor(0f, 500f) }
        gf.onFrame(f(FrameAction.DOWN, 0, 0f to 0f))
        for (i in 1..4) gf.onFrame(f(FrameAction.MOVE, i * 4L, i * 25f to 0f)) // 6 px/ms, same 100 px
        assertTrue(fast.cursor.x > slow.cursor.x * 1.5f, "fast ${fast.cursor.x} vs slow ${slow.cursor.x}")
    }

    // --- Touch mode ---

    @Test
    fun touchTapClicksWhereTheFingerIs() {
        val g = interpreter(RdpInputMode.TOUCH)
        g.onFrame(f(FrameAction.DOWN, 0, 300f to 200f))
        g.onFrame(f(FrameAction.UP, 60, 300f to 200f))
        assertEquals(listOf("left down 600,400", "left up 600,400"), sink.buttons())
    }

    @Test
    fun touchLongPressIsARightClickWithHaptic() {
        val g = interpreter(RdpInputMode.TOUCH)
        g.onFrame(f(FrameAction.DOWN, 0, 300f to 200f))
        g.onLongPressTimeout(500)
        g.onFrame(f(FrameAction.UP, 700, 300f to 200f))
        assertEquals(listOf("right down 600,400", "right up 600,400"), sink.buttons())
        assertEquals(1, sink.haptics)
    }

    @Test
    fun touchDragIsALeftDragFromWhereTheFingerStarted() {
        val g = interpreter(RdpInputMode.TOUCH)
        g.onFrame(f(FrameAction.DOWN, 0, 100f to 100f))
        g.onFrame(f(FrameAction.MOVE, 16, 130f to 100f))
        g.onFrame(f(FrameAction.MOVE, 32, 160f to 120f))
        g.onFrame(f(FrameAction.UP, 48, 160f to 120f))
        assertEquals(listOf("left down 200,200", "left up 320,240"), sink.buttons())
        assertTrue(sink.events.indexOf("left down 200,200") < sink.events.indexOf("move 320,240"))
    }

    @Test
    fun aSecondFingerDuringADragNeverLeavesTheButtonDown() {
        val g = interpreter(RdpInputMode.TOUCH)
        g.onFrame(f(FrameAction.DOWN, 0, 100f to 100f))
        g.onFrame(f(FrameAction.MOVE, 16, 140f to 100f))
        g.onFrame(f(FrameAction.POINTER_DOWN, 20, 140f to 100f, 200f to 100f, changed = 1))
        g.onFrame(f(FrameAction.POINTER_UP, 40, 140f to 100f, 200f to 100f, changed = 1))
        g.onFrame(f(FrameAction.UP, 60, 140f to 100f))
        val buttons = sink.buttons()
        assertEquals(buttons.count { it.contains("down") }, buttons.count { it.contains("up") })
    }

    @Test
    fun cancelReleasesHeldButtons() {
        val g = interpreter(RdpInputMode.TOUCH)
        g.onFrame(f(FrameAction.DOWN, 0, 100f to 100f))
        g.onFrame(f(FrameAction.MOVE, 16, 140f to 100f))
        g.onFrame(f(FrameAction.CANCEL, 20, 140f to 100f))
        assertEquals("left up", sink.buttons().last().substringBeforeLast(' '))
    }

    // --- Physical mouse and stylus ---

    @Test
    fun physicalMouseHoversClicksAndScrolls() {
        val g = interpreter(RdpInputMode.MOUSE)
        g.onFrame(f(FrameAction.HOVER_MOVE, 0, 50f to 60f, source = InputSource.MOUSE))
        g.onFrame(InputFrame(FrameAction.BUTTON_PRESS, 10, listOf(Touch(0, 50f, 60f)), source = InputSource.MOUSE, button = MouseButton.RIGHT))
        g.onFrame(InputFrame(FrameAction.BUTTON_RELEASE, 20, listOf(Touch(0, 50f, 60f)), source = InputSource.MOUSE, button = MouseButton.RIGHT))
        g.onFrame(InputFrame(FrameAction.SCROLL, 30, listOf(Touch(0, 50f, 60f)), source = InputSource.MOUSE, scrollVertical = -1f, scrollHorizontal = 1f))
        assertTrue(sink.events.contains("move 100,120"))
        assertEquals(listOf("right down 100,120", "right up 100,120"), sink.buttons())
        assertTrue(sink.events.contains("wheel -120"))
        assertTrue(sink.events.contains("hwheel 120"))
    }

    @Test
    fun capturedMouseMovesRelatively() {
        val g = interpreter(RdpInputMode.MOUSE)
        g.onFrame(InputFrame(FrameAction.MOVE, 0, listOf(Touch(0, 7f, -3f)), source = InputSource.MOUSE, relative = true))
        assertEquals(Vec2(1007f, 497f), sink.cursor)
    }

    @Test
    fun stylusHoverMovesAndTouchDrags() {
        val g = interpreter(RdpInputMode.MOUSE)
        g.onFrame(f(FrameAction.HOVER_MOVE, 0, 10f to 10f, source = InputSource.STYLUS))
        g.onFrame(f(FrameAction.DOWN, 10, 10f to 10f, source = InputSource.STYLUS))
        g.onFrame(f(FrameAction.MOVE, 20, 20f to 10f, source = InputSource.STYLUS))
        g.onFrame(f(FrameAction.UP, 30, 20f to 10f, source = InputSource.STYLUS))
        assertEquals(listOf("left down 20,20", "left up 40,20"), sink.buttons())
    }
}
