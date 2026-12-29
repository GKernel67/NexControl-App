import com.nexcontrol.core.common.HostAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HostAddressTest {
    @Test
    fun `validates hostnames and ip literals`() {
        listOf("example.com", "db-01.prod.internal", "10.0.0.1", "::1", "fe80::1%wlan0", "2001:db8::42", "raspberrypi", "münchen.de")
            .forEach { assertEquals(HostAddress.Validation.Valid, HostAddress.validateHost(it), it) }
        assertEquals(HostAddress.Validation.Empty, HostAddress.validateHost("  "))
        listOf("bad host", "-leading.com", "a..b", "exa\$mple.com")
            .forEach { assertEquals(HostAddress.Validation.InvalidCharacters, HostAddress.validateHost(it), it) }
    }

    @Test
    fun `ipv4 rejects out of range and leading zeros`() {
        assertTrue(HostAddress.isIpv4("192.168.1.20"))
        assertFalse(HostAddress.isIpv4("256.1.1.1"))
        assertFalse(HostAddress.isIpv4("01.1.1.1"))
        assertFalse(HostAddress.isIpv4("1.1.1"))
    }

    @Test
    fun `ipv6 forms`() {
        assertTrue(HostAddress.isIpv6("2001:0db8:85a3:0000:0000:8a2e:0370:7334"))
        assertTrue(HostAddress.isIpv6("::ffff:192.168.1.1"))
        assertFalse(HostAddress.isIpv6("1::2::3"))
        assertFalse(HostAddress.isIpv6("12345::"))
    }

    @Test
    fun `parses host and port`() {
        assertEquals(HostAddress.HostPort("host", 2222), HostAddress.parse("host:2222"))
        assertEquals(HostAddress.HostPort("::1", 22), HostAddress.parse("[::1]:22"))
        assertEquals(HostAddress.HostPort("fe80::1", null), HostAddress.parse("fe80::1"))
        assertEquals("[::1]:22", HostAddress.format("::1", 22))
    }

    @Test
    fun `classifies local network addresses`() {
        listOf("192.168.1.5", "10.1.2.3", "172.20.0.1", "100.100.1.1", "nas.local", "printer", "fd12::1", "localhost")
            .forEach { assertTrue(HostAddress.isLocalNetworkAddress(it), it) }
        listOf("8.8.8.8", "example.com", "2001:4860::8888", "172.32.0.1")
            .forEach { assertFalse(HostAddress.isLocalNetworkAddress(it), it) }
    }
}
