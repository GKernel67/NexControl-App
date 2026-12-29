package com.nexcontrol.feature.settings.onboarding

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nexcontrol.core.model.ConnectionKind
import com.nexcontrol.core.ui.components.ConnectionKindTile
import com.nexcontrol.core.ui.components.HAIRLINE_ALPHA
import com.nexcontrol.core.ui.components.PageIndicator
import com.nexcontrol.core.ui.components.PressableSurface
import com.nexcontrol.core.ui.components.label
import com.nexcontrol.core.ui.theme.LocalReducedMotion
import com.nexcontrol.core.ui.theme.NexTheme
import com.nexcontrol.core.ui.theme.Spacing
import com.nexcontrol.feature.settings.R
import kotlinx.coroutines.launch

/**
 * First run: welcome → security → first connection → optional IoT, as swipeable pages with stepper dots.
 * "Skip" is always there and finishes onboarding; nothing is required to start using the app.
 */
@Composable
fun OnboardingScreen(
    onSetupPin: () -> Unit,
    onAddConnection: (ConnectionKind) -> Unit,
    onFinish: () -> Unit,
) {
    val pager = rememberPagerState(pageCount = { PAGES })
    val scope = rememberCoroutineScope()
    val reduced = LocalReducedMotion.current
    fun goTo(page: Int) = scope.launch { if (reduced) pager.scrollToPage(page) else pager.animateScrollToPage(page) }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = Spacing.touchTarget).padding(horizontal = Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PageIndicator(count = PAGES, current = pager.currentPage, modifier = Modifier.padding(start = Spacing.md).weight(1f))
                if (pager.currentPage < PAGES - 1) {
                    TextButton(onClick = onFinish) { Text(stringResource(R.string.onboarding_skip_all)) }
                }
            }
            HorizontalPager(state = pager, modifier = Modifier.weight(1f).fillMaxWidth()) { page ->
                Page {
                    when (page) {
                        0 -> {
                            StepHeader(Icons.Outlined.Hub, R.string.onboarding_welcome, R.string.onboarding_one_place)
                            Text(stringResource(R.string.onboarding_tagline), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                            Button(onClick = { goTo(1) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.onboarding_get_started)) }
                        }
                        1 -> {
                            StepHeader(Icons.Outlined.Shield, R.string.onboarding_security_title, R.string.onboarding_security_message)
                            Button(onClick = { goTo(2); onSetupPin() }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.onboarding_set_pin)) }
                            TextButton(onClick = { goTo(2) }) { Text(stringResource(R.string.onboarding_skip)) }
                        }
                        2 -> {
                            StepHeader(Icons.Outlined.Hub, R.string.onboarding_first_title, R.string.onboarding_first_message)
                            KIND_CARDS.forEach { (kind, description) ->
                                KindCard(kind, stringResource(description)) {
                                    goTo(3)
                                    onAddConnection(kind)
                                }
                            }
                            TextButton(onClick = { goTo(3) }) { Text(stringResource(R.string.onboarding_skip)) }
                        }
                        else -> {
                            StepHeader(Icons.Outlined.Devices, R.string.onboarding_iot_title, R.string.onboarding_iot_message)
                            Button(onClick = onFinish, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.onboarding_finish)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Page(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.xl, vertical = Spacing.lg), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 480.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.lg),
        ) { content() }
    }
}

/** The signature gradient behind the step's icon: the illustration for each page. */
@Composable
private fun StepHeader(icon: ImageVector, title: Int, message: Int) {
    Box(contentAlignment = Alignment.Center) {
        Box(Modifier.size(ILLUSTRATION).background(NexTheme.gradients.subtle, CircleShape))
        Box(
            Modifier.size(ILLUSTRATION * BADGE_RATIO).background(NexTheme.gradients.accent, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(48.dp), tint = NexTheme.gradients.onAccent)
        }
    }
    Spacer(Modifier.height(Spacing.sm))
    Text(stringResource(title), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
    Text(stringResource(message), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A large card per connection kind: its tile, name and what it is for. */
@Composable
private fun KindCard(kind: ConnectionKind, description: String, onClick: () -> Unit) {
    PressableSurface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = HAIRLINE_ALPHA)),
    ) {
        Row(Modifier.padding(Spacing.lg), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            ConnectionKindTile(kind, size = 48.dp)
            Column(Modifier.weight(1f)) {
                Text(kind.label(), style = MaterialTheme.typography.titleMedium)
                Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private val KIND_CARDS = listOf(
    ConnectionKind.SSH to R.string.onboarding_kind_ssh,
    ConnectionKind.RDP to R.string.onboarding_kind_rdp,
    ConnectionKind.DATABASE to R.string.onboarding_kind_db,
)
private const val PAGES = 4
private val ILLUSTRATION = 148.dp
private const val BADGE_RATIO = 0.62f
