// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.heos

/**
 * One HEOS CLI command: `heos://<group>/<command>?<a1>=<v1>&<a2>=<v2>`.
 *
 * Format and escaping follow the HEOS CLI Protocol Specification 1.24, section 3.1:
 * the characters `&`, `=` and `%` in attribute values are sent as `%26`, `%3D` and `%25`.
 */
data class HeosCommand(
    val group: String,
    val name: String,
    val params: List<Pair<String, String>> = emptyList(),
) {
    /** `group/name`, as echoed in the `heos.command` field of the response. */
    val key: String get() = "$group/$name"

    fun toLine(): String = buildString {
        append("heos://").append(group).append('/').append(name)
        if (params.isNotEmpty()) {
            append('?')
            params.joinTo(this, "&") { (k, v) -> "$k=${encode(v)}" }
        }
    }

    override fun toString(): String = toLine()

    companion object {
        fun encode(value: String): String =
            value.replace("%", "%25").replace("&", "%26").replace("=", "%3D")

        fun decode(value: String): String =
            value.replace("%26", "&").replace("%3D", "=").replace("%3d", "=").replace("%25", "%")

        /** Normalises a `heos.command` value for matching; the spec shows stray spaces (e.g. `player/ set_volume`). */
        fun normalizeKey(command: String): String = command.filterNot { it.isWhitespace() }

        // Commands used by the app, spec 1.24 sections in comments.
        fun registerForChangeEvents(enable: Boolean) =
            HeosCommand("system", "register_for_change_events", listOf("enable" to onOff(enable))) // 4.1.1
        fun heartBeat() = HeosCommand("system", "heart_beat") // 4.1.5
        fun getPlayers() = HeosCommand("player", "get_players") // 4.2.1
        fun getPlayState(pid: Int) = HeosCommand("player", "get_play_state", listOf("pid" to "$pid")) // 4.2.3
        fun getNowPlayingMedia(pid: Int) =
            HeosCommand("player", "get_now_playing_media", listOf("pid" to "$pid")) // 4.2.5
        fun getPlayerVolume(pid: Int) = HeosCommand("player", "get_volume", listOf("pid" to "$pid")) // 4.2.6
        fun setPlayerVolume(pid: Int, level: Int) =
            HeosCommand("player", "set_volume", listOf("pid" to "$pid", "level" to "${checkLevel(level)}")) // 4.2.7
        fun getGroups() = HeosCommand("group", "get_groups") // 4.3.1
        fun getGroupVolume(gid: Int) = HeosCommand("group", "get_volume", listOf("gid" to "$gid")) // 4.3.4
        fun setGroupVolume(gid: Int, level: Int) =
            HeosCommand("group", "set_volume", listOf("gid" to "$gid", "level" to "${checkLevel(level)}")) // 4.3.5

        /** Volume range 0..100 for players and groups (spec 4.2.7, 4.3.5). */
        val VOLUME_RANGE = 0..100

        private fun checkLevel(level: Int): Int {
            require(level in VOLUME_RANGE) { "Volume level $level outside $VOLUME_RANGE" }
            return level
        }

        private fun onOff(on: Boolean) = if (on) "on" else "off"
    }
}
