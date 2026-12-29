package com.nexcontrol.protocol.rdp

import com.nexcontrol.core.common.ErrorClassifier
import com.nexcontrol.core.common.ErrorKind
import com.nexcontrol.core.common.NexException
import java.io.DataInputStream
import java.io.EOFException
import java.net.InetSocketAddress
import java.net.Socket

/** Security protocol the server selected during X.224 negotiation. */
enum class RdpSecurityProtocol(val flag: Int, val label: String) {
    STANDARD_RDP(0, "Standard RDP security"),
    TLS(1, "TLS"),
    NLA(2, "NLA (CredSSP)"),
    NLA_EX(8, "NLA with early user auth"),
    ;

    companion object {
        fun fromFlag(flag: Int): RdpSecurityProtocol? = entries.firstOrNull { it.flag == flag }
    }
}

sealed interface RdpNegotiationResult {
    data class Negotiated(val protocol: RdpSecurityProtocol, val latencyMillis: Long) : RdpNegotiationResult

    /** The server answered but refused every protocol we offered (RDP_NEG_FAILURE). */
    data class Refused(val code: Int) : RdpNegotiationResult

    /** The port answered with something that is not an RDP connection confirm. */
    data class NotRdp(val detail: String) : RdpNegotiationResult

    data class Failed(val error: NexException) : RdpNegotiationResult
}

/**
 * Performs only the first RDP round trip (X.224 Connection Request / Confirm with RDP_NEG_REQ) to prove
 * that a real RDP server listens on the port and to learn which security protocol it would use. It
 * never authenticates.
 */
object RdpNegotiation {
    private const val REQUEST_SSL = 0x01
    private const val REQUEST_HYBRID = 0x02
    private const val REQUEST_HYBRID_EX = 0x08
    private const val TYPE_NEG_RSP = 0x02
    private const val TYPE_NEG_FAILURE = 0x03
    private const val NANOS_PER_MILLI = 1_000_000L

    /** TPKT + X.224 CR + RDP_NEG_REQ asking for TLS, NLA and NLA-with-early-auth. */
    fun connectionRequest(): ByteArray = byteArrayOf(
        0x03, 0x00, 0x00, 0x13, // TPKT, total length 19
        0x0E, 0xE0.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00, // X.224 CR
        0x01, 0x00, 0x08, 0x00, // RDP_NEG_REQ, flags, length 8
        (REQUEST_SSL or REQUEST_HYBRID or REQUEST_HYBRID_EX).toByte(), 0x00, 0x00, 0x00,
    )

    /** Parses a TPKT-framed X.224 Connection Confirm (without the TPKT header's payload semantics). */
    fun parseConfirm(packet: ByteArray, latencyMillis: Long): RdpNegotiationResult {
        if (packet.size < MIN_CONFIRM || packet[0] != 0x03.toByte()) return RdpNegotiationResult.NotRdp("not a TPKT frame")
        val tpdu = packet[5].toInt() and 0xF0
        if (tpdu != 0xD0) return RdpNegotiationResult.NotRdp("not an X.224 connection confirm")
        // Without an RDP_NEG_RSP the server only speaks Standard RDP Security.
        if (packet.size < MIN_CONFIRM + NEG_LENGTH) return RdpNegotiationResult.Negotiated(RdpSecurityProtocol.STANDARD_RDP, latencyMillis)
        val type = packet[11].toInt() and 0xFF
        val value = (packet[15].toInt() and 0xFF) or ((packet[16].toInt() and 0xFF) shl 8) or
            ((packet[17].toInt() and 0xFF) shl 16) or ((packet[18].toInt() and 0xFF) shl 24)
        return when (type) {
            TYPE_NEG_RSP -> RdpSecurityProtocol.fromFlag(value)
                ?.let { RdpNegotiationResult.Negotiated(it, latencyMillis) }
                ?: RdpNegotiationResult.NotRdp("unknown security protocol $value")
            TYPE_NEG_FAILURE -> RdpNegotiationResult.Refused(value)
            else -> RdpNegotiationResult.NotRdp("unexpected negotiation type $type")
        }
    }

    fun negotiate(host: String, port: Int, timeoutMillis: Int = 5_000): RdpNegotiationResult {
        val start = System.nanoTime()
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMillis)
                socket.soTimeout = timeoutMillis
                socket.getOutputStream().apply {
                    write(connectionRequest())
                    flush()
                }
                val input = DataInputStream(socket.getInputStream())
                val header = ByteArray(TPKT_HEADER).also { input.readFully(it) }
                if (header[0] != 0x03.toByte()) return RdpNegotiationResult.NotRdp("not a TPKT frame")
                val length = ((header[2].toInt() and 0xFF) shl 8) or (header[3].toInt() and 0xFF)
                if (length < TPKT_HEADER || length > MAX_PACKET) return RdpNegotiationResult.NotRdp("bad TPKT length $length")
                val body = ByteArray(length - TPKT_HEADER).also { input.readFully(it) }
                parseConfirm(header + body, (System.nanoTime() - start) / NANOS_PER_MILLI)
            }
        } catch (e: EOFException) {
            RdpNegotiationResult.Failed(NexException(ErrorKind.UNEXPECTED_DISCONNECT, "server closed the connection during negotiation", host, e))
        } catch (e: Exception) {
            RdpNegotiationResult.Failed(ErrorClassifier.classify(e, host))
        }
    }

    /** Human-readable reason for RDP_NEG_FAILURE codes (MS-RDPBCGR 2.2.1.2.2). */
    fun refusalReason(code: Int): String = when (code) {
        1 -> "the server requires TLS"
        2 -> "the server does not allow TLS"
        3 -> "the server has no TLS certificate"
        4 -> "inconsistent negotiation flags"
        5 -> "the server requires NLA (network level authentication)"
        6 -> "the server requires TLS with user authentication"
        else -> "refused (code $code)"
    }

    private const val TPKT_HEADER = 4
    private const val MIN_CONFIRM = 11
    private const val NEG_LENGTH = 8
    private const val MAX_PACKET = 4096
}
