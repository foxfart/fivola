// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.feature.settings

import io.github.foxfart.fivola.heos.HeosClient
import io.github.foxfart.fivola.heos.HeosConnector
import io.github.foxfart.fivola.heos.HeosPlayer
import io.github.foxfart.fivola.heos.HeosPlayerState
import io.github.foxfart.fivola.heos.HeosSystemState
import io.github.foxfart.fivola.service.settings.HintColors
import io.github.foxfart.fivola.service.settings.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private val engine = FakeEngine()
    private val settings = FakeSettings(engine)

    @Test
    fun `every setting is stored and shown`() = runTest(dispatcher) {
        val vm = SettingsViewModel(engine, settings, "1.2.3")
        backgroundScope.launch { vm.uiState.collect {} }
        vm.onStepChanged(4)
        vm.onMaxLevelChanged(60)
        vm.onOnScreenHintChanged(false)
        vm.onHintColorsChanged(HintColors.LIGHT)
        vm.onVibrationChanged(true)
        vm.onScreenOffSessionChanged(false)
        vm.onThemeModeChanged(ThemeMode.DARK)
        vm.onRepeatChanged(500, 80)
        runCurrent()

        val s = vm.uiState.value
        assertEquals(4, s.step)
        assertEquals(60, s.maxLevel)
        assertFalse(s.onScreenHint)
        assertEquals(HintColors.LIGHT, s.hintColors)
        assertTrue(s.vibration)
        assertFalse(s.screenOffSession)
        assertEquals(ThemeMode.DARK, s.themeMode)
        assertEquals(500L, s.repeatDelayMs)
        assertEquals(80L, s.repeatIntervalMs)
        assertEquals("1.2.3", s.versionName)
    }

    @Test
    fun `a speaker gets its own maximum and the common one again`() = runTest(dispatcher) {
        val players = mapOf(
            1 to HeosPlayerState(HeosPlayer(1, "Living room ", null, null, null)),
            2 to HeosPlayerState(HeosPlayer(2, "Kitchen", null, null, null)),
        )
        engine.state.update { it.copy(heos = HeosSystemState(connected = true, synced = true, players = players)) }
        val vm = SettingsViewModel(engine, settings, "1.0.0")
        backgroundScope.launch { vm.uiState.collect {} }
        runCurrent()
        val kitchen = SpeakerMaximum(2, "Kitchen", null)
        val livingRoom = SpeakerMaximum(1, "Living room", null)
        assertEquals(listOf(kitchen, livingRoom), vm.uiState.value.speakers)

        vm.onSpeakerMaximumChanged(livingRoom, 40)
        runCurrent()
        assertEquals(listOf(kitchen, livingRoom.copy(maxLevel = 40)), vm.uiState.value.speakers)

        // Without a connection, the speaker stays in the list so its maximum can still be changed.
        engine.state.update { it.copy(heos = HeosSystemState()) }
        runCurrent()
        assertEquals(listOf(livingRoom.copy(maxLevel = 40)), vm.uiState.value.speakers)

        vm.onSpeakerMaximumChanged(livingRoom, null)
        runCurrent()
        assertTrue(vm.uiState.value.speakers.isEmpty())
    }

    @Test
    fun `manual address is validated and can be cleared`() = runTest(dispatcher) {
        val vm = SettingsViewModel(engine, settings, "1.0.0")
        vm.onManualHostEntered("not an address")
        runCurrent()
        assertNull(settings.settings.value.manualHost)

        vm.onManualHostEntered("192.168.1.20")
        runCurrent()
        assertEquals("192.168.1.20", settings.settings.value.manualHost)

        vm.onUseAutomaticSearch()
        runCurrent()
        assertNull(settings.settings.value.manualHost)
    }

    @Test
    fun `connection row names the device and counts speakers`() {
        val players = mapOf(
            1 to HeosPlayerState(HeosPlayer(1, "Living room", null, null, "192.168.1.20")),
            2 to HeosPlayerState(HeosPlayer(2, "Kitchen", null, null, "192.168.1.21")),
        )
        engine.state.update {
            it.copy(
                heosConnection = HeosClient.ConnectionState.Connected("192.168.1.20"),
                heosDevice = HeosConnector.Status.Using("192.168.1.20", manual = false),
                heos = HeosSystemState(connected = true, synced = true, players = players),
            )
        }
        assertEquals(
            HeosConnectionInfo.Connected("192.168.1.20", "Living room", manual = false, speakers = 2),
            SettingsViewModel.toUiState(engine.state.value, "1").heos,
        )

        engine.state.update {
            it.copy(heosConnection = HeosClient.ConnectionState.Disconnected, heosDevice = HeosConnector.Status.NoDeviceFound)
        }
        assertEquals(HeosConnectionInfo.NothingFound, SettingsViewModel.toUiState(engine.state.value, "1").heos)

        engine.state.update { it.copy(heosDevice = HeosConnector.Status.Discovering) }
        assertEquals(HeosConnectionInfo.Searching, SettingsViewModel.toUiState(engine.state.value, "1").heos)
    }
}
