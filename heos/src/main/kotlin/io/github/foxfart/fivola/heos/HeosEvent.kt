// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.heos

/** Change events (unsolicited responses), spec 1.24 section 5. */
sealed interface HeosEvent {
    data object SourcesChanged : HeosEvent // 5.1
    data object PlayersChanged : HeosEvent // 5.2
    data object GroupsChanged : HeosEvent // 5.3
    data class PlayerStateChanged(val pid: Int, val state: HeosPlayState) : HeosEvent // 5.4
    data class NowPlayingChanged(val pid: Int) : HeosEvent // 5.5
    data class PlayerVolumeChanged(val pid: Int, val volume: HeosVolume) : HeosEvent // 5.9
    data class GroupVolumeChanged(val gid: Int, val volume: HeosVolume) : HeosEvent // 5.12

    /** Any other event, e.g. now playing progress, queue or repeat mode changes; its details are dropped. */
    data class Other(val command: String) : HeosEvent

    companion object {
        fun from(message: HeosMessage): HeosEvent? {
            if (!message.isEvent) return null
            val p = message.messageParameters()
            val pid = p["pid"]?.toIntOrNull()
            val gid = p["gid"]?.toIntOrNull()
            return when (HeosCommand.normalizeKey(message.command)) {
                "event/sources_changed" -> SourcesChanged
                "event/players_changed" -> PlayersChanged
                "event/groups_changed" -> GroupsChanged
                "event/player_state_changed" ->
                    pid?.let { PlayerStateChanged(it, HeosPlayState.parse(p["state"])) }
                "event/player_now_playing_changed" -> pid?.let { NowPlayingChanged(it) }
                "event/player_volume_changed" ->
                    pid?.let { id -> HeosParsers.volume(p)?.let { PlayerVolumeChanged(id, it) } }
                "event/group_volume_changed" ->
                    gid?.let { id -> HeosParsers.volume(p)?.let { GroupVolumeChanged(id, it) } }
                else -> null
            } ?: Other(HeosParsers.limited(message.command))
        }
    }
}
