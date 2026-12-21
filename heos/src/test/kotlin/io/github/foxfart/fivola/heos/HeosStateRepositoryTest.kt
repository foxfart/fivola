// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.heos

import io.github.foxfart.fivola.heos.FakeHeosServer.Companion.event
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HeosStateRepositoryTest {

    private val kitchen = -1000000002
    private val office = 1000000003
    private val officeHidden = -1000000005
    private val livingRoom = 1000000001

    private lateinit var system: FakeHeosSystem
    private lateinit var scope: CoroutineScope
    private lateinit var client: HeosClient
    private lateinit var repo: HeosStateRepository

    @Before
    fun setUp() {
        system = FakeHeosSystem()
        system.add(FakeHeosSystem.Player(kitchen, "Kitchen", volume = 18))
        system.add(FakeHeosSystem.Player(office, "Office", volume = 13))
        system.add(FakeHeosSystem.Player(livingRoom, "Living room", volume = 12))
        system.hidden += officeHidden
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        client = HeosClient(
            scope,
            HeosClient.Config(port = system.server.port, requestTimeoutMs = 1_000, initialBackoffMs = 50, maxBackoffMs = 200),
        )
        repo = HeosStateRepository(client, scope, settleDelayMs = 300)
    }

    @After
    fun tearDown() {
        runBlocking { client.stop() }
        scope.cancel()
        system.server.close()
    }

    private fun startSynced() = runBlocking {
        repo.start()
        client.start(system.server.host)
        await { it.synced }
    }

    private fun await(predicate: (HeosSystemState) -> Boolean) = runBlocking {
        withTimeout(3_000) { repo.state.first(predicate) }
    }

    @Test
    fun initialSyncReadsEverythingAndRegistersForEvents() {
        val s = startSynced()
        assertTrue(s.connected)
        assertTrue(system.eventsEnabled)
        assertEquals(setOf(kitchen, office, livingRoom), s.players.keys)
        assertEquals(18, s.players.getValue(kitchen).volume)
        assertEquals(HeosPlayState.STOP, s.players.getValue(office).playState)
        assertTrue(s.groups.isEmpty())
    }

    @Test
    fun followsGroupingAndGroupVolume() {
        startSynced()
        system.group(office, kitchen, volume = 19)
        val grouped = await { it.groups.containsKey(office) }
        assertEquals(listOf(office, kitchen), grouped.groups.getValue(office).members.map { it.pid })
        assertEquals(19, grouped.groupVolumes[office])
        assertEquals(office, grouped.players.getValue(kitchen).player.gid)
        assertEquals(office, grouped.groupOf(kitchen)?.gid)

        system.push(event("event/group_volume_changed", "gid=$office&level=25&mute=off"))
        await { it.groupVolumes[office] == 25 }

        system.ungroup(office)
        val ungrouped = await { it.groups.isEmpty() }
        assertNull(ungrouped.groupOf(kitchen))
        assertNull(ungrouped.players.getValue(kitchen).player.gid)
    }

    @Test
    fun followsSpotifyPlaybackAndVolumeEvents() {
        startSynced()
        system.startSpotify(livingRoom, "Song title", "Artist")
        val s = await { it.players.getValue(livingRoom).nowPlaying?.sid == HeosNowPlaying.SID_SPOTIFY }
        val p = s.players.getValue(livingRoom)
        assertEquals("Song title", p.nowPlaying?.song)
        assertEquals("spotify:track:x", p.nowPlaying?.mid)
        await { it.players.getValue(livingRoom).playState == HeosPlayState.PLAY }

        system.push(event("event/player_volume_changed", "pid=$livingRoom&level=25&mute=off"))
        system.push(event("event/player_volume_changed", "pid=$livingRoom&level=25&mute=off"))
        await { it.players.getValue(livingRoom).volume == 25 }
    }

    @Test
    fun ignoresEventsForUnlistedPlayers() {
        startSynced()
        system.push(event("event/player_state_changed", "pid=$officeHidden&state=play"))
        system.push(event("event/player_now_playing_changed", "pid=$officeHidden"))
        system.push(event("event/player_volume_changed", "pid=$office&level=30&mute=off"))
        val s = await { it.players.getValue(office).volume == 30 }
        assertFalse(officeHidden in s.players)
    }

    @Test
    fun rereadsDetailsShortlyAfterConnecting() {
        startSynced()
        // Value changes without an event (like a dormant CLI answering with bogus data at first).
        system.players.getValue(kitchen).volume = 44
        await { it.players.getValue(kitchen).volume == 44 }
    }

    @Test
    fun picksUpPlayersThatAppear() {
        startSynced()
        val newPid = 42
        system.add(FakeHeosSystem.Player(newPid, "Bad", volume = 7))
        system.push(event("event/players_changed"))
        val s = await { newPid in it.players }
        assertEquals(7, s.players.getValue(newPid).volume)
    }

    @Test
    fun keepsUpWithAFloodOfEvents() {
        startSynced()
        repeat(3_000) { i ->
            system.push(event("event/players_changed"))
            system.push(event("event/player_volume_changed", "pid=$office&level=${i % 50}&mute=off"))
            system.push(event("event/player_now_playing_progress", "pid=$office&cur_pos=$i&duration=3000"))
        }
        // The newest change always counts, even if older ones were lost on the way.
        system.push(event("event/player_volume_changed", "pid=$office&level=77&mute=off"))
        await { it.players.getValue(office).volume == 77 }
    }

    @Test
    fun resyncsAfterReconnect() {
        startSynced()
        // Change happens while the client cannot see it (no event), then the connection drops.
        system.players.getValue(kitchen).volume = 33
        system.server.dropClients()
        val s = await { it.synced && it.players[kitchen]?.volume == 33 }
        assertTrue(s.connected)
    }
}
