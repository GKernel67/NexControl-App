import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nexcontrol.core.model.RdpInputMode
import com.nexcontrol.feature.rdp.input.GestureConfig
import com.nexcontrol.feature.rdp.input.GestureInterpreter
import com.nexcontrol.feature.rdp.input.MouseButton
import com.nexcontrol.feature.rdp.input.PointerSender
import com.nexcontrol.feature.rdp.input.PointerSink
import com.nexcontrol.feature.rdp.input.Vec2
import com.nexcontrol.feature.rdp.input.Viewport
import com.nexcontrol.feature.rdp.input.toInputFrame
import com.nexcontrol.protocol.freerdp.PointerFlags
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Recorded Android MotionEvents in, RDP pointer PDUs (x, y, TS_POINTER_EVENT flags) out — the whole input path. */
@RunWith(AndroidJUnit4::class)
class MotionEventPipelineTest {
    private class Desktop : Viewport {
        override val desktopWidth = 1920
        override val desktopHeight = 1080
        override val scale = 0.5f
        override fun toDesktop(viewX: Float, viewY: Float) = Vec2(viewX / scale, viewY / scale)
        override fun zoomBy(factor: Float, focusX: Float, focusY: Float) = Unit
        override fun panBy(dx: Float, dy: Float) = Unit
        override fun ensureVisible(desktopX: Float, desktopY: Float) = Unit
    }

    private val pdus = mutableListOf<Triple<Int, Int, Int>>()
    private val sender = PointerSender(send = { x, y, f -> pdus += Triple(x, y, f) }, requestFrame = {})
    private val sink = object : PointerSink {
        override fun move(x: Int, y: Int) = sender.move(x, y)
        override fun button(button: MouseButton, down: Boolean, x: Int, y: Int) = sender.button(button, down, x, y)
        override fun wheel(units: Int, horizontal: Boolean, x: Int, y: Int) = sender.wheel(units, horizontal, x, y)
        override fun cursorMoved(x: Float, y: Float) = Unit
        override fun haptic() = Unit
    }

    private fun interpreter(mode: RdpInputMode) =
        GestureInterpreter(Desktop(), sink, GestureConfig(touchSlopPx = 10f), mode).apply { setCursor(960f, 540f) }

    private fun event(
        action: Int,
        time: Long,
        vararg points: Pair<Float, Float>,
        source: Int = InputDevice.SOURCE_TOUCHSCREEN,
        tool: Int = MotionEvent.TOOL_TYPE_FINGER,
        vscroll: Float = 0f,
    ): MotionEvent {
        val properties = Array(points.size) { i ->
            MotionEvent.PointerProperties().apply {
                id = i
                toolType = tool
            }
        }
        val coords = Array(points.size) { i ->
            MotionEvent.PointerCoords().apply {
                x = points[i].first
                y = points[i].second
                pressure = 1f
                size = 1f
                setAxisValue(MotionEvent.AXIS_VSCROLL, vscroll)
            }
        }
        return MotionEvent.obtain(0, time, action, points.size, properties, coords, 0, 0, 1f, 1f, 0, 0, source, 0)
    }

    private fun GestureInterpreter.feed(event: MotionEvent) {
        event.toInputFrame()?.let(::onFrame)
        event.recycle()
    }

    private fun pointerAction(action: Int, index: Int) = action or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)

    @Test
    fun touchTapIsAMoveThenALeftClickAtTheFinger() {
        val g = interpreter(RdpInputMode.TOUCH)
        g.feed(event(MotionEvent.ACTION_DOWN, 0, 100f to 50f))
        g.feed(event(MotionEvent.ACTION_UP, 60, 100f to 50f))
        assertEquals(
            listOf(
                Triple(200, 100, PointerFlags.MOVE),
                Triple(200, 100, PointerFlags.LEFT or PointerFlags.DOWN),
                Triple(200, 100, PointerFlags.LEFT),
            ),
            pdus,
        )
    }

    @Test
    fun trackpadTwoFingerTapIsARightClickAtTheCursor() {
        val g = interpreter(RdpInputMode.MOUSE)
        g.feed(event(MotionEvent.ACTION_DOWN, 0, 300f to 300f))
        g.feed(event(pointerAction(MotionEvent.ACTION_POINTER_DOWN, 1), 10, 300f to 300f, 360f to 300f))
        g.feed(event(pointerAction(MotionEvent.ACTION_POINTER_UP, 1), 90, 300f to 300f, 360f to 300f))
        g.feed(event(MotionEvent.ACTION_UP, 100, 300f to 300f))
        assertEquals(
            listOf(
                Triple(960, 540, PointerFlags.RIGHT or PointerFlags.DOWN),
                Triple(960, 540, PointerFlags.RIGHT),
            ),
            pdus.filter { it.third != PointerFlags.MOVE },
        )
    }

    @Test
    fun trackpadDragSendsOnlyMovesAndCoalescesThemPerFrame() {
        val g = interpreter(RdpInputMode.MOUSE)
        g.feed(event(MotionEvent.ACTION_DOWN, 0, 100f to 100f))
        for (i in 1..10) g.feed(event(MotionEvent.ACTION_MOVE, i * 4L, 100f + i * 3 to 100f))
        assertTrue(pdus.isEmpty(), "moves wait for the display frame: $pdus")
        sender.flush()
        g.feed(event(MotionEvent.ACTION_UP, 60, 130f to 100f))
        sender.flush()
        assertEquals(1, pdus.size, "one move per frame, no clicks: $pdus")
        assertEquals(PointerFlags.MOVE, pdus.single().third)
        assertTrue(pdus.single().first > 960, "moved right")
    }

    @Test
    fun mouseWheelBecomesOneNotchUp() {
        val g = interpreter(RdpInputMode.MOUSE)
        g.feed(event(MotionEvent.ACTION_SCROLL, 0, 50f to 60f, source = InputDevice.SOURCE_MOUSE, tool = MotionEvent.TOOL_TYPE_MOUSE, vscroll = 1f))
        assertEquals(Triple(100, 120, PointerFlags.MOVE), pdus.first())
        assertEquals(Triple(100, 120, PointerFlags.WHEEL_UP), pdus.last())
    }

    @Test
    fun stylusTouchDragsWithTheLeftButton() {
        val g = interpreter(RdpInputMode.MOUSE)
        g.feed(event(MotionEvent.ACTION_DOWN, 0, 10f to 10f, tool = MotionEvent.TOOL_TYPE_STYLUS))
        g.feed(event(MotionEvent.ACTION_MOVE, 16, 40f to 10f, tool = MotionEvent.TOOL_TYPE_STYLUS))
        g.feed(event(MotionEvent.ACTION_UP, 32, 40f to 10f, tool = MotionEvent.TOOL_TYPE_STYLUS))
        val buttons = pdus.filter { it.third != PointerFlags.MOVE }
        assertEquals(
            listOf(Triple(20, 20, PointerFlags.LEFT or PointerFlags.DOWN), Triple(80, 20, PointerFlags.LEFT)),
            buttons,
        )
    }
}
