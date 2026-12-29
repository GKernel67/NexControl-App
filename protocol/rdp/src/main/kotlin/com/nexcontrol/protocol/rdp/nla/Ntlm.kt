package com.nexcontrol.protocol.rdp.nla

import com.nexcontrol.core.common.ErrorKind
import com.nexcontrol.core.common.NexException
import com.nexcontrol.core.security.Secret
import com.nexcontrol.protocol.rdp.io.ByteReader
import com.nexcontrol.protocol.rdp.io.ByteWriter
import com.nexcontrol.protocol.rdp.io.utf16le
import org.bouncycastle.crypto.digests.MD4Digest
import org.bouncycastle.crypto.engines.RC4Engine
import org.bouncycastle.crypto.params.KeyParameter
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** NTLM primitives from MS-NLMP, kept pure so they can be checked against the spec's test vectors. */
internal object NtlmCrypto {
    fun md4(data: ByteArray): ByteArray = MD4Digest().run {
        update(data, 0, data.size)
        ByteArray(digestSize).also { doFinal(it, 0) }
    }

    fun md5(vararg parts: ByteArray): ByteArray = MessageDigest.getInstance("MD5").run {
        parts.forEach(::update)
        digest()
    }

    fun hmacMd5(key: ByteArray, vararg parts: ByteArray): ByteArray = Mac.getInstance("HmacMD5").run {
        init(SecretKeySpec(key, "HmacMD5"))
        parts.forEach(::update)
        doFinal()
    }

    /** NTOWFv2: HMAC_MD5(MD4(UNICODE(password)), UNICODE(UPPER(user) + domain)). */
    fun ntowfv2(password: Secret, user: String, domain: String): ByteArray {
        val pw = password.useChars { String(it) }
        return hmacMd5(md4(utf16le(pw)), utf16le(user.uppercase() + domain))
    }

    fun rc4(key: ByteArray, data: ByteArray): ByteArray = Rc4(key).process(data)

    fun signKey(exportedSessionKey: ByteArray, client: Boolean) = md5(
        exportedSessionKey,
        (if (client) "session key to client-to-server signing key magic constant" else "session key to server-to-client signing key magic constant")
            .toByteArray(Charsets.US_ASCII) + 0,
    )

    fun sealKey(exportedSessionKey: ByteArray, client: Boolean) = md5(
        exportedSessionKey,
        (if (client) "session key to client-to-server sealing key magic constant" else "session key to server-to-client sealing key magic constant")
            .toByteArray(Charsets.US_ASCII) + 0,
    )

    /** The NTLMv2 response computation (MS-NLMP 3.3.2). Returns ntChallengeResponse and session base key. */
    fun ntlmv2Response(
        responseKeyNt: ByteArray,
        serverChallenge: ByteArray,
        clientChallenge: ByteArray,
        timestamp: ByteArray,
        avPairs: ByteArray,
    ): Pair<ByteArray, ByteArray> {
        val temp = ByteWriter()
            .u8(1).u8(1).u16le(0).u32le(0)
            .bytes(timestamp)
            .bytes(clientChallenge)
            .u32le(0)
            .bytes(avPairs)
            .u32le(0)
            .toByteArray()
        val ntProofStr = hmacMd5(responseKeyNt, serverChallenge, temp)
        val sessionBaseKey = hmacMd5(responseKeyNt, ntProofStr)
        return (ntProofStr + temp) to sessionBaseKey
    }
}

/** Stateful RC4 stream (sealing uses one continuous keystream per direction). */
internal class Rc4(key: ByteArray) {
    private val engine = RC4Engine().apply { init(true, KeyParameter(key)) }
    fun process(data: ByteArray): ByteArray = ByteArray(data.size).also { engine.processBytes(data, 0, data.size, it, 0) }
}

internal object AvId {
    const val EOL = 0
    const val NB_COMPUTER_NAME = 1
    const val NB_DOMAIN_NAME = 2
    const val FLAGS = 6
    const val TIMESTAMP = 7
    const val TARGET_NAME = 9
    const val CHANNEL_BINDINGS = 10
}

/**
 * Client side of NTLMv2 with extended session security, as used inside CredSSP. Produces the three
 * messages and afterwards seals/unseals CredSSP payloads.
 */
class NtlmClient(
    private val user: String,
    private val domain: String,
    private val password: Secret,
    private val targetSpn: String,
    private val random: SecureRandom = SecureRandom(),
    private val now: () -> Long = System::currentTimeMillis,
) {
    private var negotiateMessage: ByteArray = ByteArray(0)
    private var flags: Long = CLIENT_FLAGS
    private var clientSealing: Rc4? = null
    private var serverSealing: Rc4? = null
    private var clientSignKey = ByteArray(0)
    private var serverSignKey = ByteArray(0)
    private var sendSeq = 0L
    private var receiveSeq = 0L

    fun negotiate(): ByteArray {
        negotiateMessage = ByteWriter()
            .bytes(SIGNATURE).u32le(1).u32le(CLIENT_FLAGS)
            .zeros(8) // domain fields
            .zeros(8) // workstation fields
            .bytes(VERSION)
            .toByteArray()
        return negotiateMessage
    }

    fun authenticate(challengeMessage: ByteArray): ByteArray {
        val challenge = parseChallenge(challengeMessage)
        flags = challenge.flags and CLIENT_FLAGS or (CLIENT_FLAGS and FLAG_KEY_EXCH)
        val pairs = challenge.avPairs
        val timestamp = pairs[AvId.TIMESTAMP] ?: filetime(now())
        val clientChallenge = ByteArray(8).also(random::nextBytes)

        // Advertise that a MIC is included and bind the SPN, as Windows expects from modern clients.
        val existingFlags = pairs[AvId.FLAGS]?.let { ByteReader(it).u32le() } ?: 0L
        val modified = ByteWriter()
        for ((id, value) in pairs) {
            if (id == AvId.EOL || id == AvId.FLAGS || id == AvId.TARGET_NAME || id == AvId.CHANNEL_BINDINGS) continue
            modified.u16le(id).u16le(value.size).bytes(value)
        }
        modified.u16le(AvId.FLAGS).u16le(4).u32le(existingFlags or AV_FLAG_MIC_PRESENT)
        modified.u16le(AvId.CHANNEL_BINDINGS).u16le(16).zeros(16)
        val spn = utf16le(targetSpn)
        modified.u16le(AvId.TARGET_NAME).u16le(spn.size).bytes(spn)
        modified.u16le(AvId.EOL).u16le(0)

        val responseKey = NtlmCrypto.ntowfv2(password, user, domain)
        val (ntResponse, sessionBaseKey) = NtlmCrypto.ntlmv2Response(responseKey, challenge.serverChallenge, clientChallenge, timestamp, modified.toByteArray())
        val exportedSessionKey = ByteArray(16).also(random::nextBytes)
        val encryptedSessionKey = NtlmCrypto.rc4(sessionBaseKey, exportedSessionKey)
        val lmResponse = ByteArray(24)

        val domainBytes = utf16le(domain)
        val userBytes = utf16le(user)
        val workstation = utf16le(WORKSTATION)
        // Payload order: domain, user, workstation, LM, NT, session key. Header fields follow the
        // spec order (LM, NT, domain, user, workstation, key) and point into the payload.
        val payload = listOf(domainBytes, userBytes, workstation, lmResponse, ntResponse, encryptedSessionKey)
        val offsets = payload.runningFold(AUTHENTICATE_HEADER) { acc, b -> acc + b.size }
        val header = ByteWriter().bytes(SIGNATURE).u32le(3)
        for (index in intArrayOf(3, 4, 0, 1, 2, 5)) {
            header.u16le(payload[index].size).u16le(payload[index].size).u32le(offsets[index].toLong())
        }
        header.u32le(flags).bytes(VERSION)
        val micOffset = header.size
        header.zeros(MIC_LENGTH)
        payload.forEach(header::bytes)
        val message = header.toByteArray()
        val mic = NtlmCrypto.hmacMd5(exportedSessionKey, negotiateMessage, challengeMessage, message)
        mic.copyInto(message, micOffset)

        initSession(exportedSessionKey)
        exportedSessionKey.fill(0)
        return message
    }

    internal fun initSession(exportedSessionKey: ByteArray) {
        clientSignKey = NtlmCrypto.signKey(exportedSessionKey, client = true)
        serverSignKey = NtlmCrypto.signKey(exportedSessionKey, client = false)
        clientSealing = Rc4(NtlmCrypto.sealKey(exportedSessionKey, client = true))
        serverSealing = Rc4(NtlmCrypto.sealKey(exportedSessionKey, client = false))
        sendSeq = 0
        receiveSeq = 0
    }

    /** Encrypts and signs a message: returns signature (16 bytes) followed by the ciphertext. */
    fun seal(message: ByteArray): ByteArray {
        val handle = clientSealing ?: error("NTLM not authenticated")
        val encrypted = handle.process(message)
        val seq = ByteWriter().u32le(sendSeq).toByteArray()
        val checksum = handle.process(NtlmCrypto.hmacMd5(clientSignKey, seq, message).copyOf(8))
        val signature = ByteWriter().u32le(1).bytes(checksum).u32le(sendSeq).toByteArray()
        sendSeq++
        return signature + encrypted
    }

    /** Verifies and decrypts a server message produced by [seal] on the other side. */
    fun unseal(data: ByteArray): ByteArray {
        val handle = serverSealing ?: error("NTLM not authenticated")
        if (data.size < SIGNATURE_LENGTH) throw NexException(ErrorKind.PROTOCOL_ERROR, "NTLM message too short")
        val signature = data.copyOfRange(0, SIGNATURE_LENGTH)
        val plaintext = handle.process(data.copyOfRange(SIGNATURE_LENGTH, data.size))
        val seq = ByteWriter().u32le(receiveSeq).toByteArray()
        val expected = handle.process(NtlmCrypto.hmacMd5(serverSignKey, seq, plaintext).copyOf(8))
        if (!MessageDigest.isEqual(expected, signature.copyOfRange(4, 12))) {
            throw NexException(ErrorKind.PROTOCOL_ERROR, "NTLM signature mismatch from server")
        }
        receiveSeq++
        return plaintext
    }

    private class Challenge(val flags: Long, val serverChallenge: ByteArray, val avPairs: LinkedHashMap<Int, ByteArray>)

    private fun parseChallenge(message: ByteArray): Challenge {
        val r = ByteReader(message)
        if (!r.bytes(8).contentEquals(SIGNATURE) || r.u32le() != 2L) throw NexException(ErrorKind.PROTOCOL_ERROR, "Not an NTLM challenge")
        r.skip(8) // target name fields
        val serverFlags = r.u32le()
        val serverChallenge = r.bytes(8)
        r.skip(8)
        val infoLength = r.u16le()
        r.u16le()
        val infoOffset = r.u32le().toInt()
        val pairs = LinkedHashMap<Int, ByteArray>()
        if (infoLength > 0) {
            if (infoOffset < 0 || infoOffset + infoLength > message.size) throw NexException(ErrorKind.PROTOCOL_ERROR, "Bad NTLM target info")
            val info = ByteReader(message, infoOffset, infoOffset + infoLength)
            while (info.remaining >= 4) {
                val id = info.u16le()
                val len = info.u16le()
                if (id == AvId.EOL) break
                pairs[id] = info.bytes(len)
            }
        }
        return Challenge(serverFlags, serverChallenge, pairs)
    }

    companion object {
        private val SIGNATURE = "NTLMSSP\u0000".toByteArray(Charsets.US_ASCII)
        /** Windows 10 (10.0 build 19041), NTLM revision 15. */
        private val VERSION = byteArrayOf(10, 0, 0x61, 0x4A, 0, 0, 0, 0x0F)
        private const val WORKSTATION = "NEXCONTROL"
        private const val AUTHENTICATE_HEADER = 88
        private const val MIC_LENGTH = 16
        private const val SIGNATURE_LENGTH = 16
        private const val AV_FLAG_MIC_PRESENT = 0x2L
        const val FLAG_KEY_EXCH = 0x40000000L

        /** 56, KEY_EXCH, 128, VERSION, EXTENDED_SESSIONSECURITY, ALWAYS_SIGN, NTLM, SEAL, SIGN, REQUEST_TARGET, UNICODE. */
        const val CLIENT_FLAGS = 0xE2088235L

        /** Windows FILETIME (100 ns since 1601) for the given Unix time in milliseconds. */
        fun filetime(millis: Long): ByteArray = ByteWriter().u64le((millis + EPOCH_DIFF_MILLIS) * 10_000).toByteArray()

        private const val EPOCH_DIFF_MILLIS = 11_644_473_600_000L
    }
}
