// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.foxfart.fivola.service.settings.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AboutUiState(
    val versionName: String,
    /** Set once when the version was tapped often enough; the screen shows a message, then clears it. */
    val developerModeEnabled: Boolean = false,
)

/** The about screen. Tapping the version [TAPS_FOR_DEVELOPER_MODE] times switches developer mode on. */
class AboutViewModel(
    private val settings: SettingsStore,
    versionName: String,
) : ViewModel() {

    private val _uiState = MutableStateFlow(AboutUiState(versionName))
    val uiState: StateFlow<AboutUiState> = _uiState.asStateFlow()

    private var taps = 0

    fun onVersionTapped() {
        taps++
        if (taps == TAPS_FOR_DEVELOPER_MODE) {
            viewModelScope.launch { settings.setDeveloperMode(true) }
            _uiState.update { it.copy(developerModeEnabled = true) }
        }
    }

    fun onDeveloperModeMessageShown() = _uiState.update { it.copy(developerModeEnabled = false) }

    companion object {
        const val TAPS_FOR_DEVELOPER_MODE = 7
    }
}
