package com.nexcontrol.core.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.SoftwareKeyboardControllerCompat

/**
 * Closes the on-screen keyboard when the caller leaves the composition. Compose does that for its own text
 * fields, but not for an embedded Android view (terminal, remote desktop, web page): the keyboard stayed open
 * on the next screen and covered its navigation bar.
 */
@Composable
fun HideKeyboardOnLeave() {
    val view = LocalView.current
    DisposableEffect(view) {
        onDispose { SoftwareKeyboardControllerCompat(view).hide() }
    }
}
