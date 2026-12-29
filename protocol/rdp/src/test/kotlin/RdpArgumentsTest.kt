import com.nexcontrol.core.common.ErrorKind
import com.nexcontrol.core.model.RdpAudioMode
import com.nexcontrol.core.model.RdpColorDepth
import com.nexcontrol.core.model.RdpConfig
import com.nexcontrol.core.model.RdpPerformance
import com.nexcontrol.core.model.RdpResolution
import com.nexcontrol.core.model.RdpSecurity
import com.nexcontrol.protocol.rdp.DesktopSize
import com.nexcontrol.protocol.rdp.RdpArguments
import com.nexcontrol.protocol.rdp.RdpCertificate
import com.nexcontrol.protocol.rdp.RdpCertificates
import com.nexcontrol.protocol.rdp.RdpErrors
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RdpArgumentsTest {
    private val base = RdpConfig(host = "10.0.0.5", port = 13389, username = "alice", domain = "LAB")

    @Test
    fun mapsEndpointAndIdentityButNeverThePassword() {
        val args = RdpArguments.build(base, DesktopSize(1920, 1080))
        assertEquals("nexcontrol", args.first())
        assertContains(args, "/v:10.0.0.5")
        assertContains(args, "/port:13389")
        assertContains(args, "/u:alice")
        assertContains(args, "/d:LAB")
        assertContains(args, "/size:1920x1080")
        assertContains(args, "/gdi:sw")
        assertTrue(args.none { it.startsWith("/p:") }, "password must come from the auth callback")
        assertTrue(args.none { it.startsWith("/cert:") }, "certificate checks must never be disabled")
    }

    @Test
    fun mapsSecurityModes() {
        assertTrue(RdpArguments.build(base, DesktopSize(800, 600)).none { it.startsWith("/sec:") })
        assertContains(RdpArguments.build(base.copy(security = RdpSecurity.NLA), DesktopSize(800, 600)), "/sec:nla")
        assertContains(RdpArguments.build(base.copy(security = RdpSecurity.TLS), DesktopSize(800, 600)), "/sec:tls")
    }

    @Test
    fun mapsDepthAudioClipboardTimeoutAndPerformance() {
        val args = RdpArguments.build(
            base.copy(
                colorDepth = RdpColorDepth.BPP_32,
                audio = RdpAudioMode.PLAY_ON_SERVER,
                clipboard = false,
                connectTimeoutSeconds = 30,
                performance = RdpPerformance(wallpaper = true, themes = false),
            ),
            DesktopSize(800, 600),
        )
        assertContains(args, "/bpp:32")
        assertContains(args, "/audio-mode:1")
        assertContains(args, "-clipboard")
        assertContains(args, "/timeout:30000")
        assertContains(args, "+wallpaper")
        assertContains(args, "-themes")
        assertContains(RdpArguments.build(base, DesktopSize(800, 600)), "/audio-mode:2")
    }

    @Test
    fun omitsEmptyUserAndDomain() {
        val args = RdpArguments.build(RdpConfig(host = "h"), DesktopSize(800, 600))
        assertTrue(args.none { it.startsWith("/u:") || it.startsWith("/d:") })
    }

    @Test
    fun fitDeviceFollowsTheWindowOrientationAndIsBounded() {
        // Portrait phone -> portrait desktop (the server reflows it after rotation via Display Control).
        val portraitPhone = RdpArguments.desktopSize(RdpResolution.FitDevice, 1280, 2856)
        assertTrue(portraitPhone.height > portraitPhone.width)
        assertEquals(1080, portraitPhone.width)
        assertEquals(0, portraitPhone.width % 8)
        val landscapePhone = RdpArguments.desktopSize(RdpResolution.FitDevice, 2856, 1280)
        assertTrue(landscapePhone.width > landscapePhone.height)
        assertEquals(1080, landscapePhone.height)
        val tablet = RdpArguments.desktopSize(RdpResolution.FitDevice, 2560, 1600)
        assertEquals(1080, tablet.height)
        val small = RdpArguments.desktopSize(RdpResolution.FitDevice, 320, 240)
        assertTrue(small.width >= 480 && small.height >= 480)
        assertEquals(DesktopSize(1920, 1080), RdpArguments.desktopSize(RdpResolution.Fixed(1920, 1080), 1, 1))
    }

    @Test
    fun mapsCodecPreference() {
        assertEquals("/gfx:AVC420,progressive", RdpArguments.gfx(com.nexcontrol.core.model.RdpCodec.AUTO, hardwareH264 = true))
        assertEquals("/gfx:progressive", RdpArguments.gfx(com.nexcontrol.core.model.RdpCodec.AUTO, hardwareH264 = false))
        assertEquals("/gfx:AVC420,progressive", RdpArguments.gfx(com.nexcontrol.core.model.RdpCodec.H264, hardwareH264 = false))
        assertEquals("/gfx:progressive", RdpArguments.gfx(com.nexcontrol.core.model.RdpCodec.REMOTEFX, hardwareH264 = true))
        assertEquals("-gfx", RdpArguments.gfx(com.nexcontrol.core.model.RdpCodec.BITMAP, hardwareH264 = true))
    }

    @Test
    fun fitDeviceLoadsDisplayControlAndFixedDoesNot() {
        assertContains(RdpArguments.build(base, DesktopSize(1080, 2408)), "/disp")
        assertTrue(RdpArguments.build(base.copy(resolution = RdpResolution.Fixed(1920, 1080)), DesktopSize(1920, 1080)).none { it == "/disp" })
    }

    @Test
    fun lowBandwidthDropsColourDepthAndEffects() {
        val args = RdpArguments.build(
            base.copy(colorDepth = RdpColorDepth.BPP_32, performance = RdpPerformance(wallpaper = true, themes = true)),
            DesktopSize(800, 600),
            com.nexcontrol.protocol.rdp.RdpSessionOptions(lowBandwidth = true),
        )
        assertContains(args, "/bpp:16")
        assertContains(args, "-wallpaper")
        assertContains(args, "-themes")
        assertContains(args, "/network:modem")
    }

    @Test
    fun classifiesFreeRdpErrors() {
        assertEquals(ErrorKind.AUTHENTICATION_FAILED, RdpErrors.classify("Logon failed.", "h").kind)
        assertEquals(ErrorKind.AUTHENTICATION_FAILED, RdpErrors.classify("Wrong password supplied.", "h").kind)
        assertEquals(ErrorKind.PERMISSION_DENIED, RdpErrors.classify("Account locked out.", "h").kind)
        assertEquals(ErrorKind.DNS_FAILURE, RdpErrors.classify("The DNS host name was not found.", "h").kind)
        assertEquals(ErrorKind.TLS_FAILURE, RdpErrors.classify("The connection failed at TLS connect.", "h").kind)
        assertEquals(ErrorKind.CANCELLED, RdpErrors.classify("The connection was cancelled.", "h").kind)
        assertEquals(ErrorKind.CERTIFICATE_UNTRUSTED, RdpErrors.classify("The connection failed at TLS connect.", "h", certificateRejected = true).kind)
        assertEquals(ErrorKind.PROTOCOL_ERROR, RdpErrors.classify("Something new", "h").kind)
        assertEquals("Logon failed.", RdpErrors.classify("Logon failed.", "h").technicalDetail)
        assertTrue(RdpErrors.isSpecific("Account locked out."))
        assertFalse(RdpErrors.isSpecific("Logon failed."))
    }

    @Test
    fun recognisesSessionsTheServerEndedOnPurpose() {
        assertTrue(RdpErrors.isServerEndedSession("The disconnection was initiated by the user logging off their session on the server."))
        assertTrue(RdpErrors.isServerEndedSession("The session was disconnected because another user connected to the session."))
        assertTrue(RdpErrors.isServerEndedSession("The idle session limit timer on the server has elapsed."))
        assertFalse(RdpErrors.isServerEndedSession("The connection transport layer failed."))
        assertFalse(RdpErrors.isServerEndedSession(null))
    }

    @Test
    fun normalisesFingerprints() {
        assertEquals("ab:cd:ef:01", RdpCertificates.normalizeFingerprint("AB:CD:EF:01", 0))
        assertEquals("ab:cd:ef:01", RdpCertificates.normalizeFingerprint("sha256:abcdef01", 0))
        val der = byteArrayOf(1, 2, 3, 4)
        val pem = "-----BEGIN CERTIFICATE-----\n" + Base64.getEncoder().encodeToString(der) + "\n-----END CERTIFICATE-----\n"
        assertEquals(RdpCertificates.sha256(der), RdpCertificates.normalizeFingerprint(pem, RdpCertificate.FLAG_FP_IS_PEM))
        assertEquals(95, RdpCertificates.sha256(der).length) // 32 bytes as aa:bb:… (32*2 + 31)
    }
}
