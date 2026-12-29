package com.nexcontrol.feature.ssh.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.nexcontrol.core.model.Snippet
import com.nexcontrol.core.ui.theme.CodeTextStyle
import com.nexcontrol.core.ui.theme.Spacing
import com.nexcontrol.feature.ssh.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SnippetsSheet(
    snippets: List<Snippet>,
    onDismiss: () -> Unit,
    onInsert: (Snippet) -> Unit,
    onRun: (Snippet) -> Unit,
    onSave: (String, String) -> Unit,
    onDelete: (Snippet) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var command by rememberSaveable { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Text(stringResource(R.string.snippets_title), style = MaterialTheme.typography.titleMedium)
            if (snippets.isEmpty()) Text(stringResource(R.string.snippets_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyColumn {
            items(snippets, key = { it.id.value }) { snippet ->
                ListItem(
                    headlineContent = { Text(snippet.name) },
                    supportingContent = { Text(snippet.command, style = CodeTextStyle, maxLines = 2) },
                    trailingContent = {
                        Row {
                            TextButton(onClick = { onInsert(snippet) }) { Text(stringResource(R.string.snippets_insert)) }
                            IconButton(onClick = { onRun(snippet) }) { Icon(Icons.Outlined.PlayArrow, stringResource(R.string.snippets_run)) }
                            IconButton(onClick = { onDelete(snippet) }) { Icon(Icons.Outlined.Delete, stringResource(R.string.snippets_delete)) }
                        }
                    },
                )
            }
        }
        Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Text(stringResource(R.string.snippets_add), style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.snippets_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(command, { command = it }, label = { Text(stringResource(R.string.snippets_command)) }, textStyle = CodeTextStyle, modifier = Modifier.fillMaxWidth())
            Button(
                onClick = {
                    onSave(name, command)
                    name = ""
                    command = ""
                },
                enabled = name.isNotBlank() && command.isNotBlank(),
            ) { Text(stringResource(com.nexcontrol.core.ui.R.string.ui_save)) }
        }
    }
}
