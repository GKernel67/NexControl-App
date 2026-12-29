import com.nexcontrol.protocol.rdp.RdpNegotiation
import com.nexcontrol.protocol.rdp.RdpNegotiationResult
import kotlin.test.Test
import kotlin.test.assertIs

/** Runs only when NEX_E2E_RDP=host:port is set (never in CI); the address is never committed. */
class RdpLiveE2eTest {
    @Test
    fun negotiatesWithRealServer() {
        val target = System.getenv("NEX_E2E_RDP") ?: return
        val host = target.substringBeforeLast(':')
        val port = target.substringAfterLast(':').toInt()
        val result = RdpNegotiation.negotiate(host, port)
        println("RDP E2E $target -> $result")
        assertIs<RdpNegotiationResult.Negotiated>(result)
    }
}
