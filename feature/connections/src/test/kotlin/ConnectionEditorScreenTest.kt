import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.toSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nexcontrol.core.model.ConnectionKind
import com.nexcontrol.core.ui.theme.NexControlTheme
import com.nexcontrol.feature.connections.editor.ConnectionEditorScreen
import com.nexcontrol.feature.connections.editor.EditorForm
import com.nexcontrol.feature.connections.editor.EditorUiState
import com.nexcontrol.feature.connections.editor.CredentialChoice
import com.nexcontrol.feature.connections.editor.FieldError
import com.nexcontrol.feature.connections.editor.TestState
import com.nexcontrol.feature.connections.editor.parseEndpoint
import com.nexcontrol.feature.connections.editor.withHostInput
import com.nexcontrol.core.model.SshConfig
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class ConnectionEditorScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(state: EditorUiState, onSave: () -> Unit = {}, onEdit: ((EditorForm) -> EditorForm) -> Unit = {}) {
        compose.setContent {
            NexControlTheme {
                ConnectionEditorScreen(
                    state = state,
                    folders = emptyList(),
                    credentials = emptyList(),
                    showBack = true,
                    onBack = {},
                    onEdit = onEdit,
                    onConfig = {},
                    onSave = onSave,
                    onDelete = {},
                    onTest = {},
                    onGenerateKey = {},
                    onImportKey = {},
                    onImportSqlite = {},
                )
            }
        }
    }

    @Test
    fun showsValidationErrorsInline() {
        show(EditorUiState(loading = false, form = EditorForm.new(ConnectionKind.SSH), errors = setOf(FieldError.NAME_REQUIRED, FieldError.HOST_REQUIRED)))
        compose.onNodeWithText("Enter a name").assertIsDisplayed()
        compose.onNodeWithText("Enter a host name or IP address").assertIsDisplayed()
    }

    @Test
    fun saveAndEditCallbacks() {
        var saved = false
        val edits = mutableListOf<EditorForm>()
        val form = EditorForm.new(ConnectionKind.SSH)
        show(EditorUiState(loading = false, form = form), onSave = { saved = true }, onEdit = { edits += it(form) })
        compose.onNodeWithText("Name").performTextInput("Production")
        assertEquals("Production", edits.last().name)
        compose.onAllNodesWithText("Save")[0].performClick()
        assertTrue(saved)
    }

    @Test
    fun saveStaysVisibleWithALongTestResult() {
        // Robolectric measures a character as about one pixel, so the text has to be far longer than on a phone.
        val result = TestState.Success(554, "MariaDB 11.8.10 " + "x".repeat(2_000))
        show(EditorUiState(loading = false, form = EditorForm.new(ConnectionKind.DATABASE), test = result))
        compose.onNodeWithText("MariaDB 11.8.10", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Save").assertIsDisplayed()
    }

    @Test
    fun overflowMenuOpensAtItsOwnButton() {
        show(EditorUiState(loading = false, form = EditorForm.new(ConnectionKind.SSH).copy(isNew = false)))
        val button = compose.onNodeWithContentDescription("More options").onScreen()
        compose.onNodeWithContentDescription("More options").performClick()
        val delete = compose.onNodeWithText("Delete").onScreen()
        // It used to open under the favourite star, at the other end of the actions.
        assertTrue(button.center.x in delete.left..delete.right, "button $button, menu item $delete")
    }

    @Test
    fun dropdownIsAsWideAsItsField() {
        show(EditorUiState(loading = false, form = EditorForm.new(ConnectionKind.DATABASE)))
        val field = compose.onNodeWithText("PostgreSQL").onScreen()
        compose.onNodeWithText("PostgreSQL").performTouchInput { click() }
        val option = compose.onNodeWithText("MariaDB").onScreen()
        assertEquals(field.width, option.width, 1f)
        assertEquals(field.left, option.left, 1f)
    }

    private fun SemanticsNodeInteraction.onScreen(): Rect =
        fetchSemanticsNode().let { Rect(it.positionOnScreen, it.size.toSize()) }

    @Test
    fun advancedSettingsAreHiddenUntilExpanded() {
        show(EditorUiState(loading = false, form = EditorForm.new(ConnectionKind.SSH)))
        compose.onNodeWithText("Keep-alive interval").assertDoesNotExistCompat()
        compose.onNodeWithText("Advanced settings").performScrollTo().performClick()
        compose.onNodeWithText("Keep-alive interval").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun plannedDatabaseEnginesAreLabelled() {
        show(EditorUiState(loading = false, form = EditorForm.new(ConnectionKind.DATABASE)))
        compose.onNodeWithText("Engine").performClick()
        compose.onNodeWithText("Oracle Database — planned").assertIsDisplayed()
    }
    @Test
    fun passwordFieldIsShownByDefaultAndAskCheckboxHidesIt() {
        val form = EditorForm.new(ConnectionKind.SSH)
        var latest = form
        show(EditorUiState(loading = false, form = form), onEdit = { latest = it(form) })
        compose.onNodeWithText("Ask for password every time I connect").performScrollTo().performClick()
        assertEquals(CredentialChoice.None, latest.credential)
    }

    @Test
    fun askEveryTimeCheckboxHidesPasswordField() {
        val form = EditorForm.new(ConnectionKind.SSH).copy(credential = CredentialChoice.None)
        show(EditorUiState(loading = false, form = form))
        compose.onNodeWithText("Ask for password every time I connect").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("Password").assertCountEquals(1) // only the auth segment, no field
    }

    @Test
    fun sshAuthTypeIsASegmentedControl() {
        val form = EditorForm.new(ConnectionKind.SSH)
        var latest = form
        show(EditorUiState(loading = false, form = form), onEdit = { latest = it(form) })
        compose.onNodeWithText("Key").performScrollTo().performClick()
        assertEquals(com.nexcontrol.feature.connections.editor.SshAuthType.PUBLIC_KEY, latest.sshAuthType)
    }

    @Test
    fun parsesPastedEndpoints() {
        val p = parseEndpoint("admin@10.0.0.4:2222")!!
        assertEquals("admin", p.username)
        assertEquals("10.0.0.4", p.host)
        assertEquals(2222, p.port)
        assertEquals("example.com", parseEndpoint("root@example.com")!!.host)
        assertEquals(8022, parseEndpoint("example.com:8022")!!.port)
        assertEquals(22, parseEndpoint("[::1]:22")!!.port)
        assertEquals(null, parseEndpoint("example.com"))
        assertEquals(null, parseEndpoint("fe80::1"))
        assertEquals(null, parseEndpoint("host:abc"))
    }

    @Test
    fun hostInputIsNotRewrittenWhileTyping() {
        // Regression (D2): Gboard commits composed chunks ("test@10"); splitting then rewrote the field under the
        // IME and characters were lost ("test@10.0.2.2:2222" became host "1.0.2.2").
        val form = EditorForm.new(ConnectionKind.SSH)
        val typing = form.withHostInput("test@10", split = false).withHostInput("test@10.0.2.2:2222", split = false)
        assertEquals("test@10.0.2.2:2222", (typing.config as SshConfig).host)
        val left = typing.withHostInput(typing.config.host, split = true)
        assertEquals("10.0.2.2", (left.config as SshConfig).host)
        assertEquals("test", (left.config as SshConfig).username)
        assertEquals("2222", left.portText)
        assertEquals("10.0.2.2", left.name)
    }

    @Test
    fun pasteIntoEmptyHostSplitsAtOnce() {
        val form = EditorForm.new(ConnectionKind.SSH)
        var latest = form
        show(EditorUiState(loading = false, form = form), onEdit = { latest = it(form) })
        compose.onNodeWithText("Host or IP address").performTextInput("admin@10.0.0.4:2200")
        assertEquals("10.0.0.4", (latest.config as SshConfig).host)
        assertEquals("admin", (latest.config as SshConfig).username)
        assertEquals("2200", latest.portText)
    }

    @Test
    fun nameFollowsHostUntilEdited() {
        val form = EditorForm.new(ConnectionKind.SSH).let { it.copy(config = (it.config as com.nexcontrol.core.model.SshConfig).copy(host = "box.lan")) }
        assertEquals("box.lan", form.effectiveName)
        assertEquals("Prod", form.copy(name = "Prod").effectiveName)
    }
}

private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertDoesNotExistCompat() = assertDoesNotExist()
