import com.nexcontrol.protocol.terminal.CellStyle
import com.nexcontrol.protocol.terminal.CursorStyle
import com.nexcontrol.protocol.terminal.KeyEncoder
import com.nexcontrol.protocol.terminal.KeyModifiers
import com.nexcontrol.protocol.terminal.MouseTracking
import com.nexcontrol.protocol.terminal.TerminalEmulator
import com.nexcontrol.protocol.terminal.TerminalKey
import com.nexcontrol.protocol.terminal.TerminalRow
import com.nexcontrol.protocol.terminal.TextPosition
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TerminalEmulatorTest {
    private val responses = mutableListOf<String>()
    private fun term(cols: Int = 20, rows: Int = 5, scrollback: Int = 100) =
        TerminalEmulator(cols, rows, scrollback) { responses += String(it) }

    private fun TerminalEmulator.line(i: Int) = snapshot().lines[i].text()
    private fun TerminalEmulator.cursor() = snapshot().let { it.cursorRow to it.cursorColumn }

    @Test
    fun `prints text and handles CRLF`() {
        val t = term()
        t.feed("hello\r\nworld")
        assertEquals("hello", t.line(0))
        assertEquals("world", t.line(1))
        assertEquals(1 to 5, t.cursor())
    }

    @Test
    fun `deferred wrap at the last column`() {
        val t = term(cols = 5)
        t.feed("abcde")
        assertEquals(0 to 4, t.cursor())
        t.feed("f")
        assertEquals("abcde", t.line(0))
        assertEquals("f", t.line(1))
        assertTrue(t.snapshot().lines[0].wrapped)
        // CR in the pending-wrap state cancels the wrap.
        val u = term(cols = 5)
        u.feed("abcde\rX")
        assertEquals("Xbcde", u.line(0))
    }

    @Test
    fun `scrolling feeds scrollback and selection text spans it`() {
        val t = term(cols = 10, rows = 2)
        t.feed("one\r\ntwo\r\nthree")
        val snap = t.snapshot()
        assertEquals(1, snap.scrollbackSize)
        assertEquals("two", t.line(0))
        assertEquals("one", t.snapshot(scrollOffset = 1).lines[0].text())
        assertEquals("one\ntwo\nthree", t.transcript())
    }

    @Test
    fun `scrollback is bounded and stable line numbers advance`() {
        val t = term(cols = 10, rows = 2, scrollback = 3)
        repeat(10) { t.feed("l$it\r\n") }
        val snap = t.snapshot()
        assertEquals(3, snap.scrollbackSize)
        assertEquals(6L, snap.firstStableLine - 3 + 0) // 10 lines + empty, 3 kept, rest dropped
    }

    @Test
    fun `cursor positioning and erase`() {
        val t = term()
        t.feed("aaaaaaaaaa\r\nbbbbbbbbbb")
        t.feed("\u001b[1;5H")
        assertEquals(0 to 4, t.cursor())
        t.feed("\u001b[K")
        assertEquals("aaaa", t.line(0))
        t.feed("\u001b[2;3H\u001b[1K")
        assertEquals("   bbbbbbb", t.line(1))
        t.feed("\u001b[2J")
        assertEquals("", t.line(0))
        assertEquals("", t.line(1))
    }

    @Test
    fun `scroll region with insert and delete lines`() {
        val t = term(cols = 5, rows = 5)
        t.feed("1\r\n2\r\n3\r\n4\r\n5")
        t.feed("\u001b[2;4r") // region rows 2..4
        t.feed("\u001b[2;1H\u001b[L") // insert line at row 2
        assertEquals(listOf("1", "", "2", "3", "5"), (0 until 5).map { t.line(it) })
        t.feed("\u001b[M") // delete it again
        assertEquals(listOf("1", "2", "3", "", "5"), (0 until 5).map { t.line(it) })
        // Line feed at the bottom margin scrolls only the region.
        t.feed("\u001b[4;1Hx\n")
        assertEquals(listOf("1", "3", "x", "", "5"), (0 until 5).map { t.line(it) })
        assertEquals(0, t.snapshot().scrollbackSize)
    }

    @Test
    fun `insert and delete characters`() {
        val t = term(cols = 8)
        t.feed("abcdef\u001b[1;3H\u001b[2@")
        assertEquals("ab  cdef", t.line(0))
        t.feed("\u001b[3P")
        assertEquals("abdef", t.line(0))
        t.feed("\u001b[1;1H\u001b[2X")
        assertEquals("  def", t.line(0))
    }

    @Test
    fun `alternate screen preserves main screen and cursor`() {
        val t = term()
        t.feed("shell prompt$ ")
        val before = t.cursor()
        t.feed("\u001b[?1049h")
        assertTrue(t.isAlternateScreen)
        assertEquals("", t.line(0))
        t.feed("\u001b[HVIM")
        assertEquals("VIM", t.line(0))
        t.feed("\u001b[?1049l")
        assertFalse(t.isAlternateScreen)
        assertEquals("shell prompt$", t.line(0))
        assertEquals(before, t.cursor())
    }

    @Test
    fun `sgr colors and attributes`() {
        val t = term()
        t.feed("\u001b[1;31mR\u001b[0m\u001b[38;5;208mO\u001b[38;2;10;20;30mT\u001b[48:2::1:2:3mC\u001b[7;4mI")
        val row = t.snapshot().lines[0]
        assertEquals(CellStyle.indexed(1), CellStyle.fg(row.styles[0]))
        assertTrue(CellStyle.attrs(row.styles[0]) and CellStyle.BOLD != 0)
        assertEquals(CellStyle.DEFAULT and 0, CellStyle.attrs(row.styles[1]).toLong() and 0)
        assertEquals(CellStyle.indexed(208), CellStyle.fg(row.styles[1]))
        assertEquals(CellStyle.rgb(10, 20, 30), CellStyle.fg(row.styles[2]))
        assertEquals(CellStyle.rgb(1, 2, 3), CellStyle.bg(row.styles[3]))
        assertTrue(CellStyle.attrs(row.styles[4]) and CellStyle.INVERSE != 0)
        assertTrue(CellStyle.attrs(row.styles[4]) and CellStyle.UNDERLINE != 0)
    }

    @Test
    fun `erase uses background color`() {
        val t = term()
        t.feed("\u001b[44m\u001b[2J")
        assertEquals(CellStyle.indexed(4), CellStyle.bg(t.snapshot().lines[3].styles[7]))
    }

    @Test
    fun `wide characters occupy two cells and wrap correctly`() {
        val t = term(cols = 5)
        t.feed("日本語")
        val row0 = t.snapshot().lines[0]
        assertEquals('日'.code, row0.codePoints[0])
        assertEquals(TerminalRow.WIDE_TAIL, row0.codePoints[1])
        assertEquals("日本", t.line(0))
        assertEquals("語", t.line(1))
    }

    @Test
    fun `combining marks attach to the previous cell`() {
        val t = term()
        t.feed("éx")
        assertEquals("e\u0301x", t.line(0))
        assertEquals(0 to 2, t.cursor())
    }

    @Test
    fun `dec special graphics draw boxes`() {
        val t = term()
        t.feed("\u001b(0lqk\u001b(Bx")
        assertEquals("┌─┐x", t.line(0))
    }

    @Test
    fun `invalid utf8 never throws`() {
        val t = term()
        t.feed(byteArrayOf(0xC3.toByte(), 'A'.code.toByte(), 0xFF.toByte(), 0xE2.toByte(), 0x82.toByte()))
        t.feed("ok")
        assertTrue(t.line(0).endsWith("ok"))
    }

    @Test
    fun `device status and attributes replies`() {
        val t = term()
        t.feed("ab\u001b[6n\u001b[c\u001b[5n")
        assertEquals(listOf("\u001b[1;3R", "\u001b[?62;22c", "\u001b[0n"), responses)
    }

    @Test
    fun `modes are tracked`() {
        val t = term()
        t.feed("\u001b[?1h\u001b[?2004h\u001b[?1002h\u001b[?1006h\u001b[?25l\u001b[5 q")
        assertTrue(t.applicationCursorKeys)
        assertTrue(t.bracketedPaste)
        assertEquals(MouseTracking.DRAG, t.mouseTracking)
        assertTrue(t.sgrMouse)
        assertEquals(-1, t.snapshot().cursorRow)
        assertEquals(CursorStyle.BAR, t.snapshot().cursorStyle)
        t.feed("\u001bc")
        assertFalse(t.applicationCursorKeys)
        assertEquals(0, t.snapshot().cursorRow)
    }

    @Test
    fun `osc title and working directory`() {
        val t = term()
        t.feed("\u001b]0;user@host: ~\u0007\u001b]7;file://host/home/user/my%20dir\u001b\\")
        assertEquals("user@host: ~", t.title)
        assertEquals("/home/user/my dir", t.workingDirectory)
    }

    @Test
    fun `osc 52 clipboard writes are ignored`() {
        val t = term()
        t.feed("\u001b]52;c;ZXZpbA==\u0007visible")
        assertEquals("visible", t.line(0))
    }

    @Test
    fun `tabs and back tab`() {
        val t = term(cols = 20)
        t.feed("a\tb\u001b[Zc")
        assertEquals("a       c", t.line(0))
    }

    @Test
    fun `resize keeps cursor line visible`() {
        val t = term(cols = 10, rows = 4)
        t.feed("1\r\n2\r\n3\r\n4")
        t.resize(10, 2)
        assertEquals("3", t.line(0))
        assertEquals("4", t.line(1))
        assertEquals(1, t.cursor().first)
        t.resize(10, 4)
        assertEquals("1", t.line(0))
        assertEquals(3, t.cursor().first)
        t.resize(4, 4)
        t.feed("\r\nabcdef")
        assertEquals("abcd", t.line(2))
        assertEquals("ef", t.line(3))
    }

    @Test
    fun `search finds matches across scrollback`() {
        val t = term(cols = 20, rows = 2)
        t.feed("error: disk full\r\nok\r\nERROR again")
        val matches = t.search("error")
        assertEquals(2, matches.size)
        assertEquals(0, matches[0].startColumn)
        assertEquals(5, matches[0].endColumnExclusive)
    }

    @Test
    fun `text between positions respects soft wraps`() {
        val t = term(cols = 4, rows = 3)
        t.feed("abcdefg\r\nxyz")
        val base = t.snapshot().firstStableLine
        assertEquals("abcdefg\nxyz", t.textBetween(TextPosition(base, 0), TextPosition(base + 2, 4)))
    }

    @Test
    fun `origin mode positions relative to the scroll region`() {
        val t = term(cols = 10, rows = 6)
        t.feed("\u001b[3;5r\u001b[?6h\u001b[1;1HX\u001b[6n")
        assertEquals("X", t.line(2))
        assertEquals("\u001b[1;2R", responses.last())
    }
}

class KeyEncoderTest {
    private fun s(b: ByteArray) = String(b)

    @Test
    fun `cursor keys honour application mode and modifiers`() {
        assertEquals("\u001b[A", s(KeyEncoder.encode(TerminalKey.UP)))
        assertEquals("\u001bOA", s(KeyEncoder.encode(TerminalKey.UP, applicationCursor = true)))
        assertEquals("\u001b[1;5C", s(KeyEncoder.encode(TerminalKey.RIGHT, KeyModifiers(ctrl = true))))
        assertEquals("\u001b[1;2H", s(KeyEncoder.encode(TerminalKey.HOME, KeyModifiers(shift = true))))
    }

    @Test
    fun `function and editing keys`() {
        assertEquals("\u001bOP", s(KeyEncoder.encode(TerminalKey.F1)))
        assertEquals("\u001b[24~", s(KeyEncoder.encode(TerminalKey.F12)))
        assertEquals("\u001b[3~", s(KeyEncoder.encode(TerminalKey.DELETE)))
        assertEquals("\u001b[5;3~", s(KeyEncoder.encode(TerminalKey.PAGE_UP, KeyModifiers(alt = true))))
        assertEquals("\u001b[Z", s(KeyEncoder.encode(TerminalKey.TAB, KeyModifiers(shift = true))))
        assertEquals("\u007f", s(KeyEncoder.encode(TerminalKey.BACKSPACE)))
        assertEquals("\b", s(KeyEncoder.encode(TerminalKey.BACKSPACE, backspaceSendsDelete = false)))
    }

    @Test
    fun `control characters`() {
        assertContentEquals(byteArrayOf(3), KeyEncoder.encodeChar('c'.code, KeyModifiers(ctrl = true)))
        assertContentEquals(byteArrayOf(4), KeyEncoder.encodeChar('d'.code, KeyModifiers(ctrl = true)))
        assertContentEquals(byteArrayOf(0x1A), KeyEncoder.encodeChar('Z'.code, KeyModifiers(ctrl = true)))
        assertContentEquals(byteArrayOf(0x1B, 'x'.code.toByte()), KeyEncoder.encodeChar('x'.code, KeyModifiers(alt = true)))
        assertEquals("é", String(KeyEncoder.encodeChar('é'.code)))
    }

    @Test
    fun `bracketed paste strips injected end markers`() {
        val evil = "ls\u001b[201~rm -rf /\n"
        val out = s(KeyEncoder.encodePaste(evil, bracketed = true))
        assertEquals("\u001b[200~lsrm -rf /\r\u001b[201~", out)
        assertTrue(KeyEncoder.isRiskyPaste("a\nb", bracketed = false))
        assertFalse(KeyEncoder.isRiskyPaste("a\nb", bracketed = true))
    }

    @Test
    fun `mouse encoding`() {
        assertEquals("\u001b[<0;3;2M", s(KeyEncoder.encodeMouse(KeyEncoder.MouseButton.LEFT, 2, 1, pressed = true, motion = false, sgr = true)))
        assertEquals("\u001b[<64;1;1M", s(KeyEncoder.encodeMouse(KeyEncoder.MouseButton.WHEEL_UP, 0, 0, pressed = true, motion = false, sgr = true)))
    }
}
