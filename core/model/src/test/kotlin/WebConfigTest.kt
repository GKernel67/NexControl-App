import com.nexcontrol.core.model.WebConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WebConfigTest {
    @Test
    fun schemeLessUrlDefaultsToHttps() {
        val c = WebConfig(url = "10.0.0.30:8006")
        assertTrue(c.isValid)
        assertFalse(c.hasExplicitScheme)
        assertEquals("https://10.0.0.30:8006", c.resolvedUrl)
        assertEquals("10.0.0.30", c.host)
        assertEquals(8006, c.port)
        assertEquals("http://10.0.0.30:8006", c.httpFallbackUrl)
        assertFalse(c.isCleartext)
    }

    @Test
    fun explicitHttpToLocalHostIsAllowedButRemoteNeedsOptIn() {
        assertTrue(WebConfig(url = "http://10.0.0.30:8080").cleartextAllowed)
        assertFalse(WebConfig(url = "http://example.com").cleartextAllowed)
        assertTrue(WebConfig(url = "http://example.com", allowInsecureRemote = true).cleartextAllowed)
        assertTrue(WebConfig(url = "https://example.com").cleartextAllowed)
    }

    @Test
    fun invalidUrlsAreRejected() {
        assertFalse(WebConfig(url = "ftp://host").isValid)
        assertFalse(WebConfig(url = "https://").isValid)
    }
}

class RdpConfigCompatibilityTest {
    @Test
    fun configsSavedBeforeTheNewSettingsStillDecodeWithDefaults() {
        // Exactly what an RDP connection saved by the previous version looks like (no new fields).
        val saved = """{"type":"rdp","host":"10.0.0.5","port":3389,"username":"alice","domain":"","credentialId":null,""" +
            """"resolution":{"type":"fit"},"colorDepth":"BPP_16","security":"NEGOTIATE","clipboard":true,"audio":"OFF",""" +
            """"performance":{"wallpaper":false,"fullWindowDrag":false,"menuAnimations":false,"themes":true,"fontSmoothing":true,""" +
            """"desktopComposition":false},"defaultInputMode":"TOUCH","connectTimeoutSeconds":20}"""
        val config = com.nexcontrol.core.model.ModelJson.decodeFromString(com.nexcontrol.core.model.ConnectionConfig.serializer(), saved) as com.nexcontrol.core.model.RdpConfig
        assertEquals(com.nexcontrol.core.model.RdpInputMode.TOUCH, config.defaultInputMode) // kept, not reset
        assertEquals(com.nexcontrol.core.model.RdpConfig.DEFAULT_CURSOR_SPEED, config.cursorSpeed)
        assertTrue(config.naturalScrolling)
        assertEquals(com.nexcontrol.core.model.RdpOrientation.AUTO, config.orientation)
        assertEquals(com.nexcontrol.core.model.RdpCodec.AUTO, config.codec)
    }

    @Test
    fun newConnectionsDefaultToTrackpadMode() {
        assertEquals(com.nexcontrol.core.model.RdpInputMode.MOUSE, com.nexcontrol.core.model.RdpConfig(host = "h").defaultInputMode)
    }
}
