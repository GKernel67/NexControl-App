package com.nexcontrol.feature.settings.security

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.nexcontrol.core.ui.theme.Spacing
import com.nexcontrol.feature.settings.R

/** Masked PIN entry with large touch targets. Digits are never displayed or announced. */
@Composable
fun PinPad(length: Int, onDigit: (Int) -> Unit, onDelete: () -> Unit, onSubmit: () -> Unit, enabled: Boolean = true) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        val entered = stringResource(R.string.pin_entered, length)
        Row(
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            modifier = Modifier.clearAndSetSemantics { contentDescription = entered },
        ) {
            repeat(maxOf(length, MIN_DOTS)) { i ->
                Surface(
                    shape = CircleShape,
                    color = if (i < length) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.size(14.dp),
                ) {}
            }
        }
        listOf(listOf(1, 2, 3), listOf(4, 5, 6), listOf(7, 8, 9)).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.lg)) { row.forEach { DigitKey(it, onDigit, enabled) } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.lg), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalIconButton(onClick = onDelete, enabled = enabled && length > 0, modifier = Modifier.size(KEY_SIZE)) {
                Icon(Icons.AutoMirrored.Outlined.Backspace, contentDescription = stringResource(R.string.pin_delete))
            }
            DigitKey(0, onDigit, enabled)
            FilledTonalIconButton(onClick = onSubmit, enabled = enabled && length >= MIN_DOTS, modifier = Modifier.size(KEY_SIZE)) {
                Icon(Icons.Outlined.Check, contentDescription = stringResource(R.string.pin_submit))
            }
        }
    }
}

@Composable
private fun DigitKey(digit: Int, onDigit: (Int) -> Unit, enabled: Boolean) {
    Box(Modifier.size(KEY_SIZE), contentAlignment = Alignment.Center) {
        TextButton(onClick = { onDigit(digit) }, enabled = enabled, modifier = Modifier.size(KEY_SIZE), shape = CircleShape) {
            Text(stringResource(R.string.pin_digit, digit), style = MaterialTheme.typography.headlineSmall)
        }
    }
}

private val KEY_SIZE = 72.dp
private const val MIN_DOTS = 4
