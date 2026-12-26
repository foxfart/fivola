// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.engine

import io.github.foxfart.fivola.core.Decision
import io.github.foxfart.fivola.core.SpotifyStatus
import io.github.foxfart.fivola.core.TrackMetadata
import io.github.foxfart.fivola.core.VolumeTarget
import io.github.foxfart.fivola.service.settings.FivolaSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ScreenOffSessionCoordinatorTest {

    private class FakeSession : RemoteVolumeSessionControl {
        val calls = mutableListOf<String>()
        override fun activate(level: Int, metadata: TrackMetadata?) {
            calls += "activate $level ${metadata?.title}"
        }

        override fun reassert() {
            calls += "reassert"
        }

        override fun release() {
            calls += "release"
        }
    }

    private val session = FakeSession()
    private val intercept = Decision.Intercept(VolumeTarget.Player(LIVING_ROOM, "Living room"), 20, maxLevel = 100)
    private val pass = Decision.PassThrough(Decision.Reason.SPOTIFY_NOT_REMOTE)
    private val decision = MutableStateFlow<Decision>(pass)
    private val settings = MutableStateFlow(FivolaSettings())
    private val spotify = MutableStateFlow<SpotifyStatus>(spotifyRemote())

    private val working = EngineState.Permissions(
        localNetworkRequired = true,
        localNetworkAccess = true,
        notificationAccess = true,
        keyServiceEnabled = true,
        keyServiceRunning = true,
    )
    private val permissions = MutableStateFlow(working)

    private fun TestScope.launchCoordinator(settings: Flow<FivolaSettings> = this@ScreenOffSessionCoordinatorTest.settings) =
        ScreenOffSessionCoordinator(backgroundScope, decision, settings, spotify, permissions, session).launch()

    @Test
    fun `opens the session while keys are intercepted`() = runTest {
        launchCoordinator()
        runCurrent()
        assertEquals(emptyList<String>(), session.calls)

        decision.value = intercept
        runCurrent()

        assertEquals(listOf("activate 20 ${song.title}"), session.calls)
    }

    @Test
    fun `keeps the level in step with the speaker`() = runTest {
        launchCoordinator()
        decision.value = intercept
        runCurrent()
        decision.value = intercept.copy(currentVolume = 25)
        runCurrent()

        assertEquals(listOf("activate 20 ${song.title}", "activate 25 ${song.title}"), session.calls)
    }

    @Test
    fun `does not open the session when the setting is off`() = runTest {
        settings.value = FivolaSettings(screenOffSession = false)
        launchCoordinator()
        decision.value = intercept
        runCurrent()

        assertEquals(emptyList<String>(), session.calls)
    }

    @Test
    fun `releases the session when keys pass through again`() = runTest {
        launchCoordinator()
        decision.value = intercept
        runCurrent()
        decision.value = pass
        runCurrent()

        assertEquals(listOf("activate 20 ${song.title}", "release"), session.calls)
    }

    @Test
    fun `releases the session when the setting is switched off`() = runTest {
        launchCoordinator()
        decision.value = intercept
        runCurrent()
        settings.value = FivolaSettings(screenOffSession = false)
        runCurrent()

        assertEquals(listOf("activate 20 ${song.title}", "release"), session.calls)
    }

    @Test
    fun `moves the session back to the top after Spotify changed its state`() = runTest {
        launchCoordinator()
        decision.value = intercept
        runCurrent()

        val next = TrackMetadata("Next song", "Artist", null)
        spotify.value = spotifyRemote(next)
        runCurrent()
        assertEquals(listOf("activate 20 ${song.title}", "activate 20 Next song"), session.calls)

        advanceTimeBy(ScreenOffSessionCoordinator.DEFAULT_REASSERT_DELAY_MS + 1)
        assertEquals("reassert", session.calls.last())
    }

    @Test
    fun `does not reassert when only the level changed`() = runTest {
        launchCoordinator()
        decision.value = intercept
        runCurrent()
        decision.value = intercept.copy(currentVolume = 21)
        advanceTimeBy(ScreenOffSessionCoordinator.DEFAULT_REASSERT_DELAY_MS + 1)

        assertEquals(listOf("activate 20 ${song.title}", "activate 21 ${song.title}"), session.calls)
    }

    @Test
    fun `does not open the session after a force stop switched the key service off`() = runTest {
        permissions.value = working.copy(keyServiceEnabled = false, keyServiceRunning = false)
        launchCoordinator()
        decision.value = intercept
        runCurrent()
        assertEquals(emptyList<String>(), session.calls)

        permissions.value = working
        runCurrent()
        assertEquals(listOf("activate 20 ${song.title}"), session.calls)
    }

    @Test
    fun `does not open the session while a permission is missing`() = runTest {
        launchCoordinator()
        decision.value = intercept
        permissions.value = working.copy(localNetworkAccess = false)
        runCurrent()
        permissions.value = working.copy(notificationAccess = false)
        runCurrent()

        assertEquals(emptyList<String>(), session.calls)
    }

    @Test
    fun `releases the session at once when the key service stops or a permission is taken away`() = runTest {
        launchCoordinator()
        decision.value = intercept
        runCurrent()
        permissions.value = working.copy(keyServiceRunning = false)
        runCurrent()
        assertEquals(listOf("activate 20 ${song.title}", "release"), session.calls)

        session.calls.clear()
        permissions.value = working
        runCurrent()
        permissions.value = working.copy(localNetworkAccess = false)
        runCurrent()
        assertEquals(listOf("activate 20 ${song.title}", "release"), session.calls)
    }

    @Test
    fun `releases the session when the main switch is turned off or the speaker is unreachable`() = runTest {
        launchCoordinator()
        for (reason in listOf(Decision.Reason.DISABLED, Decision.Reason.TARGET_UNREACHABLE)) {
            session.calls.clear()
            decision.value = intercept
            runCurrent()
            decision.value = Decision.PassThrough(reason)
            runCurrent()
            assertEquals(listOf("activate 20 ${song.title}", "release"), session.calls)
        }
    }

    @Test
    fun `waits for the stored settings before opening the session`() = runTest {
        val stored = MutableSharedFlow<FivolaSettings>(replay = 1)
        launchCoordinator(stored)
        decision.value = intercept
        runCurrent()
        assertEquals(emptyList<String>(), session.calls)

        stored.emit(FivolaSettings(screenOffSession = false))
        runCurrent()
        assertEquals(emptyList<String>(), session.calls)
    }
}
