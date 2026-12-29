import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nexcontrol.core.domain.ConnectionService
import com.nexcontrol.core.domain.CredentialService
import com.nexcontrol.core.domain.SessionRegistry
import com.nexcontrol.core.domain.testing.FakeRepositories
import com.nexcontrol.core.domain.testing.Fixtures
import com.nexcontrol.core.security.AesGcmCipher
import com.nexcontrol.core.security.InMemorySecretStore
import com.nexcontrol.core.security.SecretVault
import com.nexcontrol.core.ui.theme.NexControlTheme
import com.nexcontrol.feature.connections.list.ConnectionsRoute
import com.nexcontrol.feature.connections.list.ConnectionsViewModel
import com.nexcontrol.feature.connections.list.KindFilter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.ZoneOffset
import javax.crypto.KeyGenerator
import kotlin.test.assertEquals

/** Phone-sized screen, so the whole list and its empty states fit. */
@Config(qualifiers = "w411dp-h891dp")
@RunWith(AndroidJUnit4::class)
class ConnectionsScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val repos = FakeRepositories()

    private fun viewModel(): ConnectionsViewModel {
        val clock = Clock.fixed(Fixtures.epoch, ZoneOffset.UTC)
        val vault = SecretVault(AesGcmCipher(KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()), InMemorySecretStore())
        val credentials = CredentialService(repos.credentials, vault, repos.connections, repos.devices, repos.routines, clock)
        return ConnectionsViewModel(repos.connections, repos.folders, ConnectionService(repos.connections, credentials, clock), SessionRegistry())
    }

    private fun show() {
        val vm = viewModel()
        compose.setContent {
            NexControlTheme {
                ConnectionsRoute(initialFilter = KindFilter.ALL, onConnect = {}, onEdit = {}, onCreate = {}, viewModel = vm)
            }
        }
    }

    private fun deleteFromMenu() {
        compose.onAllNodesWithContentDescription("More options")[0].performClick()
        compose.onNodeWithText("Delete").performClick()
    }

    @Test
    fun undoRestoresADeletedConnection() {
        runBlocking { repos.connections.upsert(Fixtures.connection("old-box")) }
        show()
        compose.onNodeWithText("old-box").assertIsDisplayed()
        // Regression (D6): the FAB's label must be part of the button TalkBack focuses.
        compose.onNodeWithText("New connection").assertIsDisplayed().assertHasClickAction()
        deleteFromMenu()
        compose.onNodeWithText("“old-box” deleted").assertIsDisplayed()
        compose.onNodeWithText("old-box").assertDoesNotExist()
        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("old-box").assertIsDisplayed()
        assertEquals(1, runBlocking { repos.connections.observeAll().first().size })
    }

    @Test
    fun undoAfterSwipeDeleteKeepsTheConnection() {
        // Regression (D5): the restored row came back in its saved "dismissed" swipe state and deleted itself again.
        runBlocking { repos.connections.upsert(Fixtures.connection("old-box")) }
        show()
        compose.onNodeWithText("old-box").performTouchInput { swipeLeft() }
        compose.onNodeWithText("“old-box” deleted").assertIsDisplayed()
        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("old-box").assertIsDisplayed()
        compose.onNodeWithText("“old-box” deleted").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(15_000)
        compose.waitForIdle()
        assertEquals(1, runBlocking { repos.connections.observeAll().first().size })
    }

    @Test
    fun deleteIsCommittedWhenTheSnackbarIsDismissed() {
        runBlocking { repos.connections.upsert(Fixtures.connection("old-box")) }
        show()
        deleteFromMenu()
        compose.onAllNodesWithContentDescription("Dismiss")[0].performClick()
        compose.waitForIdle()
        compose.waitUntil(timeoutMillis = 5_000) { runBlocking { repos.connections.observeAll().first().isEmpty() } }
    }

    @Test
    fun noResultsSaysWhatWasSearchedAndClearsFilters() {
        runBlocking { repos.connections.upsert(Fixtures.connection("old-box")) }
        show()
        compose.onNodeWithText("Search connections, hosts, tags").performClick()
        compose.onNodeWithText("Search connections, hosts, tags").performTextInput("zzz")
        compose.onNodeWithText("Nothing matches “zzz” in all connections.").assertIsDisplayed()
        compose.onNodeWithText("Clear filters").performClick()
        compose.onNodeWithText("old-box").assertIsDisplayed()
    }
}
