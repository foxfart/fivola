// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.feature.status

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.foxfart.fivola.service.engine.EngineControl
import io.github.foxfart.fivola.service.settings.ManualHost
import io.github.foxfart.fivola.service.settings.SettingsStore
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class StatusViewModel(
    private val engine: EngineControl,
    private val settings: SettingsStore,
) : ViewModel() {

    val uiState: StateFlow<StatusUiState> = engine.state
        .map(StatusMapper::map)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), StatusMapper.map(engine.state.value))

    fun onEnabledChanged(enabled: Boolean) {
        viewModelScope.launch { settings.setEnabled(enabled) }
    }

    fun onStepChanged(step: Int) {
        viewModelScope.launch { settings.setStep(step) }
    }

    fun onVolumeChanged(level: Int) = engine.setVolume(level)

    fun onSearchAgain() = engine.searchAgain()

    fun isValidHost(text: String): Boolean = ManualHost.isValid(text)

    fun onManualHostEntered(host: String) {
        if (!isValidHost(host)) return
        viewModelScope.launch { settings.setManualHost(host) }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
