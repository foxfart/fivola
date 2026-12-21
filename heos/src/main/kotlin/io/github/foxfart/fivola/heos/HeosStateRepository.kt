// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.heos

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Snapshot of one player as far as the app needs it. */
data class HeosPlayerState(
    val player: HeosPlayer,
    val playState: HeosPlayState = HeosPlayState.UNKNOWN,
    val nowPlaying: HeosNowPlaying? = null,
    val volume: Int? = null,
)

/** Snapshot of the whole HEOS system. */
data class HeosSystemState(
    val connected: Boolean = false,
    /** True once players, groups and their details were read after the last (re)connect. */
    val synced: Boolean = false,
    val players: Map<Int, HeosPlayerState> = emptyMap(),
    val groups: Map<Int, HeosGroup> = emptyMap(),
    val groupVolumes: Map<Int, Int> = emptyMap(),
) {
    /** The group [pid] belongs to, if any. */
    fun groupOf(pid: Int): HeosGroup? =
        groups.values.firstOrNull { g -> g.members.any { it.pid == pid } }
            ?: players[pid]?.player?.gid?.let { groups[it] }
}

/**
 * Keeps [state] in sync with the HEOS system, driven by change events (spec section 5),
 * not by polling.
 *
 * After every (re)connect it registers for change events and then reads players, groups,
 * play states, now-playing media and volumes. Registering first (unlike the order suggested
 * in spec 2.1.1) means no change between reading and registering is lost; the few extra
 * events are harmless.
 *
 * Pids that are not in `get_players` (e.g. the hidden half of a stereo pair, see
 * docs/findings.md) are ignored.
 *
 * Only a limited number of changes wait to be processed. If a device sends events faster than
 * they can be handled, the oldest ones are lost (see [HeosClient.events]) and the newest count.
 */
class HeosStateRepository(
    private val client: HeosClient,
    private val scope: CoroutineScope,
    private val settleDelayMs: Long = 5_000,
) {
    private val _state = MutableStateFlow(HeosSystemState())
    val state: StateFlow<HeosSystemState> = _state.asStateFlow()

    private sealed interface Work {
        data object FullSync : Work
        data object SettleReload : Work
        data object Topology : Work
        data class Event(val event: HeosEvent) : Work
    }

    /** All updates are processed one after another, in order. */
    private val work = Channel<Work>(WAITING_WORK)
    private var jobs: List<Job> = emptyList()
    private var settleJob: Job? = null

    fun start() {
        if (jobs.isNotEmpty()) return
        jobs = listOf(
            scope.launch {
                client.connectionState.collect { cs ->
                    if (cs is HeosClient.ConnectionState.Connected) {
                        work.send(Work.FullSync)
                    } else {
                        _state.update { it.copy(connected = false, synced = false) }
                    }
                }
            },
            scope.launch {
                client.events.collect { if (it !is HeosEvent.Other) work.send(Work.Event(it)) }
            },
            scope.launch { for (item in work) process(item) },
        )
    }

    fun stop() {
        settleJob?.cancel()
        jobs.forEach { it.cancel() }
        jobs = emptyList()
    }

    private suspend fun process(item: Work) {
        try {
            when (item) {
                Work.FullSync -> fullSync()
                Work.SettleReload -> if (_state.value.connected) refreshTopology(reloadDetails = true)
                Work.Topology -> refreshTopology()
                is Work.Event -> apply(item.event)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: HeosException) {
            // Connection problems are handled by the client; the next (re)connect resyncs.
        }
    }

    private suspend fun fullSync() {
        client.registerForChangeEvents(true)
        _state.update { it.copy(connected = true, synced = false) }
        // Changes may have been missed while disconnected: reload every player's details.
        refreshTopology(reloadDetails = true)
        _state.update { it.copy(synced = true) }
        // A device whose CLI module was dormant can answer with incomplete data right after the
        // first connection (spec 2.1.1; seen once as volume 0 and empty now-playing data, see
        // docs/findings.md). Read everything once more after a short while.
        settleJob?.cancel()
        settleJob = scope.launch {
            delay(settleDelayMs)
            work.send(Work.SettleReload)
        }
    }

    /** Re-reads players and groups and loads details for players not seen before. */
    private suspend fun refreshTopology(reloadDetails: Boolean = false) {
        val players = client.getPlayers()
        val groups = client.getGroups().associateBy { it.gid }
        val known = if (reloadDetails) emptyMap() else _state.value.players
        val merged = players.associate { p ->
            p.pid to (known[p.pid]?.copy(player = p) ?: loadPlayer(p))
        }
        // A gid is the leader's pid and can come back with other members: always re-read.
        val groupVolumes = groups.keys.associateWith { gid -> client.getGroupVolume(gid) }
        _state.update { it.copy(players = merged, groups = groups, groupVolumes = groupVolumes) }
    }

    private suspend fun loadPlayer(p: HeosPlayer) = HeosPlayerState(
        player = p,
        playState = client.getPlayState(p.pid),
        nowPlaying = client.getNowPlaying(p.pid),
        volume = client.getPlayerVolume(p.pid),
    )

    private suspend fun apply(event: HeosEvent) {
        when (event) {
            HeosEvent.PlayersChanged, HeosEvent.GroupsChanged -> refreshTopology()
            is HeosEvent.PlayerStateChanged ->
                updatePlayer(event.pid) { it.copy(playState = event.state) }
            is HeosEvent.NowPlayingChanged -> if (event.pid in _state.value.players) {
                val np = client.getNowPlaying(event.pid)
                updatePlayer(event.pid) { it.copy(nowPlaying = np) }
            }
            is HeosEvent.PlayerVolumeChanged ->
                updatePlayer(event.pid) { it.copy(volume = event.volume.level) }
            is HeosEvent.GroupVolumeChanged -> _state.update { s ->
                if (event.gid in s.groups) s.copy(groupVolumes = s.groupVolumes + (event.gid to event.volume.level)) else s
            }
            HeosEvent.SourcesChanged, is HeosEvent.Other -> Unit
        }
    }

    private fun updatePlayer(pid: Int, change: (HeosPlayerState) -> HeosPlayerState) = _state.update { s ->
        val current = s.players[pid] ?: return@update s
        s.copy(players = s.players + (pid to change(current)))
    }

    private companion object {
        const val WAITING_WORK = 64
    }
}
