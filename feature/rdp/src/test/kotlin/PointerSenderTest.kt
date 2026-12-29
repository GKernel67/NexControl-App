import com.nexcontrol.feature.rdp.input.MouseButton
import com.nexcontrol.feature.rdp.input.PointerSender
import com.nexcontrol.protocol.freerdp.PointerFlags
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PointerSenderTest {
    private val sent = mutableListOf<Triple<Int, Int, Int>>()
    private var frameRequests = 0
    private val sender = PointerSender(send = { x, y, f -> sent += Triple(x, y, f) }, requestFrame = { frameRequests++ })

    @Test
    fun movesWithinAFrameCollapseToTheNewestPosition() {
        for (i in 1..20) sender.move(i, i * 2)
        assertEquals(0, sent.size)
        assertEquals(1, frameRequests)
        sender.flush()
        assertEquals(listOf(Triple(20, 40, PointerFlags.MOVE)), sent)
        sender.flush()
        assertEquals(1, sent.size, "nothing pending, nothing sent")
    }

    @Test
    fun buttonsAreNeverDroppedAndFollowTheirPosition() {
        sender.move(5, 5)
        sender.move(10, 10)
        sender.button(MouseButton.LEFT, true, 10, 10)
        sender.move(11, 11)
        sender.move(30, 40)
        sender.button(MouseButton.LEFT, false, 30, 40)
        assertEquals(
            listOf(
                Triple(10, 10, PointerFlags.MOVE),
                Triple(10, 10, PointerFlags.LEFT or PointerFlags.DOWN),
                Triple(30, 40, PointerFlags.MOVE),
                Triple(30, 40, PointerFlags.LEFT),
            ),
            sent,
        )
    }

    @Test
    fun repeatedPositionsAreNotResent() {
        sender.move(3, 3)
        sender.flush()
        sender.move(3, 3)
        sender.flush()
        assertEquals(1, sent.size)
    }

    @Test
    fun wheelUsesNineBitTwosComplementAndSplitsLargeDeltas() {
        assertEquals(PointerFlags.WHEEL_UP, PointerSender.wheelFlags(120, horizontal = false))
        assertEquals(PointerFlags.WHEEL_DOWN, PointerSender.wheelFlags(-120, horizontal = false))
        assertEquals(PointerFlags.HWHEEL or 0x0005, PointerSender.wheelFlags(5, horizontal = true))
        assertFailsWith<IllegalArgumentException> { PointerSender.wheelFlags(300, horizontal = false) }
        sender.wheel(600, horizontal = false, x = 1, y = 2)
        val rotations = sent.map { it.third and 0x1FF }
        assertEquals(listOf(255, 255, 90), rotations)
    }
}
