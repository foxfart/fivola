// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.feature.settings

import io.github.foxfart.fivola.core.Decision
import io.github.foxfart.fivola.core.KeyLogEntry
import io.github.foxfart.fivola.core.MaxLevelResolver
import io.github.foxfart.fivola.core.SpotifyStatus
import io.github.foxfart.fivola.core.TrackComparison
import io.github.foxfart.fivola.core.VolumeTarget
import io.github.foxfart.fivola.heos.HeosClient
import io.github.foxfart.fivola.heos.HeosConnector
import io.github.foxfart.fivola.heos.HeosNowPlaying
import io.github.foxfart.fivola.heos.HeosPlayerState
import io.github.foxfart.fivola.service.engine.EngineState
import java.util.Locale

/**
 * Builds the plain-text diagnostics report. Technical on purpose; not translated.
 *
 * People paste the report into public bug reports, so it must not say anything about their home or
 * what they listen to: speakers and groups get numbers that stay the same within one report,
 * addresses show only their range, tracks only whether phone and speaker agree, and key presses
 * only the time between them.
 */
object Diagnostics {

    fun build(state: EngineState, keyLog: List<KeyLogEntry>, versionName: String): String = buildString {
        val names = Placeholders(state)
        appendLine("FIVOLA $versionName")
        appendLine("decision: ${describe(state.decision, names::of)}")
        appendLine("enabled: ${state.settings.enabled}, step: ${state.settings.volume.step}, max: ${state.settings.volume.maxLevel}")
        val limits = state.settings.speakerLimits.map { (pid, limit) -> "${names.speaker(pid)} ${limit.maxLevel}" }
        appendLine("own max: ${limits.ifEmpty { listOf("none") }.joinToString()}")
        appendLine("screen-off session: ${state.settings.screenOffSession}")
        appendLine("spotify: ${describe(state.spotify)}")
        appendLine("heos connection: ${connection(state.heosConnection, names)}")
        appendLine("heos device: ${device(state.heosDevice, names)}")
        appendLine("local network: ${state.onLocalNetwork}, lost: ${state.connectionLost}, unreachable: ${state.speakerUnreachable}")
        appendLine("permissions: ${state.permissions}")
        appendLine("players (${state.heos.players.size}), synced: ${state.heos.synced}")
        state.heos.players.forEach { (pid, p) ->
            val group = state.heos.groupOf(pid)?.let { " in ${names.group(it.gid)}" }.orEmpty()
            appendLine(
                "  ${names.speaker(pid)}$group ${p.playState} volume=${p.volume} sid=${p.nowPlaying?.sid}" +
                    track(state.spotify, p),
            )
        }
        appendLine("groups (${state.heos.groups.size})")
        state.heos.groups.values.forEach { g ->
            val members = g.members.joinToString { names.speaker(it.pid) }
            appendLine(
                "  ${names.group(g.gid)} volume=${state.heos.groupVolumes[g.gid]} " +
                    "leader=${names.speaker(g.leaderPid)} members=[$members] " +
                    "level of loudest member: ${answer(MaxLevelResolver.followsLoudestMember(g.gid, state.heos))}",
            )
        }
        appendLine("key log (${keyLog.size}), seconds before the last press")
        val last = keyLog.lastOrNull()?.timeMs ?: 0
        keyLog.forEach { e ->
            val seconds = String.format(Locale.ROOT, "%.1f", (last - e.timeMs) / 1000.0)
            appendLine("  -$seconds ${e.direction} ${describe(e.decision, names::of)} -> ${e.level}")
        }
    }

    /** With real names, for the developer screen only. */
    fun describe(decision: Decision): String = describe(decision) { it.toString() }

    /** Spotify state without track titles, which would be personal. */
    fun describe(spotify: SpotifyStatus): String = when (spotify) {
        SpotifyStatus.Inactive -> "inactive"
        is SpotifyStatus.Local -> "local ${spotify.playback}"
        is SpotifyStatus.Remote -> "remote ${spotify.playback} volume ${spotify.remoteVolume}/${spotify.remoteMaxVolume}"
    }

    private fun describe(decision: Decision, name: (VolumeTarget) -> String): String = when (decision) {
        is Decision.Intercept -> "intercept ${name(decision.target)} at ${decision.currentVolume}, max ${decision.maxLevel}"
        is Decision.PassThrough -> "pass through (${decision.reason})"
    }

    private fun connection(c: HeosClient.ConnectionState, names: Placeholders): String = when (c) {
        HeosClient.ConnectionState.Disconnected -> "disconnected"
        is HeosClient.ConnectionState.Connecting -> "connecting to ${names.host(c.host)}, attempt ${c.attempt}"
        is HeosClient.ConnectionState.Connected -> "connected to ${names.host(c.host)}"
    }

    private fun device(d: HeosConnector.Status, names: Placeholders): String = when (d) {
        HeosConnector.Status.Idle -> "idle"
        HeosConnector.Status.Discovering -> "discovering"
        HeosConnector.Status.NoDeviceFound -> "none found"
        is HeosConnector.Status.Using -> "using ${names.host(d.host)}, ${if (d.manual) "entered by hand" else "found"}"
    }

    /** Speakers are told apart by the track they play, so say whether it agrees, but not which one it is. */
    private fun track(spotify: SpotifyStatus, p: HeosPlayerState): String {
        if (spotify !is SpotifyStatus.Remote || p.nowPlaying?.sid != HeosNowPlaying.SID_SPOTIFY) return ""
        val match = TrackComparison.of(spotify.metadata, p.nowPlaying)
        return " title matches: ${answer(match.title)}, artist matches: ${answer(match.artist)}"
    }

    private fun answer(value: Boolean?): String = when (value) {
        true -> "yes"
        false -> "no"
        null -> "missing"
    }

    /** Replaces names, ids and addresses; the same speaker or group always gets the same number. */
    private class Placeholders(state: EngineState) {
        private val speakers = LinkedHashMap<Int, Int>()
        private val groups = LinkedHashMap<Int, Int>()
        private val pidOfHost = state.heos.players.values.mapNotNull { p -> p.player.ip?.let { it to p.player.pid } }.toMap()

        init {
            state.heos.players.keys.forEach(::speaker)
            state.heos.groups.keys.forEach(::group)
        }

        fun speaker(pid: Int): String = "Speaker ${speakers.getOrPut(pid) { speakers.size + 1 }}"

        fun group(gid: Int): String = "Group ${groups.getOrPut(gid) { groups.size + 1 }}"

        fun of(target: VolumeTarget): String = when (target) {
            is VolumeTarget.Player -> speaker(target.pid)
            is VolumeTarget.Group -> group(target.gid)
        }

        /** The address range is enough to tell an unusual network; the speaker tells which device it is. */
        fun host(host: String): String {
            val speaker = pidOfHost[host]?.let(::speaker) ?: "a device that is not a listed speaker"
            return "$speaker (${range(host)})"
        }

        private fun range(host: String): String = when {
            host.startsWith("10.") -> "10.x.x.x"
            host.startsWith("192.168.") -> "192.168.x.x"
            host.startsWith("169.254.") -> "169.254.x.x"
            host.startsWith("172.") -> "172.x.x.x"
            else -> "other address"
        }
    }
}
