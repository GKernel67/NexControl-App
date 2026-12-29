package com.nexcontrol.app

import android.content.Intent
import android.graphics.drawable.ColorDrawable
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexcontrol.app.navigation.NexNavigation
import com.nexcontrol.core.platform.LockState
import com.nexcontrol.core.ui.theme.NexControlTheme
import com.nexcontrol.feature.settings.security.BiometricsChangedPrompt
import com.nexcontrol.feature.settings.security.LockScreen
import kotlinx.coroutines.flow.StateFlow

@Composable
fun NexControlApp(
    pendingIntent: StateFlow<Intent?>,
    onIntentConsumed: () -> Unit,
    viewModel: AppViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val activeSessions by viewModel.activeSessions.collectAsStateWithLifecycle()
    val lock by viewModel.lockState.collectAsStateWithLifecycle()
    val s = settings
    NexControlTheme(
        themeMode = s?.themeMode ?: com.nexcontrol.core.model.ThemeMode.SYSTEM,
        themePalette = s?.themePalette ?: com.nexcontrol.core.model.ThemePalette.BLUE,
        dynamicColor = s?.dynamicColor ?: false,
        reducedMotion = s?.reducedMotion ?: false,
    ) {
        // The window behind Compose is the theme background too (the static theme only knows the system's
        // dark mode), so no other colour can show between screens or during a predictive back gesture.
        val background = MaterialTheme.colorScheme.background
        val window = LocalActivity.current?.window
        LaunchedEffect(window, background) { window?.setBackgroundDrawable(ColorDrawable(background.toArgb())) }
        Surface(Modifier.fillMaxSize(), color = background) {
            if (s == null || lock == LockState.LOADING) return@Surface
            val locked = lock == LockState.LOCKED
            Box(Modifier.fillMaxSize()) {
                // Navigation stays composed while locked so the user returns to where they were,
                // but it is removed from the accessibility tree and covered by the opaque lock screen.
                Box(if (locked) Modifier.fillMaxSize().clearAndSetSemantics {} else Modifier.fillMaxSize()) {
                    NexNavigation(
                        settings = s,
                        locked = locked,
                        pendingIntent = pendingIntent,
                        onIntentConsumed = onIntentConsumed,
                        onOnboardingFinished = viewModel::completeOnboarding,
                        activeSessions = activeSessions,
                    )
                }
                if (locked) {
                    LockScreen()
                } else if (s.biometricsChanged && s.appLockEnabled) {
                    BiometricsChangedPrompt()
                }
            }
        }
    }
}
