// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.core

import io.github.foxfart.fivola.heos.HeosGroup
import io.github.foxfart.fivola.heos.HeosGroupMember
import io.github.foxfart.fivola.heos.HeosGroupRole
import io.github.foxfart.fivola.heos.HeosNowPlaying
import io.github.foxfart.fivola.heos.HeosPlayState
import io.github.foxfart.fivola.heos.HeosPlayer
import io.github.foxfart.fivola.heos.HeosPlayerState
import io.github.foxfart.fivola.heos.HeosSystemState

/** Invented HEOS system; its data has the shape of real answers (docs/findings.md), such as negative ids. */
object Scenarios {
    const val KITCHEN = -1000000002
    const val LIVING_ROOM = 1000000001
    const val OFFICE = 1000000003
    const val STUDIO = -1000000004

    val song = TrackMetadata("Song title - Extended Version", "Artist", "Album title")

    fun spotifyRemote(playback: PlaybackStatus = PlaybackStatus.PLAYING, metadata: TrackMetadata? = song) =
        SpotifyStatus.Remote(playback, metadata, remoteVolume = 3, remoteMaxVolume = 16)

    fun spotifyOn(pid: Int, state: HeosPlayState = HeosPlayState.PLAY, title: String = song.title!!, artist: String = song.artist!!) =
        Triple(pid, state, HeosNowPlaying(pid, "station", title, artist, "", title, "spotify:track:x", 4, null))

    fun otherSource(pid: Int, sid: Int, state: HeosPlayState = HeosPlayState.PLAY, title: String = "Other song") =
        Triple(pid, state, HeosNowPlaying(pid, "song", title, "Other band", "", null, "100000001", sid, null))

    private val names = mapOf(KITCHEN to "Kitchen ", LIVING_ROOM to "Living room", OFFICE to "Office", STUDIO to "Studio")

    fun system(
        vararg players: Triple<Int, HeosPlayState, HeosNowPlaying?>,
        groups: Map<Int, List<Int>> = emptyMap(),
        volumes: Map<Int, Int> = emptyMap(),
        groupVolumes: Map<Int, Int> = emptyMap(),
        synced: Boolean = true,
    ): HeosSystemState {
        val gidOf = groups.flatMap { (gid, members) -> members.map { it to gid } }.toMap()
        val all = names.keys.associateWith { pid ->
            val entry = players.firstOrNull { it.first == pid }
            HeosPlayerState(
                player = HeosPlayer(pid, names.getValue(pid), gidOf[pid], "Denon", null),
                playState = entry?.second ?: HeosPlayState.STOP,
                nowPlaying = entry?.third,
                volume = volumes[pid] ?: 10,
            )
        }
        val groupObjects = groups.mapValues { (gid, members) ->
            HeosGroup(
                gid,
                members.joinToString(" + ") { names.getValue(it).trim() },
                members.mapIndexed { i, pid ->
                    HeosGroupMember(pid, names.getValue(pid), if (i == 0) HeosGroupRole.LEADER else HeosGroupRole.MEMBER)
                },
            )
        }
        return HeosSystemState(
            connected = synced,
            synced = synced,
            players = all,
            groups = groupObjects,
            groupVolumes = groupVolumes,
        )
    }
}
