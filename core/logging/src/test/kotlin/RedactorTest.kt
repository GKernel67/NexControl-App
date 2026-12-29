import com.nexcontrol.core.logging.DiagnosticReport
import com.nexcontrol.core.logging.LogLevel
import com.nexcontrol.core.logging.NexLog
import com.nexcontrol.core.logging.Redactor
import com.nexcontrol.core.logging.RingBufferSink
import java.time.Instant
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Security tests: secrets must never survive into logs or diagnostic reports. */
class RedactorTest {
    private val secret = "hunter2-S3cr3t!"

    @Test
    fun `masks key value secrets`() {
        listOf(
            "login failed password=$secret for user",
            "passphrase: $secret",
            "{\"token\":\"$secret\"}",
            "api_key=$secret&x=1",
            "PWD=$secret",
        ).forEach { assertFalse(Redactor.redact(it).contains(secret), it) }
    }

    @Test
    fun `masks urls with embedded credentials`() {
        val out = Redactor.redact("jdbc:postgresql://admin:$secret@db:5432/app and mqtt://u:$secret@broker")
        assertFalse(out.contains(secret))
        assertTrue(out.contains("admin:"))
    }

    @Test
    fun `masks private keys and bearer tokens`() {
        val pem = "-----BEGIN OPENSSH PRIVATE KEY-----\nb3BlbnNzaC1rZXktdjEAAAAA\n-----END OPENSSH PRIVATE KEY-----"
        assertEquals(Redactor.MASK, Redactor.redact(pem))
        assertFalse(Redactor.redact("Authorization: Bearer abcdefghijklmnop").contains("abcdefghijklmnop"))
        assertFalse(Redactor.redact("ALTER USER bob PASSWORD '$secret'").contains(secret))
        assertFalse(Redactor.redact("CREATE USER x IDENTIFIED BY \"$secret\"").contains(secret))
    }

    @Test
    fun `optionally masks addresses`() {
        val text = "connect to 192.168.1.20 and fe80::1:2:3 for ops@example.com"
        val masked = Redactor.redact(text, maskAddresses = true)
        assertFalse(masked.contains("192.168.1.20"))
        assertFalse(masked.contains("fe80::1:2:3"))
        assertFalse(masked.contains("ops@example.com"))
        assertTrue(Redactor.redact(text).contains("192.168.1.20"))
    }

    @Test
    fun `logger redacts messages and throwables before sinks`() {
        val sink = RingBufferSink(10)
        NexLog.addSink(sink)
        NexLog.minimumLevel = LogLevel.DEBUG
        NexLog.e("Test", IllegalStateException("bad password=$secret")) { "auth failed token=$secret" }
        val entry = sink.snapshot().single()
        assertFalse(entry.message.contains(secret))
        assertFalse(entry.throwableSummary.orEmpty().contains(secret))
        NexLog.removeSink(sink)
    }

    @Test
    fun `ring buffer keeps only the newest entries`() {
        val sink = RingBufferSink(3)
        NexLog.addSink(sink)
        NexLog.minimumLevel = LogLevel.DEBUG
        repeat(5) { i -> NexLog.i("T") { "m$i" } }
        assertEquals(listOf("m2", "m3", "m4"), sink.snapshot().map { it.message })
        NexLog.removeSink(sink)
    }

    @Test
    fun `diagnostic report is sanitised`() {
        val sink = RingBufferSink(10)
        NexLog.addSink(sink)
        NexLog.w("Ssh") { "connect 10.0.0.15 failed secret=$secret" }
        NexLog.removeSink(sink)
        val report = DiagnosticReport(
            environment = mapOf("device" to "Pixel"),
            moduleStatus = mapOf("ssh" to "1 session to 10.0.0.15"),
            entries = sink.snapshot(),
            generatedAt = Instant.EPOCH,
            maskAddresses = true,
        ).render()
        assertFalse(report.contains(secret))
        assertFalse(report.contains("10.0.0.15"))
    }

    @AfterTest
    fun reset() {
        NexLog.minimumLevel = LogLevel.INFO
    }
}
