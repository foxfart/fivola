// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.heos

import io.github.foxfart.fivola.heos.FakeHeosServer.Companion.event
import io.github.foxfart.fivola.heos.FakeHeosServer.Companion.parse
import io.github.foxfart.fivola.heos.FakeHeosServer.Companion.response

/**
 * A small simulated HEOS system behind [FakeHeosServer]: answers the read commands the app
 * uses from an in-memory model, and can produce the events a real system would send.
 * Response shapes follow the real devices (docs/findings.md): numeric ids, `ip` field.
 */
class FakeHeosSystem {
    data class Player(
        val pid: Int,
        val name: String,
        var state: String = "stop",
        var volume: Int = 10,
        var song: String = "",
        var artist: String = "",
        var sid: Int = 3,
        var mid: String = "1",
    )

    val players = linkedMapOf<Int, Player>()
    /** gid -> member pids, leader first. */
    val groups = linkedMapOf<Int, List<Int>>()
    val groupVolumes = mutableMapOf<Int, Int>()
    /** Pids that answer but are not listed (hidden stereo partner). */
    val hidden = mutableSetOf<Int>()
    @Volatile var eventsEnabled = false

    val server = FakeHeosServer { handle(it) }

    fun add(p: Player) = p.also { players[it.pid] = it }

    private fun gidOf(pid: Int) = groups.entries.firstOrNull { pid in it.value }?.key

    @Synchronized
    fun handle(line: String): List<String> {
        val (key, p) = parse(line)
        val pid = p["pid"]?.toInt()
        val gid = p["gid"]?.toInt()
        return listOf(
            when (key) {
                "system/register_for_change_events" -> {
                    eventsEnabled = p["enable"] == "on"
                    response(key, "enable=${p["enable"]}")
                }
                "system/heart_beat" -> response(key)
                "player/get_players" -> response(key, payload = players.values.joinToString(",", "[", "]") { pl ->
                    val g = gidOf(pl.pid)?.let { ""","gid":$it""" } ?: ""
                    """{"name":"${pl.name}","pid":${pl.pid}$g,"model":"Fake","ip":"127.0.0.1"}"""
                })
                "group/get_groups" -> response(key, payload = groups.entries.joinToString(",", "[", "]") { (g, members) ->
                    val m = members.mapIndexed { i, id ->
                        """{"name":"${players[id]?.name}","pid":$id,"role":"${if (i == 0) "leader" else "member"}"}"""
                    }.joinToString(",")
                    """{"name":"G$g","gid":$g,"players":[$m]}"""
                })
                "player/get_play_state" -> response(key, "pid=$pid&state=${players[pid]?.state ?: "stop"}")
                "player/get_now_playing_media" -> {
                    val pl = players[pid]
                    val g = pid?.let { gidOf(it) }?.let { ""","gid":$it""" } ?: ""
                    response(
                        key, "pid=$pid",
                        """{"type":"station","song":"${pl?.song}","station":"${pl?.song}","album":"","artist":"${pl?.artist}","mid":"${pl?.mid}","sid":${pl?.sid ?: 0}$g}""",
                    )
                }
                "player/get_volume" -> response(key, "pid=$pid&level=${players[pid]?.volume ?: 0}")
                "group/get_volume" -> response(key, "gid=$gid&level=${groupVolumes[gid] ?: 0}")
                "player/set_volume" -> {
                    val level = p.getValue("level").toInt()
                    players[pid]?.volume = level
                    emit(event("event/player_volume_changed", "pid=$pid&level=$level&mute=off"))
                    response(key, "pid=$pid&level=$level")
                }
                "group/set_volume" -> {
                    val level = p.getValue("level").toInt()
                    groupVolumes[gid!!] = level
                    emit(event("event/group_volume_changed", "gid=$gid&level=$level&mute=off"))
                    response(key, "gid=$gid&level=$level")
                }
                else -> response(key, "eid=1&text=Unknown", result = "fail")
            },
        )
    }


    private fun emit(line: String) {
        if (eventsEnabled) Thread { Thread.sleep(20); server.push(line) }.start()
    }

    /** Sends an event now (if the client registered for events). */
    fun push(line: String) {
        if (eventsEnabled) server.push(line)
    }

    // Helpers that change the model and send the events a real system sends.

    fun startSpotify(pid: Int, song: String, artist: String) {
        val members = gidOf(pid)?.let { groups[it] } ?: listOf(pid)
        members.forEach { id ->
            players[id]?.apply { state = "play"; this.song = song; this.artist = artist; sid = 4; mid = "spotify:track:x" }
        }
        members.forEach { push(event("event/player_state_changed", "pid=$it&state=play")) }
        members.forEach { push(event("event/player_now_playing_changed", "pid=$it")) }
    }

    fun group(leader: Int, vararg members: Int, volume: Int = 20) {
        groups[leader] = listOf(leader) + members.toList()
        groupVolumes[leader] = volume
        push(event("event/groups_changed"))
    }

    fun ungroup(leader: Int) {
        groups.remove(leader)
        push(event("event/groups_changed"))
    }
}
