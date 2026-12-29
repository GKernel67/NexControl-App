import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nexcontrol.core.domain.testing.Fixtures
import com.nexcontrol.core.model.ConnectionKind
import com.nexcontrol.core.model.SessionId
import com.nexcontrol.core.model.SessionInfo
import com.nexcontrol.core.model.SessionState
import com.nexcontrol.core.platform.NetworkStatus
import com.nexcontrol.core.platform.Transport
import com.nexcontrol.core.ui.theme.NexControlTheme
import com.nexcontrol.feature.home.DashboardStats
import com.nexcontrol.feature.home.HomeScreen
import com.nexcontrol.feature.home.HomeUiState
import com.nexcontrol.feature.home.QuickAction
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(AndroidJUnit4::class)
class HomeScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(state: HomeUiState, onQuick: (QuickAction) -> Unit = {}) = compose.setContent {
        NexControlTheme {
            HomeScreen(state, onQuick, {}, {}, {}, {}, {})
        }
    }

    @Test
    fun quickActionsInvokeCallbacks() {
        val actions = mutableListOf<QuickAction>()
        show(HomeUiState(loading = false, network = NetworkStatus(true, Transport.WIFI, false)), onQuick = { actions += it })
        compose.onNodeWithText("SSH").performClick()
        compose.onNodeWithText("Add connection").performClick()
        assertEquals(listOf(QuickAction.SSH, QuickAction.ADD_CONNECTION), actions)
    }

    @Test
    fun statusTilesAreAccessible() {
        show(
            HomeUiState(
                loading = false,
                network = NetworkStatus(true, Transport.WIFI, false),
                stats = DashboardStats(sshSessions = 2, devicesOnline = 3, devicesTotal = 5),
                recent = listOf(Fixtures.connection("Production Server").copy(lastConnectedAt = Fixtures.epoch)),
            ),
        )
        compose.onNodeWithContentDescription("SSH sessions: 2").assertIsDisplayed()
        compose.onNodeWithContentDescription("Devices online: 3 of 5").assertIsDisplayed()
        compose.onNodeWithText("Production Server").assertIsDisplayed()
    }

    @Test
    fun offlineBannerExplainsLimitations() {
        show(HomeUiState(loading = false, network = NetworkStatus.Offline))
        compose.onNodeWithText("You're offline").assertIsDisplayed()
    }

    @Test
    fun zeroStatsCollapseToOneLine() {
        show(HomeUiState(loading = false, network = NetworkStatus(true, Transport.WIFI, false)))
        compose.onNodeWithText("Nothing running right now").assertIsDisplayed()
        compose.onNodeWithContentDescription("SSH sessions: 0").assertDoesNotExist()
        compose.onNodeWithText("Wi-Fi").assertIsDisplayed()
    }

    @Test
    fun activeSessionsCardReturnsToSession() {
        val live = SessionInfo(SessionId("s1"), null, ConnectionKind.SSH, "build", SessionState.CONNECTED, Fixtures.epoch)
        val opened = mutableListOf<SessionInfo>()
        compose.setContent {
            NexControlTheme {
                HomeScreen(
                    HomeUiState(loading = false, network = NetworkStatus(true, Transport.WIFI, false), activeSessions = listOf(live, live.copy(id = SessionId("s2")))),
                    {}, {}, {}, {}, {}, {},
                    onOpenSession = { opened += it },
                )
            }
        }
        compose.onNodeWithContentDescription("2 active sessions").performClick()
        assertEquals(listOf(live), opened)
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp", fontScale = 1.5f)
    fun quickActionTilesStayEqualAndReadableAtLargeFont() {
        show(HomeUiState(loading = false, network = NetworkStatus(true, Transport.WIFI, false)))
        // Regression (D7): tiles in a row had different heights and "Add connection" was truncated.
        val heights = listOf("SSH", "Remote desktop", "SQL").map { label ->
            compose.onNode(hasClickAction() and hasText(label)).fetchSemanticsNode().size.height
        }
        assertEquals(1, heights.toSet().size, "equal heights in a row: $heights")
        compose.onNodeWithText("Add connection").assertIsDisplayed()
    }
}
