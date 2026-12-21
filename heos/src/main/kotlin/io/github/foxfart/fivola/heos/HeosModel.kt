// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.heos

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/*
 * Typed views of HEOS CLI responses (spec 1.24, sections 4.2 and 4.3).
 *
 * Observed on real devices (docs/findings.md): ids are JSON numbers, can be negative and
 * fit in a signed 32-bit Int; the spec shows them as strings. Parsing accepts both.
 */

data class HeosPlayer(
    val pid: Int,
    val name: String,
    /** Group id (= pid of the group leader) if the player is grouped. */
    val gid: Int?,
    val model: String?,
    /**
     * Not in the spec, but reported by firmware 3.139. Null if it is missing or no address of the
     * local network (see [LocalAddress]): FIVOLA connects to it to check whether the player is on.
     */
    val ip: String?,
)

enum class HeosGroupRole { LEADER, MEMBER, UNKNOWN }

data class HeosGroupMember(val pid: Int, val name: String, val role: HeosGroupRole)

data class HeosGroup(val gid: Int, val name: String, val members: List<HeosGroupMember>) {
    val leaderPid: Int get() = members.firstOrNull { it.role == HeosGroupRole.LEADER }?.pid ?: gid
}

enum class HeosPlayState {
    PLAY, PAUSE, STOP, UNKNOWN;

    companion object {
        fun parse(value: String?): HeosPlayState = when (value) {
            "play" -> PLAY
            "pause" -> PAUSE
            "stop" -> STOP
            else -> UNKNOWN
        }
    }
}

data class HeosNowPlaying(
    val pid: Int,
    val type: String?,
    val song: String?,
    val artist: String?,
    val album: String?,
    val station: String?,
    /** Media id; `spotify:track:<id>` while Spotify Connect plays (findings). */
    val mid: String?,
    /** Source id, spec section 1.1; 4 = Spotify. */
    val sid: Int?,
    /** Not in the spec: group id of the player, if grouped (findings). */
    val gid: Int?,
) {
    companion object {
        const val SID_SPOTIFY = 4
    }
}

data class HeosVolume(val level: Int, val mute: Boolean?)

/** Turns JSON into the types above. Sizes and numbers are limited, because any device can send them. */
internal object HeosParsers {

    /** Longest name, title or other text that is kept. */
    const val MAX_TEXT_CHARS = 256

    /** Longest list of players, groups or group members that is read; real systems are far smaller. */
    const val MAX_ENTRIES = 64

    fun players(payload: JsonElement?): List<HeosPlayer> =
        (payload as? JsonArray).orEmpty().take(MAX_ENTRIES).mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            HeosPlayer(
                pid = o.int("pid") ?: return@mapNotNull null,
                name = o.str("name").orEmpty(),
                gid = o.int("gid"),
                model = o.str("model"),
                ip = o.str("ip")?.takeIf(LocalAddress::isPrivateIpv4),
            )
        }

    fun groups(payload: JsonElement?): List<HeosGroup> =
        (payload as? JsonArray).orEmpty().take(MAX_ENTRIES).mapNotNull { group(it) }

    fun group(el: JsonElement?): HeosGroup? {
        val o = el as? JsonObject ?: return null
        val members = (o["players"] as? JsonArray).orEmpty().take(MAX_ENTRIES).mapNotNull { m ->
            val mo = m as? JsonObject ?: return@mapNotNull null
            HeosGroupMember(
                pid = mo.int("pid") ?: return@mapNotNull null,
                name = mo.str("name").orEmpty(),
                role = when (mo.str("role")) {
                    "leader" -> HeosGroupRole.LEADER
                    "member" -> HeosGroupRole.MEMBER
                    else -> HeosGroupRole.UNKNOWN
                },
            )
        }
        return HeosGroup(gid = o.int("gid") ?: return null, name = o.str("name").orEmpty(), members = members)
    }

    fun nowPlaying(pid: Int, payload: JsonElement?): HeosNowPlaying? {
        val o = payload as? JsonObject ?: return null
        return HeosNowPlaying(
            pid = pid,
            type = o.str("type"),
            song = o.str("song"),
            artist = o.str("artist"),
            album = o.str("album"),
            station = o.str("station"),
            mid = o.str("mid"),
            sid = o.int("sid"),
            gid = o.int("gid"),
        )
    }

    /** Parses `level` and optional `mute` from a response or event message. */
    fun volume(params: Map<String, String>): HeosVolume? =
        level(params)?.let { HeosVolume(it, params["mute"]?.let { mute -> mute == "on" }) }

    /** The `level` of a response or event message, limited to the range HEOS has (spec 4.2.6, 4.3.4). */
    fun level(params: Map<String, String>): Int? =
        params["level"]?.toIntOrNull()?.coerceIn(HeosCommand.VOLUME_RANGE)

    /** Cuts [text] to [MAX_TEXT_CHARS] without splitting a character such as an emoji. */
    fun limited(text: String): String {
        if (text.length <= MAX_TEXT_CHARS) return text
        val end = if (text[MAX_TEXT_CHARS - 1].isHighSurrogate()) MAX_TEXT_CHARS - 1 else MAX_TEXT_CHARS
        return text.substring(0, end)
    }

    fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.let(::limited)

    /** Accepts JSON numbers and numeric strings; returns null for anything else. */
    fun JsonObject.int(key: String): Int? {
        val p = this[key] as? JsonPrimitive ?: return null
        return p.contentOrNull?.trim()?.toLongOrNull()?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()
    }
}
