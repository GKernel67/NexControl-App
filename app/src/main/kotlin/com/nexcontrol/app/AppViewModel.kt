package com.nexcontrol.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexcontrol.core.domain.SessionRegistry
import com.nexcontrol.core.domain.isLive
import com.nexcontrol.core.domain.repository.SettingsRepository
import com.nexcontrol.core.model.AppSettings
import com.nexcontrol.core.model.SessionInfo
import com.nexcontrol.core.platform.AppLockManager
import com.nexcontrol.core.platform.LockState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class AppViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    lockManager: AppLockManager,
    sessions: SessionRegistry,
) : ViewModel() {
    val settings: StateFlow<AppSettings?> =
        settingsRepository.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val lockState: StateFlow<LockState> = lockManager.state

    /** Live sessions of any protocol, newest first: drives the "N active sessions" bar. */
    val activeSessions: StateFlow<List<SessionInfo>> = sessions.sessions
        .map { list -> list.filter { it.state.isLive }.sortedByDescending { it.startedAt } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun completeOnboarding() = viewModelScope.launch {
        settingsRepository.update { it.copy(onboardingCompleted = true) }
    }
}
