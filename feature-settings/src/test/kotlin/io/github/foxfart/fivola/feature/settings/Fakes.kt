// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.feature.settings

import io.github.foxfart.fivola.core.Decision
import io.github.foxfart.fivola.core.KeyLogEntry
import io.github.foxfart.fivola.core.RepeatSettings
import io.github.foxfart.fivola.core.SpotifyStatus
import io.github.foxfart.fivola.heos.HeosClient
import io.github.foxfart.fivola.heos.HeosConnector
import io.github.foxfart.fivola.heos.HeosSystemState
import io.github.foxfart.fivola.service.engine.EngineControl
import io.github.foxfart.fivola.service.engine.EngineState
import io.github.foxfart.fivola.service.settings.FivolaSettings
import io.github.foxfart.fivola.service.settings.HintColors
import io.github.foxfart.fivola.service.settings.SettingsStore
import io.github.foxfart.fivola.service.settings.SpeakerLimit
import io.github.foxfart.fivola.service.settings.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** Settings store that the engine fake mirrors, so screens see their own changes. */
class FakeSettings(private val engine: FakeEngine) : SettingsStore {
    override val settings = MutableStateFlow(FivolaSettings())

    private fun change(block: (FivolaSettings) -> FivolaSettings) {
        settings.update(block)
        engine.state.update { it.copy(settings = settings.value) }
    }

    override suspend fun setEnabled(enabled: Boolean) = change { it.copy(enabled = enabled) }
    override suspend fun setStep(step: Int) = change { it.copy(volume = it.volume.copy(step = step)) }
    override suspend fun setMaxLevel(level: Int) = change { it.copy(volume = it.volume.copy(maxLevel = level)) }
    override suspend fun setSpeakerLimit(pid: Int, limit: SpeakerLimit) =
        change { it.copy(speakerLimits = it.speakerLimits + (pid to limit)) }

    override suspend fun removeSpeakerLimit(pid: Int) = change { it.copy(speakerLimits = it.speakerLimits - pid) }
    override suspend fun setRepeat(initialDelayMs: Long, intervalMs: Long) =
        change { it.copy(repeat = RepeatSettings(initialDelayMs, intervalMs)) }

    override suspend fun setManualHost(host: String?) = change { it.copy(manualHost = host) }
    override suspend fun setOnScreenHint(on: Boolean) = change { it.copy(onScreenHint = on) }
    override suspend fun setHintColors(colors: HintColors) = change { it.copy(hintColors = colors) }
    override suspend fun setVibration(on: Boolean) = change { it.copy(vibration = on) }
    override suspend fun setScreenOffSession(on: Boolean) = change { it.copy(screenOffSession = on) }
    override suspend fun setThemeMode(mode: ThemeMode) = change { it.copy(themeMode = mode) }
    override suspend fun setOnboardingCompleted(completed: Boolean) = change { it.copy(onboardingCompleted = completed) }
    override suspend fun setDeveloperMode(on: Boolean) = change { it.copy(developerMode = on) }
}

class FakeEngine : EngineControl {
    override val state = MutableStateFlow(
        EngineState(
            decision = Decision.PassThrough(Decision.Reason.SPOTIFY_NOT_REMOTE),
            settings = FivolaSettings(),
            spotify = SpotifyStatus.Inactive,
            heosConnection = HeosClient.ConnectionState.Disconnected,
            heosDevice = HeosConnector.Status.Idle,
            heos = HeosSystemState(),
            onLocalNetwork = true,
            connectionLost = false,
            speakerUnreachable = false,
            permissions = EngineState.Permissions(),
            lastChange = null,
        ),
    )
    override val keyLog: StateFlow<List<KeyLogEntry>> = MutableStateFlow(emptyList())
    override fun setVolume(level: Int) = Unit
    override fun searchAgain() = Unit
}
