import com.nexcontrol.protocol.rdp.RdpNegotiation
import com.nexcontrol.protocol.rdp.RdpNegotiationResult
import com.nexcontrol.protocol.rdp.RdpSecurityProtocol
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs

class RdpNegotiationTest {
    private fun confirm(type: Int, value: Int) = byteArrayOf(
        0x03, 0x00, 0x00, 0x13, 0x0E, 0xD0.toByte(), 0, 0, 0, 0, 0,
        type.toByte(), 0, 0x08, 0, value.toByte(), 0, 0, 0,
    )

    @Test
    fun requestAsksForTlsAndNla() {
        val req = RdpNegotiation.connectionRequest()
        assertEquals(19, req.size)
        assertEquals(0x0B, req[15].toInt())
    }

    @Test
    fun parsesSelectedProtocols() {
        assertEquals(RdpSecurityProtocol.NLA, (RdpNegotiation.parseConfirm(confirm(2, 2), 5) as RdpNegotiationResult.Negotiated).protocol)
        assertEquals(RdpSecurityProtocol.TLS, (RdpNegotiation.parseConfirm(confirm(2, 1), 5) as RdpNegotiationResult.Negotiated).protocol)
        assertEquals(RdpSecurityProtocol.NLA_EX, (RdpNegotiation.parseConfirm(confirm(2, 8), 5) as RdpNegotiationResult.Negotiated).protocol)
    }

    @Test
    fun parsesRefusalAndNonRdp() {
        assertEquals(5, (RdpNegotiation.parseConfirm(confirm(3, 5), 5) as RdpNegotiationResult.Refused).code)
        assertIs<RdpNegotiationResult.NotRdp>(RdpNegotiation.parseConfirm("HTTP/1.1 400 Bad Request".toByteArray(), 5))
    }

    @Test
    fun confirmWithoutNegotiationMeansStandardSecurity() {
        val bare = byteArrayOf(0x03, 0x00, 0x00, 0x0B, 0x06, 0xD0.toByte(), 0, 0, 0, 0, 0)
        assertEquals(RdpSecurityProtocol.STANDARD_RDP, (RdpNegotiation.parseConfirm(bare, 1) as RdpNegotiationResult.Negotiated).protocol)
    }

    @Test
    fun negotiatesAgainstALocalServer() {
        ServerSocket(0).use { server ->
            var received = ByteArray(0)
            val t = thread {
                server.accept().use { s ->
                    received = s.getInputStream().readNBytes(19)
                    s.getOutputStream().write(confirm(2, 2))
                }
            }
            val result = RdpNegotiation.negotiate("127.0.0.1", server.localPort)
            t.join()
            assertContentEquals(RdpNegotiation.connectionRequest(), received)
            assertEquals(RdpSecurityProtocol.NLA, (result as RdpNegotiationResult.Negotiated).protocol)
        }
    }

    @Test
    fun closedPortIsClassified() {
        val port = ServerSocket(0).use { it.localPort }
        assertIs<RdpNegotiationResult.Failed>(RdpNegotiation.negotiate("127.0.0.1", port, 1000))
    }
}
