package com.nexcontrol.core.ui.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * The one menu style: rounded and toned like the sheets and dialogs.
 *
 * A menu opens at the edge of its parent layout, not of the button that was tapped. Always put it in a `Box`
 * with just that button; directly in an app bar's actions it opens at the first action instead.
 */
@Composable
fun NexDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        content = content,
    )
}
