// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.engine

import io.github.foxfart.fivola.core.PlaybackStatus
import io.github.foxfart.fivola.core.SpotifyStatus
import io.github.foxfart.fivola.core.TrackMetadata
import io.github.foxfart.fivola.core.VolumeTarget
import io.github.foxfart.fivola.heos.HeosClient
import io.github.foxfart.fivola.heos.HeosConnector
import io.github.foxfart.fivola.heos.HeosNowPlaying
import io.github.foxfart.fivola.heos.HeosPlayState
import io.github.foxfart.fivola.heos.HeosPlayer
import io.github.foxfart.fivola.heos.HeosPlayerState
import io.github.foxfart.fivola.heos.HeosSystemState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

const val LIVING_ROOM = 1000000001
const val KITCHEN = -1000000002

val song = TrackMetadata("Song title", "Artist", "Album title")

fun spotifyRemote(metadata: TrackMetadata? = song) =
    SpotifyStatus.Remote(PlaybackStatus.PLAYING, metadata, remoteVolume = 3, remoteMaxVolume = 16)

val spotifyLocal = SpotifyStatus.Local(PlaybackStatus.PLAYING, song)

/** A synced HEOS system in which [spotifyOn] play [song] via Spotify, each at [volume]. */
fun heosSystem(vararg spotifyOn: Int, volume: Int = 20): HeosSystemState {
    val names = mapOf(LIVING_ROOM to "Living room", KITCHEN to "Kitchen")
    val players = names.mapValues { (pid, name) ->
        val playing = pid in spotifyOn
        HeosPlayerState(
            player = HeosPlayer(pid, name, gid = null, model = "Denon Home 150", ip = null),
            playState = if (playing) HeosPlayState.PLAY else HeosPlayState.STOP,
            nowPlaying = if (playing) {
                HeosNowPlaying(pid, "station", song.title, song.artist, "", song.title, "spotify:track:x", 4, null)
            } else {
                null
            },
            volume = volume,
        )
    }
    return HeosSystemState(connected = true, synced = true, players = players)
}

class FakeHeosLink : HeosLink {
    override val connection = MutableStateFlow<HeosClient.ConnectionState>(HeosClient.ConnectionState.Disconnected)
    override val device = MutableStateFlow<HeosConnector.Status>(HeosConnector.Status.Idle)
    override val system = MutableStateFlow(HeosSystemState())

    var stateSyncStarts = 0
    var connects = 0
    var disconnects = 0
    var reconnectRequests = 0
    val volumeCommands = mutableListOf<Pair<VolumeTarget, Int>>()

    /** When set, every volume command fails with this exception. */
    var volumeFailure: Exception? = null

    /** What a reachability check answers; null means the address is unknown. */
    var reachable: Boolean? = true
    val reachabilityChecks = mutableListOf<VolumeTarget>()

    fun connected(system: HeosSystemState) {
        connection.value = HeosClient.ConnectionState.Connected("192.168.1.20")
        this.system.value = system
    }

    override fun startStateSync() {
        stateSyncStarts++
    }

    override fun connect(manualHost: Flow<String?>) {
        connects++
    }

    override suspend fun disconnect() {
        disconnects++
    }

    override fun reconnectNow() {
        reconnectRequests++
    }

    override suspend fun setVolume(target: VolumeTarget, level: Int) {
        volumeFailure?.let { throw it }
        volumeCommands += target to level
    }

    override suspend fun isReachable(target: VolumeTarget): Boolean? {
        reachabilityChecks += target
        return reachable
    }

    fun disconnected() {
        connection.value = HeosClient.ConnectionState.Disconnected
    }
}
