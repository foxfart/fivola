// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.feature.status

import io.github.foxfart.fivola.core.Decision
import io.github.foxfart.fivola.core.KeyLogEntry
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StatusViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private class FakeEngine : EngineControl {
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
        val volumes = mutableListOf<Int>()
        var searches = 0
        override fun setVolume(level: Int) {
            volumes += level
        }

        override fun searchAgain() {
            searches++
        }
    }

    private class FakeSettings : SettingsStore {
        override val settings = MutableStateFlow(FivolaSettings())
        var manualHost: String? = null
        override suspend fun setEnabled(enabled: Boolean) {
            settings.value = settings.value.copy(enabled = enabled)
        }

        override suspend fun setStep(step: Int) {
            settings.value = settings.value.copy(volume = settings.value.volume.copy(step = step))
        }

        override suspend fun setMaxLevel(level: Int) = Unit
        override suspend fun setSpeakerLimit(pid: Int, limit: SpeakerLimit) = Unit
        override suspend fun removeSpeakerLimit(pid: Int) = Unit
        override suspend fun setRepeat(initialDelayMs: Long, intervalMs: Long) = Unit
        override suspend fun setManualHost(host: String?) {
            manualHost = host
        }

        override suspend fun setOnScreenHint(on: Boolean) = Unit
        override suspend fun setHintColors(colors: HintColors) = Unit
        override suspend fun setVibration(on: Boolean) = Unit
        override suspend fun setScreenOffSession(on: Boolean) = Unit
        override suspend fun setThemeMode(mode: ThemeMode) = Unit
        override suspend fun setOnboardingCompleted(completed: Boolean) = Unit
        override suspend fun setDeveloperMode(on: Boolean) = Unit
    }

    private val engine = FakeEngine()
    private val settings = FakeSettings()

    @Test
    fun `actions reach settings and engine`() = runTest(dispatcher) {
        val vm = StatusViewModel(engine, settings)
        vm.onEnabledChanged(false)
        vm.onStepChanged(3)
        vm.onVolumeChanged(42)
        vm.onSearchAgain()
        runCurrent()

        assertEquals(false, settings.settings.value.enabled)
        assertEquals(3, settings.settings.value.volume.step)
        assertEquals(listOf(42), engine.volumes)
        assertEquals(1, engine.searches)
    }

    @Test
    fun `stores only valid manual addresses`() = runTest(dispatcher) {
        val vm = StatusViewModel(engine, settings)
        vm.onManualHostEntered("300.1.1.1")
        runCurrent()
        assertNull(settings.manualHost)

        vm.onManualHostEntered("192.168.1.20")
        runCurrent()
        assertEquals("192.168.1.20", settings.manualHost)
    }

    @Test
    fun `ui state follows the engine`() = runTest(dispatcher) {
        val vm = StatusViewModel(engine, settings)
        assertEquals(
            StatusCard.Problem(ProblemKind.SETUP_INCOMPLETE, MissingPermission.NOTIFICATION_ACCESS),
            vm.uiState.value.card,
        )
    }
}
