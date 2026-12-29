package com.nexcontrol.core.ui.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.dp
import com.nexcontrol.core.model.ConnectionKind
import com.nexcontrol.core.model.ThemeMode
import com.nexcontrol.core.model.ThemePalette
import com.nexcontrol.core.ui.components.ActionTile
import com.nexcontrol.core.ui.components.ActiveSessionsBar
import com.nexcontrol.core.ui.components.ChoiceCards
import com.nexcontrol.core.ui.components.ConnectionKindTile
import com.nexcontrol.core.ui.components.EmptyState
import com.nexcontrol.core.ui.components.ExpandableSection
import com.nexcontrol.core.ui.components.ItemRow
import com.nexcontrol.core.ui.components.LatencyChip
import com.nexcontrol.core.ui.components.LoadingState
import com.nexcontrol.core.ui.components.PageIndicator
import com.nexcontrol.core.ui.components.PaletteChoice
import com.nexcontrol.core.ui.components.StatTile
import com.nexcontrol.core.ui.components.ThemeModeSwatch
import com.nexcontrol.core.ui.components.icon
import com.nexcontrol.core.ui.theme.NexControlTheme
import com.nexcontrol.core.ui.theme.NexTheme
import com.nexcontrol.core.ui.theme.Spacing

/** Every design-system preview renders once per theme: light, dark and true black. */
class ThemeModes : PreviewParameterProvider<ThemeMode> {
    override val values = sequenceOf(ThemeMode.LIGHT, ThemeMode.DARK, ThemeMode.AMOLED)
}

@Composable
private fun PreviewSurface(mode: ThemeMode, content: @Composable () -> Unit) {
    NexControlTheme(themeMode = mode) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.md)) { content() }
        }
    }
}

@Preview(name = "Kind tiles and rows", widthDp = 380)
@Composable
private fun KindTilesPreview(@PreviewParameter(ThemeModes::class) mode: ThemeMode) = PreviewSurface(mode) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        ConnectionKind.entries.forEachIndexed { i, kind -> ConnectionKindTile(kind, live = i == 0) }
    }
    ItemRow(
        title = "build-server",
        icon = Icons.Outlined.Terminal,
        subtitle = "deploy@10.0.0.12:22",
        onClick = {},
        leading = { ConnectionKindTile(ConnectionKind.SSH, live = true) },
        trailing = { LatencyChip(42) },
    )
}

@Preview(name = "Tiles and chips", widthDp = 380)
@Composable
private fun TilesPreview(@PreviewParameter(ThemeModes::class) mode: ThemeMode) = PreviewSurface(mode) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        listOf(ConnectionKind.SSH, ConnectionKind.RDP, ConnectionKind.DATABASE).forEach { kind ->
            ActionTile(kind.icon, kind.name, NexTheme.kind.of(kind), onClick = {}, modifier = Modifier.weight(1f))
        }
    }
    StatTile(Icons.Outlined.Terminal, "SSH sessions", "2", emphasis = NexTheme.status.online)
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        LatencyChip(38)
        LatencyChip(180)
        LatencyChip(640)
    }
    ActiveSessionsBar(count = 2, onClick = {})
    PageIndicator(count = 4, current = 1)
}

@Preview(name = "Choices", widthDp = 380)
@Composable
private fun ChoicesPreview(@PreviewParameter(ThemeModes::class) mode: ThemeMode) = PreviewSurface(mode) {
    ChoiceCards("Theme", ThemeMode.entries, mode, { it.name.lowercase() }, {}) { ThemeModeSwatch(it) }
    PaletteChoice("Accent", ThemePalette.entries, ThemePalette.BLUE, { it.name.lowercase() }, {})
    ExpandableSection("Advanced", "Keep-alive 30 s · xterm-256color", expanded = false, onExpandedChange = {}) {}
}

@Preview(name = "Empty and loading", widthDp = 380, heightDp = 640)
@Composable
private fun StatesPreview(@PreviewParameter(ThemeModes::class) mode: ThemeMode) = PreviewSurface(mode) {
    EmptyState(Icons.Outlined.Lan, "No connections yet", "Add a server, desktop, database or hub.", Modifier.height(320.dp), "New connection", {})
    LoadingState(Modifier.height(240.dp).background(MaterialTheme.colorScheme.background), rows = 3)
}
