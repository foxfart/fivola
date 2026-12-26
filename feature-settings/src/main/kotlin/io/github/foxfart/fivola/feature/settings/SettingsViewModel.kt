// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.foxfart.fivola.heos.HeosClient
import io.github.foxfart.fivola.heos.HeosConnector
import io.github.foxfart.fivola.service.engine.EngineControl
import io.github.foxfart.fivola.service.engine.EngineState
import io.github.foxfart.fivola.service.settings.HintColors
import io.github.foxfart.fivola.service.settings.ManualHost
import io.github.foxfart.fivola.service.settings.SettingsStore
import io.github.foxfart.fivola.service.settings.SpeakerLimit
import io.github.foxfart.fivola.service.settings.ThemeMode
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What the HEOS connection row in the settings shows. */
sealed interface HeosConnectionInfo {
    /** Connected; [deviceName] is the speaker the connection goes to, if known. */
    data class Connected(val host: String, val deviceName: String?, val manual: Boolean, val speakers: Int) :
        HeosConnectionInfo

    data object Searching : HeosConnectionInfo
    data object NothingFound : HeosConnectionInfo

    /** No connection right now, e.g. no Wi-Fi or the connection is being set up. */
    data class NotConnected(val manualHost: String?) : HeosConnectionInfo
}

/** A speaker and its own maximum volume, or null if the common one applies. */
data class SpeakerMaximum(val pid: Int, val name: String, val maxLevel: Int?)

data class SettingsUiState(
    val step: Int,
    val maxLevel: Int,
    /** All speakers HEOS reports, and those that have their own maximum but are not there right now. */
    val speakers: List<SpeakerMaximum>,
    val onScreenHint: Boolean,
    val hintColors: HintColors,
    val vibration: Boolean,
    val screenOffSession: Boolean,
    val themeMode: ThemeMode,
    val repeatDelayMs: Long,
    val repeatIntervalMs: Long,
    val heos: HeosConnectionInfo,
    val manualHost: String?,
    val localNetworkRequired: Boolean,
    val localNetworkGranted: Boolean,
    val notificationAccessGranted: Boolean,
    val keyServiceGranted: Boolean,
    val developerMode: Boolean,
    val versionName: String,
)

class SettingsViewModel(
    private val engine: EngineControl,
    private val settings: SettingsStore,
    private val versionName: String,
) : ViewModel() {

    val uiState: StateFlow<SettingsUiState> = engine.state
        .map { toUiState(it, versionName) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), toUiState(engine.state.value, versionName))

    fun onStepChanged(step: Int) = launch { settings.setStep(step) }

    fun onMaxLevelChanged(level: Int) = launch { settings.setMaxLevel(level) }

    /** Gives [speaker] its own maximum, or the common one again if [level] is null. */
    fun onSpeakerMaximumChanged(speaker: SpeakerMaximum, level: Int?) = launch {
        if (level == null) {
            settings.removeSpeakerLimit(speaker.pid)
        } else {
            settings.setSpeakerLimit(speaker.pid, SpeakerLimit(speaker.name, level))
        }
    }

    fun onOnScreenHintChanged(on: Boolean) = launch { settings.setOnScreenHint(on) }

    fun onHintColorsChanged(colors: HintColors) = launch { settings.setHintColors(colors) }

    fun onVibrationChanged(on: Boolean) = launch { settings.setVibration(on) }

    fun onScreenOffSessionChanged(on: Boolean) = launch { settings.setScreenOffSession(on) }

    fun onThemeModeChanged(mode: ThemeMode) = launch { settings.setThemeMode(mode) }

    fun onRepeatChanged(delayMs: Long, intervalMs: Long) = launch { settings.setRepeat(delayMs, intervalMs) }

    fun isValidHost(text: String): Boolean = ManualHost.isValid(text)

    fun onManualHostEntered(host: String) {
        if (isValidHost(host)) launch { settings.setManualHost(host) }
    }

    fun onUseAutomaticSearch() = launch { settings.setManualHost(null) }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        fun toUiState(state: EngineState, versionName: String): SettingsUiState {
            val s = state.settings
            val p = state.permissions
            return SettingsUiState(
                step = s.volume.step,
                maxLevel = s.volume.maxLevel,
                speakers = speakers(state),
                onScreenHint = s.onScreenHint,
                hintColors = s.hintColors,
                vibration = s.vibration,
                screenOffSession = s.screenOffSession,
                themeMode = s.themeMode,
                repeatDelayMs = s.repeat.initialDelayMs,
                repeatIntervalMs = s.repeat.intervalMs,
                heos = heosInfo(state),
                manualHost = s.manualHost,
                localNetworkRequired = p.localNetworkRequired,
                localNetworkGranted = p.localNetworkOk,
                notificationAccessGranted = p.notificationAccess,
                keyServiceGranted = p.keyServiceEnabled,
                developerMode = s.developerMode,
                versionName = versionName,
            )
        }

        private fun speakers(state: EngineState): List<SpeakerMaximum> {
            val limits = state.settings.speakerLimits
            val present = state.heos.players
                .map { (pid, p) -> SpeakerMaximum(pid, p.player.name.trim(), limits[pid]?.maxLevel) }
            val absent = limits.filterKeys { it !in state.heos.players }
                .map { (pid, limit) -> SpeakerMaximum(pid, limit.name, limit.maxLevel) }
            return (present + absent).sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, SpeakerMaximum::name))
        }

        private fun heosInfo(state: EngineState): HeosConnectionInfo {
            val connection = state.heosConnection
            val device = state.heosDevice
            return when {
                connection is HeosClient.ConnectionState.Connected -> HeosConnectionInfo.Connected(
                    host = connection.host,
                    deviceName = state.heos.players.values.firstOrNull { it.player.ip == connection.host }?.player?.name?.trim(),
                    manual = (device as? HeosConnector.Status.Using)?.manual ?: (state.settings.manualHost != null),
                    speakers = state.heos.players.size,
                )
                device is HeosConnector.Status.Discovering -> HeosConnectionInfo.Searching
                device is HeosConnector.Status.NoDeviceFound -> HeosConnectionInfo.NothingFound
                else -> HeosConnectionInfo.NotConnected(state.settings.manualHost)
            }
        }
    }
}
