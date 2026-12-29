package com.nexcontrol.feature.ssh.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.nexcontrol.core.ui.theme.MonoFontFamily
import com.nexcontrol.feature.ssh.R
import com.nexcontrol.protocol.terminal.suggest.Suggestion
import com.nexcontrol.protocol.terminal.suggest.SuggestionKind

/** Horizontal strip of completions shown above the keys while typing. */
@Composable
fun SuggestionBar(suggestions: List<Suggestion>, onAccept: (Suggestion) -> Unit, onDismiss: () -> Unit) {
    if (suggestions.isEmpty()) return
    val label = stringResource(R.string.suggestions_label)
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.fillMaxWidth().semantics { contentDescription = label }, verticalAlignment = Alignment.CenterVertically) {
            LazyRow(
                Modifier.weight(1f),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(suggestions, key = { "${it.kind}:${it.display}" }) { s ->
                    SuggestionChip(
                        onClick = { onAccept(s) },
                        icon = if (s.kind == SuggestionKind.HISTORY) {
                            { Icon(Icons.Outlined.History, contentDescription = null) }
                        } else {
                            null
                        },
                        label = {
                            Text(
                                s.display,
                                fontFamily = MonoFontFamily,
                                maxLines = 1,
                                modifier = Modifier.semantics { contentDescription = "${s.display}, ${s.description}" },
                            )
                        },
                    )
                }
            }
            IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, stringResource(R.string.suggestions_dismiss)) }
        }
    }
}

