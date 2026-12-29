import android.content.Context
import android.view.Surface
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nexcontrol.core.domain.ConnectionService
import com.nexcontrol.core.domain.CredentialService
import com.nexcontrol.core.domain.NetworkProbe
import com.nexcontrol.core.domain.SessionRegistry
import com.nexcontrol.core.domain.testing.FakeRepositories
import com.nexcontrol.core.domain.testing.Fixtures
import com.nexcontrol.core.model.RdpConfig
import com.nexcontrol.core.model.SessionState
import com.nexcontrol.core.security.AesGcmCipher
import com.nexcontrol.core.security.InMemorySecretStore
import com.nexcontrol.core.security.SecretVault
import com.nexcontrol.feature.rdp.session.RdpEngineFactory
import com.nexcontrol.feature.rdp.session.RdpSession
import com.nexcontrol.feature.rdp.session.RdpSessionManager
import com.nexcontrol.feature.rdp.ui.RdpViewModel
import com.nexcontrol.protocol.freerdp.FreeRdpEvents
import com.nexcontrol.protocol.freerdp.NetworkStats
import com.nexcontrol.protocol.freerdp.PointerShape
import com.nexcontrol.protocol.freerdp.RdpEngine
import com.nexcontrol.protocol.freerdp.ViewTransform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress
import java.net.ServerSocket
import java.time.Clock
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList
import javax.crypto.KeyGenerator
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Session lifecycle without native code (a fake engine): recreating the screen keeps the same session and does
 * not reconnect; rotating asks the server to resize instead of reconnecting; a server that breaks the connection
 * while resizing is only asked once.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class RdpSessionLifecycleTest {
    private class FakeEngine(val events: FreeRdpEvents) : RdpEngine {
        val starts = CopyOnWriteArrayList<List<String>>()
        val resizes = CopyOnWriteArrayList<Pair<Int, Int>>()
        override fun start(arguments: List<String>): Boolean = starts.add(arguments)
        override fun disconnect() = events.onClosed(false, null)
        override fun release() = Unit
        override fun attachSurface(surface: Surface) = Unit
        override fun detachSurface(surface: Surface) = Unit
        override fun setRenderingPaused(paused: Boolean) = Unit
        override fun setViewTransform(transform: ViewTransform) = Unit
        override fun setCursor(shape: PointerShape?) = Unit
        override fun setCursorPosition(x: Float, y: Float) = Unit
        override fun networkStats(): NetworkStats? = null
        override fun requestDesktopSize(width: Int, height: Int): Boolean = resizes.add(width to height)
        override fun sendPointer(x: Int, y: Int, flags: Int) = Unit
        override fun sendKey(virtualKey: Int, down: Boolean) = Unit
        override fun sendUnicode(codeUnit: Char) = Unit
        override fun sendClipboard(text: String) = Unit
    }

    private class FakeEngines : RdpEngineFactory {
        val created = CopyOnWriteArrayList<FakeEngine>()
        override fun unavailableReason(): String? = null
        override fun create(context: Context, events: FreeRdpEvents): RdpEngine = FakeEngine(events).also { created += it }
    }

    private val repos = FakeRepositories()
    private val engines = FakeEngines()
    private val clock = Clock.systemUTC()
    private val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
    private lateinit var manager: RdpSessionManager

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val vault = SecretVault(AesGcmCipher(KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()), InMemorySecretStore())
        val credentials = CredentialService(repos.credentials, vault, repos.connections, repos.devices, repos.routines, clock)
        manager = RdpSessionManager(
            ApplicationProvider.getApplicationContext(),
            repos.connections,
            ConnectionService(repos.connections, credentials, clock),
            credentials,
            repos.knownHosts,
            NetworkProbe(),
            SessionRegistry(),
            clock,
            engines,
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        server.close()
    }

    private fun connection() = Fixtures.connection("Desktop", RdpConfig(host = "127.0.0.1", port = server.localPort)).also {
        kotlinx.coroutines.runBlocking { repos.connections.upsert(it) }
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "timed out waiting for $what" }
            Thread.sleep(POLL_MS)
        }
    }

    private fun connectedSession(viewModel: RdpViewModel, connectionId: com.nexcontrol.core.model.ConnectionId): RdpSession {
        viewModel.open(connectionId, PORTRAIT_W, PORTRAIT_H)
        waitUntil("the engine") { engines.created.isNotEmpty() && engines.created.last().starts.isNotEmpty() }
        val session = viewModel.session.value!!
        // The engine reports the desktop size it negotiated (here: what the session asked for).
        val size = session.desktop.value!!
        session.onConnected(size.width, size.height)
        assertEquals(SessionState.CONNECTED, session.state.value)
        return session
    }

    @Test
    fun recreatingTheScreenKeepsTheSameSessionAndDoesNotReconnect() {
        val c = connection()
        val first = connectedSession(RdpViewModel(manager), c.id)

        // Activity recreated: a new screen (and view model) asks for the same connection, in landscape now.
        val recreated = RdpViewModel(manager)
        recreated.open(c.id, PORTRAIT_H, PORTRAIT_W)
        waitUntil("the session") { recreated.session.value != null }

        assertSame(first, recreated.session.value)
        assertEquals(1, engines.created.size, "no second engine")
        assertEquals(1, engines.created.single().starts.size, "no second connect")
        assertEquals(SessionState.CONNECTED, first.state.value)
    }

    @Test
    fun rotatingAsksTheServerToResizeAfterTheRotationSettles() {
        val session = connectedSession(RdpViewModel(manager), connection().id)
        val engine = engines.created.single()

        session.onWindowResized(PORTRAIT_H, PORTRAIT_W)
        session.onWindowResized(PORTRAIT_W, PORTRAIT_H) // rotated back within the debounce: nothing to do
        session.onWindowResized(PORTRAIT_H, PORTRAIT_W)
        waitUntil("the resize request") { engine.resizes.isNotEmpty() }
        Thread.sleep(DEBOUNCE_MARGIN_MS)

        assertEquals(1, engine.resizes.size, "debounced to one request: ${engine.resizes}")
        val (w, h) = engine.resizes.single()
        assertTrue(w > h, "landscape desktop requested: ${w}x$h")
        assertEquals(1, engines.created.size, "rotation never reconnects")
        assertEquals(SessionState.CONNECTED, session.state.value)
    }

    @Test
    fun aServerThatDropsTheConnectionWhileResizingIsOnlyAskedOnce() {
        val session = connectedSession(RdpViewModel(manager), connection().id)
        val engine = engines.created.single()
        session.onWindowResized(PORTRAIT_H, PORTRAIT_W)
        waitUntil("the resize request") { engine.resizes.isNotEmpty() }

        // xrdp 0.9 + FreeRDP 3: the connection drops right after the request; FreeRDP's auto-reconnect brings it back.
        session.onReconnecting(0)
        assertEquals(SessionState.RECONNECTING, session.state.value)
        session.onConnected(LANDSCAPE_DESKTOP_W, LANDSCAPE_DESKTOP_H)
        assertEquals(SessionState.CONNECTED, session.state.value)

        session.onWindowResized(PORTRAIT_W, PORTRAIT_H)
        Thread.sleep(DEBOUNCE_MARGIN_MS * 2)
        assertEquals(1, engine.resizes.size, "later rotations scale instead: ${engine.resizes}")
    }

    private companion object {
        const val PORTRAIT_W = 1280
        const val PORTRAIT_H = 2856
        const val LANDSCAPE_DESKTOP_W = 2408
        const val LANDSCAPE_DESKTOP_H = 1080
        const val TIMEOUT_MS = 10_000L
        const val POLL_MS = 20L
        const val DEBOUNCE_MARGIN_MS = 500L
    }
}
