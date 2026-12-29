import com.nexcontrol.core.security.Secret
import com.nexcontrol.protocol.rdp.nla.NtlmClient
import com.nexcontrol.protocol.rdp.nla.NtlmCrypto
import kotlin.test.Test
import kotlin.test.assertEquals

/** Test vectors from [MS-NLMP] section 4.2.4 (NTLMv2 authentication). */
class NtlmTest {
    private fun hex(s: String) = s.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

    private val serverChallenge = hex("0123456789abcdef")
    private val clientChallenge = hex("aaaaaaaaaaaaaaaa")
    private val timestamp = ByteArray(8)
    private val avPairs = hex("02000c0044006f006d00610069006e0001000c005300650072007600650072000000 0000")

    @Test
    fun `ntowfv2 matches spec`() {
        assertEquals("0c868a403bfd7a93a3001ef22ef02e3f", NtlmCrypto.ntowfv2(Secret.of("Password"), "User", "Domain").hex())
    }

    @Test
    fun `ntlmv2 response and session key match spec`() {
        val key = NtlmCrypto.ntowfv2(Secret.of("Password"), "User", "Domain")
        val (nt, sessionBaseKey) = NtlmCrypto.ntlmv2Response(key, serverChallenge, clientChallenge, timestamp, avPairs)
        assertEquals("68cd0ab851e51c96aabc927bebef6a1c", nt.copyOf(16).hex())
        assertEquals("8de40ccadbc14a82f15cb0ad0de95ca3", sessionBaseKey.hex())
        val encryptedKey = NtlmCrypto.rc4(sessionBaseKey, hex("55555555555555555555555555555555"))
        assertEquals("c5dad2544fc9799094ce1ce90bc9d03e", encryptedKey.hex())
    }

    @Test
    fun `signing and sealing keys match spec`() {
        val exported = hex("55555555555555555555555555555555")
        assertEquals("4788dc861b4782f35d43fd98fe1a2d39", NtlmCrypto.signKey(exported, client = true).hex())
        assertEquals("59f600973cc4960a25480a7c196e4c58", NtlmCrypto.sealKey(exported, client = true).hex())
    }

    @Test
    fun `seal matches spec`() {
        val client = NtlmClient("User", "Domain", Secret.of("Password"), "TERMSRV/server")
        client.initSession(hex("55555555555555555555555555555555"))
        val sealed = client.seal("Plaintext".toByteArray(Charsets.UTF_16LE))
        assertEquals("010000007fb38ec5c55d497600000000", sealed.copyOf(16).hex())
        assertEquals("54e50165bf1936dc996020c1811b0f06fb5f", sealed.copyOfRange(16, sealed.size).hex())
    }

    @Test
    fun `negotiate message has expected header`() {
        val msg = NtlmClient("u", "d", Secret.of("p"), "TERMSRV/h").negotiate()
        assertEquals("4e544c4d53535000" + "01000000" + "358208e2", msg.copyOf(16).hex())
    }
}
