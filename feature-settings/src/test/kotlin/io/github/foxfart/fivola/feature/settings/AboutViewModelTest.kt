// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.feature.settings

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AboutViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private val engine = FakeEngine()
    private val settings = FakeSettings(engine)

    @Test
    fun `seven taps on the version switch developer mode on`() = runTest(dispatcher) {
        val vm = AboutViewModel(settings, "1.0.0")
        repeat(AboutViewModel.TAPS_FOR_DEVELOPER_MODE - 1) { vm.onVersionTapped() }
        runCurrent()
        assertFalse(settings.settings.value.developerMode)
        assertFalse(vm.uiState.value.developerModeEnabled)

        vm.onVersionTapped()
        runCurrent()
        assertTrue(settings.settings.value.developerMode)
        assertTrue(vm.uiState.value.developerModeEnabled)

        vm.onDeveloperModeMessageShown()
        vm.onVersionTapped()
        runCurrent()
        assertFalse(vm.uiState.value.developerModeEnabled)
    }

    @Test
    fun `developer screen can switch developer mode off`() = runTest(dispatcher) {
        settings.setDeveloperMode(true)
        val vm = DeveloperViewModel(engine, settings, "1.0.0")
        vm.onDeveloperModeOff()
        runCurrent()
        assertFalse(settings.settings.value.developerMode)
        assertTrue(vm.diagnostics().startsWith("FIVOLA 1.0.0"))
    }
}
