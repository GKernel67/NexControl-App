import com.nexcontrol.protocol.terminal.suggest.InputLineTracker
import com.nexcontrol.protocol.terminal.suggest.SuggestionEngine
import com.nexcontrol.protocol.terminal.suggest.SuggestionKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SuggestionEngineTest {
    private val engine = SuggestionEngine(maxResults = 20)

    @Test
    fun `completes docker subcommands`() {
        val names = engine.suggest("docker c").map { it.display }
        assertEquals(listOf("compose", "container", "cp", "create"), names)
        assertEquals("ompose ", engine.suggest("docker c").first().insertText)
    }

    @Test
    fun `completes commands and nested subcommands`() {
        assertTrue(engine.suggest("sys").any { it.display == "systemctl" })
        assertEquals(listOf("up"), engine.suggest("docker compose u").map { it.display })
        assertTrue(engine.suggest("docker compose up -").any { it.display == "-d" })
    }

    @Test
    fun `options exclude flags already used`() {
        val flags = engine.suggest("ls -l -").map { it.display }
        assertTrue("-a" in flags)
        assertFalse("-l" in flags)
    }

    @Test
    fun `sudo and pipes reset command context`() {
        assertTrue(engine.suggest("sudo systemctl rest").any { it.display == "restart" })
        assertTrue(engine.suggest("cat log | gr").any { it.display == "grep" && it.kind == SuggestionKind.COMMAND })
    }

    @Test
    fun `history provides whole-line and learned argument suggestions`() {
        engine.addHistory(listOf("systemctl restart nginx", "systemctl restart postgresql", "docker compose up -d"))
        val history = engine.suggest("docker com")
        assertEquals(SuggestionKind.HISTORY, history.first().kind)
        assertEquals("pose up -d", history.first().insertText)
        val args = engine.suggest("systemctl status ").filter { it.kind == SuggestionKind.ARGUMENT }.map { it.display }
        assertTrue(args.isEmpty(), "learned args are per command path")
        val restartArgs = engine.suggest("systemctl restart n").map { it.display }
        assertTrue("nginx" in restartArgs)
    }

    @Test
    fun `no suggestions for empty input`() {
        assertTrue(engine.suggest("").isEmpty())
        assertTrue(engine.suggest("   ").isEmpty())
    }

    @Test
    fun `input tracker follows typing and loses reliability on unknown edits`() {
        val tracker = InputLineTracker()
        tracker.typed("git sta")
        tracker.backspace()
        assertEquals("git st", tracker.text)
        tracker.unknownEdit()
        assertFalse(tracker.isReliable)
        assertNull(tracker.submit())
        tracker.typed("ls -la")
        assertEquals("ls -la", tracker.submit())
        assertTrue(tracker.isReliable)
    }
}
