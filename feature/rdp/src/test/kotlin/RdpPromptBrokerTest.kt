import com.nexcontrol.feature.rdp.session.CredentialAnswer
import com.nexcontrol.feature.rdp.session.RdpPrompt
import com.nexcontrol.feature.rdp.session.RdpPromptBroker
import com.nexcontrol.protocol.rdp.RdpCertificate
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RdpPromptBrokerTest {
    private val cert = RdpCertificate("10.0.0.5", 3389, "PC", "CN = PC", "CN = PC", "aa:bb", 0x80)

    @Test
    fun certificateAnswerIsReturnedAndPromptCleared() = runTest {
        val broker = RdpPromptBroker()
        val result = async { broker.confirmCertificate(cert, previousFingerprint = null) }
        yield()
        val prompt = assertIs<RdpPrompt.Certificate>(broker.pending.value)
        assertTrue(prompt.certificate.hostnameMismatch)
        prompt.answer.complete(true)
        assertTrue(result.await())
        assertNull(broker.pending.value)
    }

    @Test
    fun changedCertificateCarriesThePreviousPin() = runTest {
        val broker = RdpPromptBroker()
        val result = async { broker.confirmCertificate(cert, previousFingerprint = "cc:dd") }
        yield()
        val prompt = assertIs<RdpPrompt.Certificate>(broker.pending.value)
        assertEquals("cc:dd", prompt.previousFingerprint)
        prompt.answer.complete(false)
        assertFalse(result.await())
    }

    @Test
    fun cancelRejectsOpenPrompts() = runTest {
        val broker = RdpPromptBroker()
        val creds = async { broker.askCredentials("alice@pc", "alice", "", gateway = false) }
        yield()
        assertIs<RdpPrompt.Credentials>(broker.pending.value)
        broker.cancel()
        assertNull(creds.await())
        assertNull(broker.pending.value)
    }

    @Test
    fun credentialsAreHandedOver() = runTest {
        val broker = RdpPromptBroker()
        val creds = async { broker.askCredentials("pc", "", "", gateway = false) }
        yield()
        assertIs<RdpPrompt.Credentials>(broker.pending.value).answer.complete(CredentialAnswer("bob", "LAB", "pw".toCharArray()))
        val answer = creds.await()!!
        assertEquals("bob", answer.username)
        assertEquals("LAB", answer.domain)
    }
}
