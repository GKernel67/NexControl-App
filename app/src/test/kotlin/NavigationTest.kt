import android.app.Application
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasText
import androidx.navigation.NavGraph
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.DialogNavigator
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.testing.TestNavHostController
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nexcontrol.app.navigation.ConnectionRouter
import com.nexcontrol.app.navigation.DatabasesDestination
import com.nexcontrol.app.navigation.ShortcutRouter
import androidx.navigation.toRoute
import com.nexcontrol.app.navigation.TopLevel
import com.nexcontrol.app.navigation.isImmersive
import com.nexcontrol.app.navigation.motionKind
import com.nexcontrol.app.navigation.of
import com.nexcontrol.app.navigation.openTab
import com.nexcontrol.core.domain.testing.Fixtures
import com.nexcontrol.core.model.Connection
import com.nexcontrol.core.model.ConnectionId
import com.nexcontrol.core.model.DeviceEndpoint
import com.nexcontrol.core.model.IotHubConfig
import com.nexcontrol.core.model.IotHubType
import com.nexcontrol.core.model.ConnectionKind
import com.nexcontrol.core.model.SessionId
import com.nexcontrol.core.model.SessionInfo
import com.nexcontrol.core.model.SessionState
import com.nexcontrol.core.ui.motion.NexTransitions
import com.nexcontrol.feature.connections.ConnectionDetailDestination
import com.nexcontrol.feature.connections.ConnectionEditorDestination
import com.nexcontrol.feature.connections.ConnectionsDestination
import com.nexcontrol.feature.connections.list.ConnectionsRequest
import com.nexcontrol.feature.connections.list.KindFilter
import com.nexcontrol.feature.connections.navigateToConnectionEditor
import com.nexcontrol.feature.connections.pendingConnectionsRequest
import com.nexcontrol.feature.home.HomeDestination
import com.nexcontrol.feature.iot.DevicesDestination
import com.nexcontrol.feature.iot.IotHubDestination
import com.nexcontrol.feature.home.QuickAction
import com.nexcontrol.feature.home.SearchDestination
import com.nexcontrol.feature.rdp.RdpDestination
import com.nexcontrol.feature.rdp.navigateToRdp
import com.nexcontrol.feature.settings.PinSetupDestination
import com.nexcontrol.feature.settings.SettingsDestination
import com.nexcontrol.feature.ssh.SshDestination
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import kotlin.reflect.KClass
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The real routing helpers (openTab, quick actions, launcher shortcuts) on a NavHost with the app's real
 * route types and placeholder screens.
 */
@Config(application = Application::class)
@RunWith(AndroidJUnit4::class)
class NavigationTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var nav: TestNavHostController
    private val router by lazy { ConnectionRouter(nav) }

    private fun start() {
        compose.setContent {
            val context = LocalContext.current
            nav = androidx.compose.runtime.remember {
                TestNavHostController(context).apply {
                    navigatorProvider.addNavigator(ComposeNavigator())
                    navigatorProvider.addNavigator(DialogNavigator())
                }
            }
            NavHost(nav, startDestination = HomeDestination) {
                composable<HomeDestination> { ScrollingColumn("home") }
                composable<ConnectionsDestination> { ScrollingList("connections") }
                composable<DatabasesDestination> { Text("Databases") }
                composable<SettingsDestination> { Text("Settings") }
                composable<SearchDestination> { Text("Search") }
                composable<SshDestination> { Text("SSH hub") }
                composable<ConnectionEditorDestination> { Text("Editor") }
                composable<PinSetupDestination> { Text("PIN setup") }
                composable<RdpDestination> { Text("Remote desktop") }
                composable<DevicesDestination> { Text("Devices") }
                composable<IotHubDestination> { Text("Hub") }
                composable<ConnectionDetailDestination> { Text("Connection details") }
            }
        }
        compose.waitForIdle()
    }

    private fun act(block: () -> Unit) {
        compose.runOnUiThread(block)
        compose.waitForIdle()
    }

    /** The back stack below the graph, as route classes: [Home], [Home, Connections], ... */
    private fun stack(): List<KClass<*>> = nav.backStack.map { it.destination }.filterNot { it is NavGraph }.map { destination ->
        ROUTES.first { destination.hasRoute(it) }
    }

    private fun shortcut(target: String) =
        Intent(ShortcutRouter.ACTION_SHORTCUT).putExtra(ShortcutRouter.EXTRA_TARGET, target)

    @Test
    fun everyQuickActionLandsOnItsDestination() {
        start()
        val expected = mapOf(
            QuickAction.SSH to listOf(HomeDestination::class, SshDestination::class),
            QuickAction.RDP to listOf(HomeDestination::class, ConnectionsDestination::class),
            QuickAction.SQL to listOf(HomeDestination::class, DatabasesDestination::class),
            QuickAction.WEB to listOf(HomeDestination::class, ConnectionsDestination::class),
            QuickAction.DEVICES to listOf(HomeDestination::class, DevicesDestination::class),
            QuickAction.ADD_CONNECTION to listOf(HomeDestination::class, ConnectionsDestination::class),
        )
        val requests = mapOf(
            QuickAction.RDP to ConnectionsRequest(filter = KindFilter.RDP),
            QuickAction.WEB to ConnectionsRequest(filter = KindFilter.WEB),
            QuickAction.ADD_CONNECTION to ConnectionsRequest(pickKind = true),
        )
        expected.forEach { (action, stack) ->
            act { nav.popBackStack(HomeDestination, inclusive = false) }
            assertEquals(listOf(HomeDestination::class), stack(), "starts on Home")
            act { router.quickAction(action) }
            // A tab switch leaves [Home, Tab]; a push adds exactly one screen to [Home].
            assertEquals(stack, stack(), "$action")
            requests[action]?.let { request ->
                assertEquals(request, nav.currentBackStackEntry?.pendingConnectionsRequest(), "$action hands its filter to the reused tab")
            }
        }
    }

    @Test
    fun activeSessionsBarReturnsToTheRunningSession() {
        start()
        fun session(kind: ConnectionKind, id: ConnectionId?) =
            SessionInfo(SessionId("s"), id, kind, "title", SessionState.CONNECTED, java.time.Instant.EPOCH)
        act { nav.openTab(TopLevel.CONNECTIONS) }
        act { router.session(session(ConnectionKind.SSH, ConnectionId("a"))) }
        assertEquals(listOf(HomeDestination::class, ConnectionsDestination::class, SshDestination::class), stack(), "SSH: the session tabs")
        act { nav.popBackStack() }
        act { router.session(session(ConnectionKind.RDP, ConnectionId("b"))) }
        assertEquals(listOf(HomeDestination::class, ConnectionsDestination::class, RdpDestination::class), stack(), "RDP: its desktop")
        act { compose.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(listOf(HomeDestination::class, ConnectionsDestination::class), stack(), "Back returns to the tab")
    }

    @Test
    fun homeAssistantHubsAndDevicesOpenTheirScreens() {
        start()
        val hub = Connection(ConnectionId("hub"), "Home", config = IotHubConfig(IotHubType.HOME_ASSISTANT, host = "ha.lan"), createdAt = java.time.Instant.EPOCH, updatedAt = java.time.Instant.EPOCH)
        act { router.open(hub) }
        assertEquals(listOf(HomeDestination::class, IotHubDestination::class), stack(), "tap = connect for a Home Assistant hub")
        act { compose.activity.onBackPressedDispatcher.onBackPressed() }
        act { router.session(SessionInfo(SessionId("s"), hub.id, ConnectionKind.IOT_HUB, "Home", SessionState.CONNECTED, java.time.Instant.EPOCH)) }
        assertEquals(listOf(HomeDestination::class, IotHubDestination::class), stack(), "the active-sessions bar returns to the hub")
        act { compose.activity.onBackPressedDispatcher.onBackPressed() }
        val lamp = Fixtures.plug().copy(hubConnectionId = hub.id, endpoint = DeviceEndpoint.HomeAssistant("light.lamp"))
        act { router.device(lamp) }
        assertEquals("light.lamp", nav.currentBackStackEntry!!.toRoute<IotHubDestination>().entityId, "a device opens its entity in the hub")
        act { compose.activity.onBackPressedDispatcher.onBackPressed() }
        act { router.device(Fixtures.plug()) }
        assertEquals(listOf(HomeDestination::class, DevicesDestination::class), stack(), "devices without a hub are listed")
        val mqtt = hub.copy(id = ConnectionId("mqtt"), config = IotHubConfig(IotHubType.MQTT_BROKER, host = "mqtt.lan"))
        act { nav.popBackStack(HomeDestination, inclusive = false) }
        act { router.open(mqtt) }
        assertTrue(nav.currentDestination!!.hasRoute(ConnectionDetailDestination::class), "an MQTT broker has no live screen yet: details")
    }

    @Test
    fun everyLauncherShortcutLandsOnItsDestination() {
        start()
        val expected = mapOf(
            "ssh" to listOf(HomeDestination::class, SshDestination::class),
            "rdp" to listOf(HomeDestination::class, ConnectionsDestination::class),
            "sql" to listOf(HomeDestination::class, DatabasesDestination::class),
            "devices" to listOf(HomeDestination::class, DevicesDestination::class),
            "add" to listOf(HomeDestination::class, ConnectionsDestination::class),
        )
        expected.forEach { (target, stack) ->
            act { nav.popBackStack(HomeDestination, inclusive = false) }
            act { ShortcutRouter.route(shortcut(target), nav) }
            assertEquals(stack, stack(), target)
        }
        // From anywhere: a tab target still ends on [Home, Tab]; a push adds exactly one screen.
        act { ShortcutRouter.route(shortcut("ssh"), nav) }
        act { ShortcutRouter.route(shortcut("sql"), nav) }
        assertEquals(listOf(HomeDestination::class, DatabasesDestination::class), stack())
        act { ShortcutRouter.route(shortcut("ssh"), nav) }
        assertEquals(listOf(HomeDestination::class, DatabasesDestination::class, SshDestination::class), stack())
    }

    @Test
    fun repeatingAnActionOrTappingItsTabNeverDuplicates() {
        start()
        act { router.quickAction(QuickAction.RDP) }
        act { router.quickAction(QuickAction.RDP) }
        assertEquals(listOf(HomeDestination::class, ConnectionsDestination::class), stack())
        act { nav.openTab(TopLevel.CONNECTIONS) }
        assertEquals(listOf(HomeDestination::class, ConnectionsDestination::class), stack())

        act { router.quickAction(QuickAction.SQL) }
        act { nav.openTab(TopLevel.DATABASES) }
        assertEquals(listOf(HomeDestination::class, DatabasesDestination::class), stack())

        act { nav.openTab(TopLevel.HOME) }
        act { router.quickAction(QuickAction.SSH) }
        act { router.quickAction(QuickAction.SSH) }
        assertEquals(listOf(HomeDestination::class, SshDestination::class), stack())

        act { nav.openTab(TopLevel.SETTINGS) }
        act { nav.openTab(TopLevel.SETTINGS) }
        assertEquals(listOf(HomeDestination::class, SettingsDestination::class), stack())
    }

    @Test
    fun backFromATabReturnsHome() {
        start()
        TopLevel.entries.filter { it != TopLevel.HOME }.forEach { tab ->
            act { nav.openTab(tab) }
            act { compose.activity.onBackPressedDispatcher.onBackPressed() }
            assertEquals(listOf(HomeDestination::class), stack(), "back from $tab")
            assertTrue(!compose.activity.isFinishing)
        }
    }

    @Test
    fun homeButtonLeavesAScreenOpenedFromHome() {
        start()
        listOf(QuickAction.SSH, QuickAction.DEVICES).forEach { action ->
            act { router.quickAction(action) }
            act { nav.openTab(TopLevel.HOME) }
            assertEquals(listOf(HomeDestination::class), stack(), "Home from $action")
        }
        // A session opened from another tab: Home shows Home, and the tab is still restorable.
        act { nav.openTab(TopLevel.CONNECTIONS) }
        act { nav.navigate(SshDestination()) }
        act { nav.openTab(TopLevel.HOME) }
        assertEquals(listOf(HomeDestination::class), stack(), "Home from a session opened in Connections")
    }

    @Test
    fun backFromHomeLeavesTheApp() {
        start()
        act { compose.activity.onBackPressedDispatcher.onBackPressed() }
        assertTrue(compose.activity.isFinishing)
    }

    @Test
    fun theSelectedTabMatchesTheVisibleScreen() {
        start()
        assertEquals(TopLevel.HOME, TopLevel.of(nav.currentDestination))
        listOf(TopLevel.CONNECTIONS, TopLevel.DATABASES, TopLevel.SETTINGS, TopLevel.HOME).forEach { tab ->
            act { nav.openTab(tab) }
            assertEquals(tab, TopLevel.of(nav.currentDestination))
        }
        act { router.quickAction(QuickAction.RDP) }
        assertEquals(TopLevel.CONNECTIONS, TopLevel.of(nav.currentDestination))
        act { router.quickAction(QuickAction.SSH) }
        assertNull(TopLevel.of(nav.currentDestination), "a pushed screen is not a tab")
        act { ShortcutRouter.route(shortcut("sql"), nav) }
        assertEquals(TopLevel.DATABASES, TopLevel.of(nav.currentDestination))
    }

    @Test
    fun everyDestinationGetsTheIntendedMotion() {
        start()
        fun current() = nav.currentBackStackEntry!!
        assertEquals(NexTransitions.Kind.TAB, current().motionKind())
        act { nav.openTab(TopLevel.SETTINGS) }
        assertEquals(NexTransitions.Kind.TAB, current().motionKind())
        act { nav.navigate(PinSetupDestination) }
        assertEquals(NexTransitions.Kind.MODAL, current().motionKind(), "PIN setup is a task on top")
        assertTrue(current().isImmersive())
        act { nav.popBackStack() }
        act { nav.navigateToConnectionEditor(null, ConnectionKind.SSH) }
        assertEquals(NexTransitions.Kind.MODAL, current().motionKind(), "a new connection is a task on top")
        act { nav.popBackStack() }
        act { nav.navigateToConnectionEditor(ConnectionId("c1"), ConnectionKind.SSH) }
        assertEquals(NexTransitions.Kind.PUSH, current().motionKind(), "editing is a step deeper")
        assertTrue(!current().isImmersive(), "a tablet rail may stay")
        act { nav.navigateToRdp(ConnectionId("c1")) }
        assertEquals(NexTransitions.Kind.PUSH, current().motionKind())
        assertTrue(current().isImmersive(), "sessions hide every navigation element")
        act { nav.navigate(SearchDestination) }
        assertEquals(NexTransitions.Kind.PUSH, current().motionKind())
    }

    @Test
    fun switchingTabsKeepsTheListScrollPosition() {
        start()
        act { nav.openTab(TopLevel.CONNECTIONS) }
        compose.onNodeWithTag("connections").performScrollToIndex(40)
        compose.onNodeWithText("connections 40").assertIsDisplayed()

        act { nav.openTab(TopLevel.DATABASES) }
        compose.onNodeWithText("Databases").assertIsDisplayed()
        act { nav.openTab(TopLevel.CONNECTIONS) }
        compose.onNodeWithText("connections 40").assertIsDisplayed()
        compose.onNodeWithText("connections 0").assertDoesNotExist()
    }

    @Test
    fun backAfterAQuickActionReturnsHomeAtTheSameScrollPosition() {
        start()
        compose.onNodeWithTag("home").performScrollToNode(hasText("home 30"))
        compose.onNodeWithText("home 30").assertIsDisplayed()
        act { router.quickAction(QuickAction.RDP) }
        act { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("home 30").assertIsDisplayed()
    }

    private companion object {
        val ROUTES = listOf(
            HomeDestination::class, ConnectionsDestination::class, DatabasesDestination::class, SettingsDestination::class,
            SearchDestination::class, SshDestination::class, ConnectionEditorDestination::class, PinSetupDestination::class,
            RdpDestination::class, DevicesDestination::class, IotHubDestination::class,
        )
    }
}

@Composable
private fun ScrollingList(tag: String) {
    LazyColumn(Modifier.testTag(tag)) {
        items(100) { Text("$tag $it") }
    }
}

@Composable
private fun ScrollingColumn(tag: String) {
    Column(Modifier.testTag(tag).verticalScroll(rememberScrollState())) {
        repeat(60) { Text("$tag $it") }
    }
}
