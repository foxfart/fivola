// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.feature.onboarding

import io.github.foxfart.fivola.core.Decision
import io.github.foxfart.fivola.core.KeyLogEntry
import io.github.foxfart.fivola.core.SpotifyStatus
import io.github.foxfart.fivola.core.VolumeFeedback
import io.github.foxfart.fivola.core.VolumeTarget
import io.github.foxfart.fivola.heos.HeosClient
import io.github.foxfart.fivola.heos.HeosConnector
import io.github.foxfart.fivola.heos.HeosPlayer
import io.github.foxfart.fivola.heos.HeosPlayerState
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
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
class OnboardingViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private class FakeEngine(permissions: EngineState.Permissions) : EngineControl {
        override val state = MutableStateFlow(
            EngineState(
                decision = Decision.PassThrough(Decision.Reason.SPOTIFY_NOT_REMOTE),
                settings = FivolaSettings(),
                spotify = SpotifyStatus.Inactive,
                heosConnection = HeosClient.ConnectionState.Disconnected,
                heosDevice = HeosConnector.Status.Discovering,
                heos = HeosSystemState(),
                onLocalNetwork = true,
                connectionLost = false,
                speakerUnreachable = false,
                permissions = permissions,
                lastChange = null,
            ),
        )
        override val keyLog: StateFlow<List<KeyLogEntry>> = MutableStateFlow(emptyList())
        var searches = 0
        override fun setVolume(level: Int) = Unit
        override fun searchAgain() {
            searches++
        }

        fun permissions(block: (EngineState.Permissions) -> EngineState.Permissions) =
            state.update { it.copy(permissions = block(it.permissions)) }
    }

    private class FakeSettings : SettingsStore {
        override val settings = MutableStateFlow(FivolaSettings())
        var completed = false
        var writeDelayMs = 0L
        var manualHost: String? = null
        override suspend fun setEnabled(enabled: Boolean) = Unit
        override suspend fun setStep(step: Int) = Unit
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
        override suspend fun setOnboardingCompleted(completed: Boolean) {
            delay(writeDelayMs)
            this.completed = completed
        }

        override suspend fun setDeveloperMode(on: Boolean) = Unit
    }

    private val nothingGranted = EngineState.Permissions(localNetworkRequired = true, localNetworkAccess = false)
    private val settings = FakeSettings()

    @Test
    fun `walks through the pages and leaves granted ones automatically`() = runTest(dispatcher) {
        val engine = FakeEngine(nothingGranted)
        val vm = OnboardingViewModel(engine, settings, sdkInt = 37, SetupMode.FIRST_RUN)
        runCurrent()
        assertEquals(OnboardingStep.WELCOME, vm.uiState.value.step)
        assertEquals(7, vm.uiState.value.total)

        vm.onNext()
        runCurrent()
        assertEquals(OnboardingStep.LOCAL_NETWORK, vm.uiState.value.step)
        assertEquals(2, vm.uiState.value.number)

        engine.permissions { it.copy(localNetworkAccess = true) }
        runCurrent()
        assertEquals(OnboardingStep.NOTIFICATION_ACCESS, vm.uiState.value.step)

        // Key service granted out of order: its page is skipped.
        engine.permissions { it.copy(keyServiceEnabled = true) }
        engine.permissions { it.copy(notificationAccess = true) }
        runCurrent()
        assertEquals(OnboardingStep.FIND_SPEAKERS, vm.uiState.value.step)
    }

    @Test
    fun `back goes to the previous page and returns false on the first`() = runTest(dispatcher) {
        val vm = OnboardingViewModel(FakeEngine(nothingGranted), settings, sdkInt = 37, SetupMode.FIRST_RUN)
        runCurrent()
        assertFalse(vm.onBack())
        vm.onNext()
        assertTrue(vm.onBack())
        runCurrent()
        assertEquals(OnboardingStep.WELCOME, vm.uiState.value.step)
    }

    /** A fresh installation on Android 17 in which the user grants every permission on its page. */
    private fun TestScope.walkTo(step: OnboardingStep, engine: FakeEngine): OnboardingViewModel {
        val vm = OnboardingViewModel(engine, settings, sdkInt = 37, SetupMode.FIRST_RUN)
        runCurrent()
        while (vm.uiState.value.step != step) {
            when (vm.uiState.value.step) {
                OnboardingStep.LOCAL_NETWORK -> engine.permissions { it.copy(localNetworkAccess = true) }
                OnboardingStep.NOTIFICATION_ACCESS -> engine.permissions { it.copy(notificationAccess = true) }
                OnboardingStep.KEY_SERVICE -> engine.permissions { it.copy(keyServiceEnabled = true) }
                else -> vm.onNext()
            }
            runCurrent()
        }
        return vm
    }

    @Test
    fun `back goes to the page right before from every page`() = runTest(dispatcher) {
        for (step in OnboardingStep.entries.drop(1)) {
            val vm = walkTo(step, FakeEngine(nothingGranted))
            val before = OnboardingStep.entries[step.ordinal - 1]

            assertTrue(vm.onBack())
            runCurrent()

            assertEquals("back from $step", before, vm.uiState.value.step)
            assertEquals(step.ordinal, vm.uiState.value.number)
        }
    }

    @Test
    fun `back walks from the last page to the first one page at a time`() = runTest(dispatcher) {
        val vm = walkTo(OnboardingStep.POST_NOTIFICATIONS, FakeEngine(nothingGranted))
        val seen = mutableListOf<OnboardingStep>()
        while (vm.onBack()) {
            runCurrent()
            seen += vm.uiState.value.step
        }
        assertEquals(OnboardingStep.entries.dropLast(1).reversed(), seen)
    }

    @Test
    fun `a granted page stays open after going back and leads on page by page`() = runTest(dispatcher) {
        val engine = FakeEngine(nothingGranted)
        val vm = walkTo(OnboardingStep.FIND_SPEAKERS, engine)
        repeat(3) { vm.onBack() }
        runCurrent()
        assertEquals(OnboardingStep.LOCAL_NETWORK, vm.uiState.value.step)
        assertTrue(vm.uiState.value.alreadyGranted)

        // Permissions are read again whenever the app resumes; that must not move the page.
        engine.permissions { it.copy(keyServiceRunning = true) }
        runCurrent()
        assertEquals(OnboardingStep.LOCAL_NETWORK, vm.uiState.value.step)

        val forward = List(3) {
            vm.onNext()
            runCurrent()
            vm.uiState.value.step
        }
        assertEquals(
            listOf(OnboardingStep.NOTIFICATION_ACCESS, OnboardingStep.KEY_SERVICE, OnboardingStep.FIND_SPEAKERS),
            forward,
        )
        assertFalse(vm.uiState.value.alreadyGranted)
    }

    @Test
    fun `a granted page asks again when its permission is taken away meanwhile`() = runTest(dispatcher) {
        val engine = FakeEngine(nothingGranted)
        val vm = walkTo(OnboardingStep.FIND_SPEAKERS, engine)
        vm.onBack()
        runCurrent()
        assertTrue(vm.uiState.value.alreadyGranted)

        engine.permissions { it.copy(keyServiceEnabled = false) }
        runCurrent()
        assertEquals(OnboardingStep.KEY_SERVICE, vm.uiState.value.step)
        assertFalse(vm.uiState.value.alreadyGranted)
    }

    @Test
    fun `an open page still leaves by itself after going back and forward`() = runTest(dispatcher) {
        val engine = FakeEngine(nothingGranted)
        val vm = walkTo(OnboardingStep.NOTIFICATION_ACCESS, engine)
        vm.onBack()
        vm.onNext()
        runCurrent()
        assertEquals(OnboardingStep.NOTIFICATION_ACCESS, vm.uiState.value.step)
        assertFalse(vm.uiState.value.alreadyGranted)

        engine.permissions { it.copy(notificationAccess = true) }
        runCurrent()
        assertEquals(OnboardingStep.KEY_SERVICE, vm.uiState.value.step)
    }

    @Test
    fun `shows the greyed-out help once after returning without success`() = runTest(dispatcher) {
        val engine = FakeEngine(nothingGranted.copy(localNetworkAccess = true))
        val vm = OnboardingViewModel(engine, settings, sdkInt = 37, SetupMode.FIRST_RUN)
        vm.onNext()
        runCurrent()
        assertEquals(OnboardingStep.NOTIFICATION_ACCESS, vm.uiState.value.step)

        vm.onOpenedSystemSettings()
        vm.onResumed()
        advanceTimeBy(1_000)
        runCurrent()
        assertTrue(vm.uiState.value.showRestrictedHelp)

        vm.onDismissRestrictedHelp()
        vm.onOpenedSystemSettings()
        vm.onResumed()
        advanceTimeBy(1_000)
        runCurrent()
        assertFalse(vm.uiState.value.showRestrictedHelp)
    }

    @Test
    fun `no help when the permission was granted in the system settings`() = runTest(dispatcher) {
        val engine = FakeEngine(nothingGranted.copy(localNetworkAccess = true))
        val vm = OnboardingViewModel(engine, settings, sdkInt = 37, SetupMode.FIRST_RUN)
        vm.onNext()
        runCurrent()
        vm.onOpenedSystemSettings()
        engine.permissions { it.copy(notificationAccess = true) }
        vm.onResumed()
        advanceTimeBy(1_000)
        runCurrent()

        assertEquals(OnboardingStep.KEY_SERVICE, vm.uiState.value.step)
        assertFalse(vm.uiState.value.showRestrictedHelp)
    }

    @Test
    fun `local network refusal offers to ask again`() = runTest(dispatcher) {
        val vm = OnboardingViewModel(FakeEngine(nothingGranted), settings, sdkInt = 37, SetupMode.FIRST_RUN)
        vm.onLocalNetworkResult(granted = false, rationaleBefore = false, rationaleAfter = true)
        runCurrent()
        assertEquals(PermissionAnswer.DENIED, vm.uiState.value.localNetworkAnswer)
    }

    @Test
    fun `a second refusal still counts as refused`() = runTest(dispatcher) {
        val vm = OnboardingViewModel(FakeEngine(nothingGranted), settings, sdkInt = 37, SetupMode.FIRST_RUN)
        vm.onLocalNetworkResult(granted = false, rationaleBefore = true, rationaleAfter = false)
        runCurrent()
        assertEquals(PermissionAnswer.DENIED, vm.uiState.value.localNetworkAnswer)
    }

    @Test
    fun `closing the local network dialog without a choice is no refusal`() = runTest(dispatcher) {
        val vm = OnboardingViewModel(FakeEngine(nothingGranted), settings, sdkInt = 37, SetupMode.FIRST_RUN)
        vm.onLocalNetworkResult(granted = false, rationaleBefore = false, rationaleAfter = false)
        runCurrent()
        assertEquals(PermissionAnswer.DISMISSED, vm.uiState.value.localNetworkAnswer)
    }

    private val players = listOf(1 to "Living room ", 2 to "Kitchen").associate { (pid, name) ->
        pid to HeosPlayerState(HeosPlayer(pid, name, null, null, null))
    }

    private fun FakeEngine.findSpeakers() =
        state.update { it.copy(heos = HeosSystemState(connected = true, synced = true, players = players)) }

    @Test
    fun `speaker search shows what was found`() = runTest(dispatcher) {
        val engine = FakeEngine(nothingGranted)
        val vm = walkTo(OnboardingStep.FIND_SPEAKERS, engine)
        assertEquals(SpeakerSearch.Searching, vm.uiState.value.search)

        engine.findSpeakers()
        runCurrent()
        assertEquals(SpeakerSearch.Found(listOf("Kitchen", "Living room")), vm.uiState.value.search)

        advanceTimeBy(60_000)
        assertEquals(SpeakerSearch.Found(listOf("Kitchen", "Living room")), vm.uiState.value.search)
    }

    @Test
    fun `speaker search visibly ends after ten seconds and stays ended while the engine goes on`() = runTest(dispatcher) {
        val engine = FakeEngine(nothingGranted)
        val vm = walkTo(OnboardingStep.FIND_SPEAKERS, engine)

        // The engine searches in rounds; its short breaks are not the end of the search.
        advanceTimeBy(3_000)
        engine.state.update { it.copy(heosDevice = HeosConnector.Status.NoDeviceFound) }
        runCurrent()
        assertEquals(SpeakerSearch.Searching, vm.uiState.value.search)

        advanceTimeBy(7_001)
        assertEquals(SpeakerSearch.NothingFound, vm.uiState.value.search)
        engine.state.update { it.copy(heosDevice = HeosConnector.Status.Discovering) }
        advanceTimeBy(30_000)
        assertEquals(SpeakerSearch.NothingFound, vm.uiState.value.search)

        engine.findSpeakers()
        runCurrent()
        assertEquals(SpeakerSearch.Found(listOf("Kitchen", "Living room")), vm.uiState.value.search)
    }

    @Test
    fun `searching again and entering an address show a running search again`() = runTest(dispatcher) {
        val engine = FakeEngine(nothingGranted)
        val vm = walkTo(OnboardingStep.FIND_SPEAKERS, engine)
        advanceTimeBy(10_001)
        assertEquals(SpeakerSearch.NothingFound, vm.uiState.value.search)

        vm.onSearchAgain()
        runCurrent()
        assertEquals(1, engine.searches)
        assertEquals(SpeakerSearch.Searching, vm.uiState.value.search)
        advanceTimeBy(10_001)
        assertEquals(SpeakerSearch.NothingFound, vm.uiState.value.search)

        vm.onManualHostEntered("192.168.1.22")
        runCurrent()
        assertEquals("192.168.1.22", settings.manualHost)
        assertEquals(SpeakerSearch.Searching, vm.uiState.value.search)
    }

    @Test
    fun `without Wi-Fi the speaker page says so at once and searches when Wi-Fi comes on`() = runTest(dispatcher) {
        val engine = FakeEngine(nothingGranted)
        engine.state.update { it.copy(onLocalNetwork = false) }
        val vm = walkTo(OnboardingStep.FIND_SPEAKERS, engine)
        assertEquals(SpeakerSearch.NoWifi, vm.uiState.value.search)
        advanceTimeBy(30_000)
        assertEquals(SpeakerSearch.NoWifi, vm.uiState.value.search)

        engine.state.update { it.copy(onLocalNetwork = true) }
        runCurrent()
        assertEquals(SpeakerSearch.Searching, vm.uiState.value.search)
        advanceTimeBy(9_000)
        assertEquals(SpeakerSearch.Searching, vm.uiState.value.search)
        advanceTimeBy(1_001)
        assertEquals(SpeakerSearch.NothingFound, vm.uiState.value.search)
    }

    @Test
    fun `switching Wi-Fi off during the search shows that instead of the last result`() = runTest(dispatcher) {
        val engine = FakeEngine(nothingGranted)
        val vm = walkTo(OnboardingStep.FIND_SPEAKERS, engine)
        engine.findSpeakers()
        engine.state.update { it.copy(onLocalNetwork = false) }
        runCurrent()
        assertEquals(SpeakerSearch.NoWifi, vm.uiState.value.search)
    }

    @Test
    fun `try it waits for a new volume change, then the flow finishes`() = runTest(dispatcher) {
        val granted = EngineState.Permissions(notificationAccess = true, keyServiceEnabled = true, postNotifications = true)
        val engine = FakeEngine(granted)
        val livingRoom = VolumeTarget.Player(1, "Living room")
        engine.state.update { it.copy(lastChange = VolumeFeedback.Changed(livingRoom, 10, false, 9)) }
        val vm = OnboardingViewModel(engine, settings, sdkInt = 37, SetupMode.FIRST_RUN)
        vm.onNext() // welcome
        vm.onNext() // find speakers
        runCurrent()
        assertEquals(OnboardingStep.TRY_IT, vm.uiState.value.step)
        assertNull(vm.uiState.value.tryIt.change)

        engine.state.update {
            it.copy(decision = Decision.Intercept(livingRoom, 10, maxLevel = 100), lastChange = VolumeFeedback.Changed(livingRoom, 11, false, 10))
        }
        runCurrent()
        val tryIt = vm.uiState.value.tryIt
        assertEquals("Living room", tryIt.playingOn)
        assertEquals(11, tryIt.change?.level)

        vm.onNext()
        runCurrent()
        assertTrue(vm.uiState.value.finished)
        assertTrue(settings.completed)
    }

    @Test
    fun `asks for notifications last on Android 13 and newer`() = runTest(dispatcher) {
        val granted = EngineState.Permissions(notificationAccess = true, keyServiceEnabled = true)
        val vm = OnboardingViewModel(FakeEngine(granted), settings, sdkInt = 33, SetupMode.FIRST_RUN)
        repeat(3) { vm.onNext() }
        runCurrent()
        assertEquals(OnboardingStep.POST_NOTIFICATIONS, vm.uiState.value.step)

        vm.onPostNotificationsResult()
        runCurrent()
        assertTrue(vm.uiState.value.finished)
    }

    private val allGranted = EngineState.Permissions(
        localNetworkRequired = true,
        localNetworkAccess = true,
        notificationAccess = true,
        keyServiceEnabled = true,
    )

    @Test
    fun `after a force stop setup opens at the key service and ends once it is switched on`() = runTest(dispatcher) {
        val engine = FakeEngine(allGranted.copy(keyServiceEnabled = false))
        val vm = OnboardingViewModel(engine, settings, sdkInt = 37, SetupMode.FIX)
        runCurrent()
        assertEquals(OnboardingStep.KEY_SERVICE, vm.uiState.value.step)
        assertEquals(1, vm.uiState.value.total)
        assertTrue(vm.uiState.value.fixing)
        assertFalse(vm.onBack())

        engine.permissions { it.copy(keyServiceEnabled = true) }
        runCurrent()
        assertTrue(vm.uiState.value.finished)
    }

    @Test
    fun `fixing setup walks through every missing permission`() = runTest(dispatcher) {
        val engine = FakeEngine(nothingGranted.copy(notificationAccess = true))
        val vm = OnboardingViewModel(engine, settings, sdkInt = 37, SetupMode.FIX)
        runCurrent()
        assertEquals(OnboardingStep.LOCAL_NETWORK, vm.uiState.value.step)
        assertEquals(2, vm.uiState.value.total)

        engine.permissions { it.copy(localNetworkAccess = true) }
        runCurrent()
        assertEquals(OnboardingStep.KEY_SERVICE, vm.uiState.value.step)
        assertFalse(vm.uiState.value.finished)
    }

    @Test
    fun `fixing setup ends at once when nothing is missing`() = runTest(dispatcher) {
        val vm = OnboardingViewModel(FakeEngine(allGranted), settings, sdkInt = 37, SetupMode.FIX)
        runCurrent()
        assertTrue(vm.uiState.value.finished)
    }

    @Test
    fun `the flow closes only after its completion was stored`() = runTest(dispatcher) {
        settings.writeDelayMs = 100
        val engine = FakeEngine(allGranted.copy(postNotifications = true))
        val vm = OnboardingViewModel(engine, settings, sdkInt = 37, SetupMode.AGAIN)
        repeat(2) { vm.onNext() }
        runCurrent()
        assertFalse(vm.uiState.value.finished)

        advanceTimeBy(101)
        assertTrue(settings.completed)
        assertTrue(vm.uiState.value.finished)
    }
}
