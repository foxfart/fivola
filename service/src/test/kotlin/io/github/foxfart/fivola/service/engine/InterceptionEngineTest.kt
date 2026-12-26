// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.engine

import io.github.foxfart.fivola.core.Decision
import io.github.foxfart.fivola.core.MaxLevelResolver
import io.github.foxfart.fivola.core.SpotifyStatus
import io.github.foxfart.fivola.core.TargetResolver
import io.github.foxfart.fivola.core.TrackMetadata
import io.github.foxfart.fivola.core.VolumeDirection
import io.github.foxfart.fivola.core.VolumeSettings
import io.github.foxfart.fivola.core.VolumeTarget
import io.github.foxfart.fivola.heos.HeosGroup
import io.github.foxfart.fivola.heos.HeosGroupMember
import io.github.foxfart.fivola.heos.HeosGroupRole
import io.github.foxfart.fivola.heos.HeosSystemState
import io.github.foxfart.fivola.service.settings.FivolaSettings
import io.github.foxfart.fivola.service.settings.SpeakerLimit
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class InterceptionEngineTest {

    private val heos = FakeHeosLink()
    private val settings = MutableStateFlow(FivolaSettings())
    private val spotify = MutableStateFlow<SpotifyStatus>(SpotifyStatus.Inactive)
    private val notificationAccess = MutableStateFlow(true)
    private val localNetwork = MutableStateFlow<String?>("wifi-1")

    private fun permissions(localNetworkAccess: Boolean = true, keyServiceEnabled: Boolean = true) = SystemPermissions(
        localNetworkRequired = true,
        localNetworkAccess = localNetworkAccess,
        keyServiceEnabled = keyServiceEnabled,
        postNotifications = false,
    )

    private fun TestScope.engine(localNetworkAccess: Boolean = true) = InterceptionEngine(
        scope = backgroundScope,
        heos = heos,
        settings = settings,
        manualHost = flowOf(null),
        spotify = spotify,
        notificationAccess = notificationAccess,
        localNetwork = localNetwork,
        initialPermissions = permissions(localNetworkAccess),
        clock = { testScheduler.currentTime },
    )

    private val livingRoom = VolumeTarget.Player(LIVING_ROOM, "Living room")

    @Test
    fun `passes key through when Spotify plays locally`() = runTest {
        val engine = engine()
        spotify.value = spotifyLocal
        heos.connected(heosSystem(LIVING_ROOM))

        assertFalse(engine.onVolumeKeyDown(VolumeDirection.UP, 0))
        assertFalse(engine.onVolumeKeyUp(VolumeDirection.UP))
        runCurrent()
        assertTrue(heos.volumeCommands.isEmpty())
        assertEquals(Decision.PassThrough(Decision.Reason.SPOTIFY_NOT_REMOTE), engine.currentDecision())
    }

    @Test
    fun `consumes key and sets the speaker volume when Spotify Connect plays on HEOS`() = runTest {
        val engine = engine()
        spotify.value = spotifyRemote()
        heos.connected(heosSystem(LIVING_ROOM, volume = 20))

        assertTrue(engine.onVolumeKeyDown(VolumeDirection.UP, 0))
        assertTrue(engine.onVolumeKeyUp(VolumeDirection.UP))
        runCurrent()

        assertEquals(listOf(livingRoom to 21), heos.volumeCommands)
    }

    @Test
    fun `uses the configured step size`() = runTest {
        val engine = engine()
        settings.value = FivolaSettings(volume = VolumeSettings(step = 3))
        spotify.value = spotifyRemote()
        heos.connected(heosSystem(LIVING_ROOM, volume = 20))

        engine.onVolumeKeyDown(VolumeDirection.DOWN, 0)
        engine.onVolumeKeyUp(VolumeDirection.DOWN)
        runCurrent()

        assertEquals(listOf(livingRoom to 17), heos.volumeCommands)
    }

    @Test
    fun `a held key stops when the screen turns off and single steps still work`() = runTest {
        val engine = engine()
        spotify.value = spotifyRemote()
        heos.connected(heosSystem(LIVING_ROOM, volume = 20))

        engine.onVolumeKeyDown(VolumeDirection.UP, 0)
        runCurrent()
        engine.onScreenOff() // the key-up never arrives
        advanceTimeBy(60_000)
        assertEquals(listOf(livingRoom to 21), heos.volumeCommands)

        heos.connected(heosSystem(LIVING_ROOM, volume = 21))
        engine.onRemoteAdjust(VolumeDirection.UP)
        runCurrent()
        assertEquals(listOf(livingRoom to 21, livingRoom to 22), heos.volumeCommands)
    }

    @Test
    fun `passes key through when the target speaker is ambiguous`() = runTest {
        val engine = engine()
        spotify.value = spotifyRemote()
        heos.connected(heosSystem(LIVING_ROOM, KITCHEN))

        assertFalse(engine.onVolumeKeyDown(VolumeDirection.UP, 0))
        assertEquals(Decision.PassThrough(Decision.Reason.AMBIGUOUS_TARGET), engine.currentDecision())
    }

    @Test
    fun `passes key through when HEOS is not connected`() = runTest {
        val engine = engine()
        spotify.value = spotifyRemote()
        heos.system.value = heosSystem(LIVING_ROOM)

        assertFalse(engine.onVolumeKeyDown(VolumeDirection.UP, 0))
        assertEquals(Decision.PassThrough(Decision.Reason.HEOS_NOT_CONNECTED), engine.currentDecision())
    }

    @Test
    fun `passes key through when the main switch is off`() = runTest {
        val engine = engine()
        settings.value = FivolaSettings(enabled = false)
        spotify.value = spotifyRemote()
        heos.connected(heosSystem(LIVING_ROOM))

        assertFalse(engine.onVolumeKeyDown(VolumeDirection.UP, 0))
        assertEquals(Decision.PassThrough(Decision.Reason.DISABLED), engine.currentDecision())
    }

    @Test
    fun `decision and state follow changes`() = runTest {
        val engine = engine()
        runCurrent()
        assertEquals(Decision.PassThrough(Decision.Reason.SPOTIFY_NOT_REMOTE), engine.decision.value)

        spotify.value = spotifyRemote()
        heos.connected(heosSystem(LIVING_ROOM, volume = 33))
        runCurrent()

        assertEquals(Decision.Intercept(livingRoom, 33, maxLevel = 100), engine.decision.value)
        val state = engine.state.value
        assertEquals(Decision.Intercept(livingRoom, 33, maxLevel = 100), state.decision)
        assertTrue(state.heosSynced)
        assertEquals(2, state.heosPlayerCount)
        assertTrue(state.permissions.complete)
        assertFalse(state.permissions.keyServiceRunning)

        engine.onKeyServiceRunning(true)
        runCurrent()
        assertTrue(engine.state.value.permissions.keyServiceRunning)

        engine.onPermissionsChanged(permissions(keyServiceEnabled = false))
        runCurrent()
        assertFalse(engine.state.value.permissions.complete)
    }

    @Test
    fun `remote volume steps change the speaker volume`() = runTest {
        val engine = engine()
        spotify.value = spotifyRemote()
        heos.connected(heosSystem(LIVING_ROOM, volume = 20))

        engine.onRemoteAdjust(VolumeDirection.DOWN)
        runCurrent()

        assertEquals(listOf(livingRoom to 19), heos.volumeCommands)
    }

    @Test
    fun `remote absolute level never goes above the maximum volume`() = runTest {
        val engine = engine()
        settings.value = FivolaSettings(volume = VolumeSettings(maxLevel = 30))
        spotify.value = spotifyRemote()
        heos.connected(heosSystem(LIVING_ROOM, volume = 20))

        engine.onRemoteSetLevel(80)
        runCurrent()

        assertEquals(listOf(livingRoom to 30), heos.volumeCommands)
    }

    @Test
    fun `remote requests are ignored while keys pass through`() = runTest {
        val engine = engine()
        spotify.value = spotifyLocal
        heos.connected(heosSystem(LIVING_ROOM))

        engine.onRemoteAdjust(VolumeDirection.UP)
        engine.onRemoteSetLevel(50)
        runCurrent()

        assertTrue(heos.volumeCommands.isEmpty())
    }

    @Test
    fun `connects while Spotify Connect plays on a local network and lets go after the linger time`() = runTest {
        val engine = engine()
        engine.start()
        runCurrent()
        assertEquals(1, heos.stateSyncStarts)
        assertEquals(0, heos.connects)

        spotify.value = spotifyRemote()
        runCurrent()
        assertEquals(1, heos.connects)

        spotify.value = spotifyLocal
        advanceTimeBy(InterceptionEngine.DEFAULT_CONNECTION_LINGER_MS - 1)
        runCurrent()
        assertEquals(0, heos.disconnects)
        advanceTimeBy(2)
        runCurrent()
        assertEquals(1, heos.disconnects)
    }

    @Test
    fun `connects while the app is visible`() = runTest {
        val engine = engine()
        engine.start()
        engine.onUiStarted()
        runCurrent()

        assertEquals(1, heos.connects)
    }

    @Test
    fun `does not connect without a local network or without local network access`() = runTest {
        localNetwork.value = null
        val engine = engine(localNetworkAccess = false)
        engine.start()
        spotify.value = spotifyRemote()
        runCurrent()
        assertEquals(0, heos.connects)

        localNetwork.value = "wifi-1"
        runCurrent()
        assertEquals(0, heos.connects)

        engine.onPermissionsChanged(permissions(localNetworkAccess = true))
        runCurrent()
        assertEquals(1, heos.connects)
    }

    @Test
    fun `connects again at once when Wi-Fi is back`() = runTest {
        val engine = engine()
        engine.start()
        spotify.value = spotifyRemote()
        runCurrent()
        assertEquals(1, heos.connects)

        localNetwork.value = null // Wi-Fi off
        runCurrent()
        assertEquals(1, heos.disconnects)

        localNetwork.value = "wifi-2" // Wi-Fi back: Android gives the network a new id
        runCurrent()
        assertEquals(2, heos.connects)
    }
    @Test
    fun `skips the reconnect wait when Spotify starts playing via Connect`() = runTest {
        val engine = engine()
        engine.start()
        runCurrent()
        val before = heos.reconnectRequests

        spotify.value = spotifyRemote()
        runCurrent()

        assertEquals(before + 1, heos.reconnectRequests)
    }

    @Test
    fun `start is idempotent`() = runTest {
        val engine = engine()
        engine.start()
        engine.start()
        engine.onKeyServiceRunning(true)
        runCurrent()

        assertEquals(1, heos.stateSyncStarts)
    }

    @Test
    fun `volume slider sets the level and never goes above the maximum`() = runTest {
        val engine = engine()
        settings.value = FivolaSettings(volume = VolumeSettings(maxLevel = 40))
        spotify.value = spotifyRemote()
        heos.connected(heosSystem(LIVING_ROOM, volume = 20))

        engine.setVolume(35)
        runCurrent()
        engine.setVolume(90)
        runCurrent()

        assertEquals(listOf(livingRoom to 35, livingRoom to 40), heos.volumeCommands)
    }

    @Test
    fun `a speaker with its own maximum uses it for keys, slider and remote volume`() = runTest {
        val engine = engine()
        settings.value = FivolaSettings(
            volume = VolumeSettings(maxLevel = 25),
            speakerLimits = mapOf(LIVING_ROOM to SpeakerLimit("Living room", 40)),
        )
        spotify.value = spotifyRemote()
        heos.connected(heosSystem(LIVING_ROOM, volume = 39))

        engine.onVolumeKeyDown(VolumeDirection.UP, 0)
        engine.onVolumeKeyUp(VolumeDirection.UP)
        engine.onRemoteAdjust(VolumeDirection.UP)
        runCurrent()
        engine.setVolume(90)
        runCurrent()
        engine.onRemoteSetLevel(90)
        runCurrent()
        assertEquals(List(3) { livingRoom to 40 }, heos.volumeCommands)

        // Every other speaker keeps the common maximum.
        heos.connected(heosSystem(KITCHEN, volume = 20))
        spotify.value = spotifyRemote()
        advanceTimeBy(TargetResolver.DEFAULT_GRACE_MS + 1)
        engine.setVolume(90)
        runCurrent()
        assertEquals(VolumeTarget.Player(KITCHEN, "Kitchen") to 25, heos.volumeCommands.last())
    }

    @Test
    fun `a group rises only until its first speaker reaches its maximum`() = runTest {
        val engine = engine()
        settings.value = FivolaSettings(
            volume = VolumeSettings(maxLevel = 25),
            speakerLimits = mapOf(LIVING_ROOM to SpeakerLimit("Living room", 40)),
        )
        spotify.value = spotifyRemote()
        fun system(livingRoom: Int, kitchen: Int): HeosSystemState {
            val single = heosSystem(LIVING_ROOM, KITCHEN)
            val volumes = mapOf(LIVING_ROOM to livingRoom, KITCHEN to kitchen)
            val members = single.players.values.map { HeosGroupMember(it.player.pid, it.player.name, HeosGroupRole.UNKNOWN) }
            return single.copy(
                players = single.players.mapValues { (pid, p) -> p.copy(volume = volumes.getValue(pid)) },
                groups = mapOf(LIVING_ROOM to HeosGroup(LIVING_ROOM, "Living room + Kitchen", members)),
                groupVolumes = mapOf(LIVING_ROOM to maxOf(livingRoom, kitchen)),
            )
        }
        val group = VolumeTarget.Group(LIVING_ROOM, "Living room + Kitchen")
        heos.connected(system(livingRoom = 30, kitchen = 20))
        engine.setVolume(90)
        runCurrent()
        assertEquals(group to 35, heos.volumeCommands.last())

        // Turned down elsewhere: the state shows the new maximum without a key press.
        heos.system.value = system(livingRoom = 30, kitchen = 10)
        advanceTimeBy(MaxLevelResolver.DEFAULT_SETTLE_MS + 1)
        assertEquals(Decision.Intercept(group, 30, maxLevel = 40), engine.decision.value)
    }

    @Test
    fun `volume slider merges fast changes into the latest level`() = runTest {
        val engine = engine()
        spotify.value = spotifyRemote()
        heos.connected(heosSystem(LIVING_ROOM, volume = 20))

        engine.setVolume(21)
        engine.setVolume(22)
        engine.setVolume(23)
        runCurrent()

        assertEquals(listOf(livingRoom to 23), heos.volumeCommands)
    }

    @Test
    fun `volume slider and down key bring a speaker that is too loud to the maximum`() = runTest {
        val engine = engine()
        settings.value = FivolaSettings(volume = VolumeSettings(maxLevel = 30))
        spotify.value = spotifyRemote()
        heos.connected(heosSystem(LIVING_ROOM, volume = 55))

        engine.setVolume(55)
        runCurrent()
        engine.onVolumeKeyDown(VolumeDirection.DOWN, 0)
        engine.onVolumeKeyUp(VolumeDirection.DOWN)
        runCurrent()

        assertEquals(listOf(livingRoom to 30, livingRoom to 30), heos.volumeCommands)
    }

    @Test
    fun `never touches a speaker on which someone else plays Spotify`() = runTest {
        val engine = engine()
        spotify.value = spotifyRemote(TrackMetadata("Another song", "Someone", null))
        heos.connected(heosSystem(KITCHEN))
        runCurrent()

        assertEquals(Decision.PassThrough(Decision.Reason.NO_TARGET), engine.decision.value)
        assertFalse(engine.onVolumeKeyDown(VolumeDirection.UP, 0))
        engine.onRemoteAdjust(VolumeDirection.UP)
        engine.setVolume(40)
        runCurrent()
        assertTrue(heos.volumeCommands.isEmpty())
    }

    @Test
    fun `lets go of the speaker by itself when it keeps playing another track`() = runTest {
        val engine = engine()
        spotify.value = spotifyRemote()
        heos.connected(heosSystem(LIVING_ROOM, volume = 20))
        runCurrent()

        spotify.value = spotifyRemote(TrackMetadata("Another song", "Someone", null))
        runCurrent()
        assertEquals(Decision.Intercept(livingRoom, 20, maxLevel = 100), engine.decision.value)

        advanceTimeBy(TargetResolver.DEFAULT_GRACE_MS)
        runCurrent()
        assertEquals(Decision.PassThrough(Decision.Reason.NO_TARGET), engine.decision.value)
    }

    /** Spotify Connect plays on Living room, whose volume commands fail; one press marks it unreachable. */
    private fun TestScope.engineWithUnreachableLivingRoom(): InterceptionEngine {
        val engine = engine()
        spotify.value = spotifyRemote()
        heos.connected(heosSystem(LIVING_ROOM, volume = 20))
        heos.volumeFailure = IllegalStateException("no volume event")
        heos.reachable = false
        assertTrue(engine.onVolumeKeyDown(VolumeDirection.UP, 0))
        engine.onVolumeKeyUp(VolumeDirection.UP)
        runCurrent()
        heos.volumeFailure = null
        return engine
    }

    @Test
    fun `keys pass through after a failed volume command until HEOS reconnects`() = runTest {
        val engine = engineWithUnreachableLivingRoom()

        assertFalse(engine.onVolumeKeyDown(VolumeDirection.UP, 0))
        engine.onVolumeKeyUp(VolumeDirection.UP)
        runCurrent()
        assertTrue(engine.state.value.speakerUnreachable)
        assertEquals(Decision.PassThrough(Decision.Reason.TARGET_UNREACHABLE), engine.currentDecision())

        heos.disconnected()
        runCurrent()
        heos.connected(heosSystem(LIVING_ROOM, volume = 20))
        runCurrent()

        assertFalse(engine.state.value.speakerUnreachable)
        assertTrue(engine.onVolumeKeyDown(VolumeDirection.UP, 0))
    }

    @Test
    fun `no press is swallowed while the speaker is unreachable`() = runTest {
        val engine = engineWithUnreachableLivingRoom()
        val sent = heos.volumeCommands.size

        repeat(5) {
            assertFalse(engine.onVolumeKeyDown(VolumeDirection.DOWN, 0))
            assertFalse(engine.onVolumeKeyUp(VolumeDirection.DOWN))
            advanceTimeBy(1_000)
            runCurrent()
        }

        assertEquals(sent, heos.volumeCommands.size)
    }

    @Test
    fun `keys are intercepted again as soon as the speaker answers a check`() = runTest {
        val engine = engineWithUnreachableLivingRoom()

        advanceTimeBy(InterceptionEngine.DEFAULT_PROBE_INTERVAL_MS + 1)
        runCurrent()
        assertFalse(engine.onVolumeKeyDown(VolumeDirection.UP, 0))
        engine.onVolumeKeyUp(VolumeDirection.UP)

        heos.reachable = true
        advanceTimeBy(InterceptionEngine.DEFAULT_PROBE_INTERVAL_MS + 1)
        runCurrent()

        assertFalse(engine.state.value.speakerUnreachable)
        assertTrue(engine.onVolumeKeyDown(VolumeDirection.UP, 0))
    }

    @Test
    fun `a changed player list checks the unreachable speaker at once`() = runTest {
        val engine = engineWithUnreachableLivingRoom()
        val checks = heos.reachabilityChecks.size
        heos.reachable = true

        val withoutKitchen = heosSystem(LIVING_ROOM, volume = 20).let { it.copy(players = it.players - KITCHEN) }
        heos.system.value = withoutKitchen
        runCurrent()

        assertEquals(checks + 1, heos.reachabilityChecks.size)
        assertTrue(engine.onVolumeKeyDown(VolumeDirection.UP, 0))
    }

    @Test
    fun `without a known address the speaker is tried again after the check interval`() = runTest {
        val engine = engineWithUnreachableLivingRoom()
        heos.reachable = null

        advanceTimeBy(InterceptionEngine.DEFAULT_PROBE_INTERVAL_MS + 1)
        runCurrent()

        assertTrue(engine.onVolumeKeyDown(VolumeDirection.UP, 0))
    }

    @Test
    fun `another speaker is still controlled while one is unreachable`() = runTest {
        val engine = engineWithUnreachableLivingRoom()

        heos.connected(heosSystem(KITCHEN, volume = 20))
        runCurrent()

        assertTrue(engine.onVolumeKeyDown(VolumeDirection.UP, 0))
        engine.onVolumeKeyUp(VolumeDirection.UP)
        runCurrent()
        assertEquals(VolumeTarget.Player(KITCHEN, "Kitchen") to 21, heos.volumeCommands.last())
    }

    @Test
    fun `the first press after a pause checks the speaker and later presses pass if it is gone`() = runTest {
        val engine = engine()
        spotify.value = spotifyRemote()
        heos.connected(heosSystem(LIVING_ROOM, volume = 20))
        heos.reachable = false

        assertTrue(engine.onVolumeKeyDown(VolumeDirection.UP, 0))
        engine.onVolumeKeyUp(VolumeDirection.UP)
        runCurrent()

        assertEquals(listOf<VolumeTarget>(livingRoom), heos.reachabilityChecks)
        assertFalse(engine.onVolumeKeyDown(VolumeDirection.UP, 0))
        assertTrue(engine.state.value.speakerUnreachable)
    }

    @Test
    fun `quick presses do not check the speaker again`() = runTest {
        val engine = engine()
        spotify.value = spotifyRemote()
        heos.connected(heosSystem(LIVING_ROOM, volume = 20))

        repeat(3) {
            assertTrue(engine.onVolumeKeyDown(VolumeDirection.UP, 0))
            engine.onVolumeKeyUp(VolumeDirection.UP)
            advanceTimeBy(1_000)
            runCurrent()
        }
        assertEquals(1, heos.reachabilityChecks.size)

        advanceTimeBy(InterceptionEngine.DEFAULT_PROBE_AFTER_PAUSE_MS)
        engine.onVolumeKeyDown(VolumeDirection.UP, 0)
        engine.onVolumeKeyUp(VolumeDirection.UP)
        runCurrent()
        assertEquals(2, heos.reachabilityChecks.size)
    }

    @Test
    fun `remembers the last volume change`() = runTest {
        val engine = engine()
        spotify.value = spotifyRemote()
        heos.connected(heosSystem(LIVING_ROOM, volume = 20))
        runCurrent()

        engine.onVolumeKeyDown(VolumeDirection.UP, 0)
        engine.onVolumeKeyUp(VolumeDirection.UP)
        runCurrent()

        val last = engine.state.value.lastChange!!
        assertEquals(20, last.previousLevel)
        assertEquals(21, last.level)
        assertEquals(1, engine.keyLog.value.size)
    }

    @Test
    fun `reports a lost connection only after a while and only while it is wanted`() = runTest {
        val engine = engine()
        engine.start()
        spotify.value = spotifyRemote()
        runCurrent()
        heos.connected(heosSystem(LIVING_ROOM))
        runCurrent()

        heos.disconnected()
        advanceTimeBy(InterceptionEngine.DEFAULT_CONNECTION_LOST_AFTER_MS - 1)
        runCurrent()
        assertFalse(engine.state.value.connectionLost)
        advanceTimeBy(2)
        runCurrent()
        assertTrue(engine.state.value.connectionLost)

        heos.connected(heosSystem(LIVING_ROOM))
        runCurrent()
        assertFalse(engine.state.value.connectionLost)
    }

    @Test
    fun `a planned disconnect is not a lost connection`() = runTest {
        val engine = engine()
        engine.start()
        spotify.value = spotifyRemote()
        runCurrent()
        heos.connected(heosSystem(LIVING_ROOM))
        runCurrent()

        spotify.value = spotifyLocal
        advanceTimeBy(InterceptionEngine.DEFAULT_CONNECTION_LINGER_MS + 1)
        runCurrent()
        heos.disconnected()
        advanceTimeBy(InterceptionEngine.DEFAULT_CONNECTION_LOST_AFTER_MS + 1)
        runCurrent()

        assertEquals(1, heos.disconnects)
        assertFalse(engine.state.value.connectionLost)
    }

    @Test
    fun `search again restarts the search while a connection is wanted`() = runTest {
        val engine = engine()
        engine.start()
        engine.onUiStarted()
        runCurrent()
        assertEquals(1, heos.connects)

        engine.searchAgain()

        assertEquals(2, heos.connects)
    }

    @Test
    fun `reports whether the phone is on a local network`() = runTest {
        val engine = engine()
        runCurrent()
        assertTrue(engine.state.value.onLocalNetwork)

        localNetwork.value = null
        runCurrent()
        assertFalse(engine.state.value.onLocalNetwork)
    }
}
