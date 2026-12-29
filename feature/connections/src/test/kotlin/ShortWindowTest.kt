import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nexcontrol.core.ui.components.EmptyState
import com.nexcontrol.core.ui.components.NexExtendedFab
import com.nexcontrol.core.ui.theme.NexControlTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import kotlin.test.assertTrue

/** A phone in landscape leaves little height; buttons keep their size and stay reachable. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
class ShortWindowTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun emptyStateKeepsItsButtonWhole() {
        compose.setContent {
            NexControlTheme {
                Box(Modifier.size(420.dp, 160.dp)) {
                    EmptyState(Icons.Outlined.Hub, "Pick a connection", "Choose one on the left.", actionLabel = "New connection", onAction = {})
                }
            }
        }
        compose.onNode(hasText("New connection") and hasClickAction()).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(40.dp)
    }

    @Test
    fun floatingButtonIsOnlyItsIcon() {
        compose.setContent { NexControlTheme { NexExtendedFab("New connection", Icons.Filled.Add, onClick = {}) } }
        val fab = compose.onNodeWithContentDescription("New connection").assertIsDisplayed().assertWidthIsAtLeast(48.dp)
        assertTrue(fab.getUnclippedBoundsInRoot().width <= 64.dp)
    }
}
