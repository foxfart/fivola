// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.core

import io.github.foxfart.fivola.heos.HeosNowPlaying
import io.github.foxfart.fivola.heos.HeosPlayState
import io.github.foxfart.fivola.heos.HeosPlayerState
import io.github.foxfart.fivola.heos.HeosSystemState
import java.text.Normalizer

/** Where the volume keys should act. */
sealed interface VolumeTarget {
    val name: String

    data class Player(val pid: Int, override val name: String) : VolumeTarget
    data class Group(val gid: Int, override val name: String) : VolumeTarget
}

sealed interface Resolution {
    data class Found(val target: VolumeTarget, val volume: Int?, val matchedBy: MatchedBy) : Resolution
    data class NotFound(val reason: Reason) : Resolution

    enum class MatchedBy {
        /** Title and artist match the phone's session. */
        METADATA,

        /** They matched a moment ago; phone and speaker are changing tracks. */
        REMEMBERED,
    }

    enum class Reason {
        SPOTIFY_NOT_REMOTE,
        HEOS_NOT_SYNCED,
        NO_SPOTIFY_PLAYER,
        AMBIGUOUS,
    }
}

/** How the track of the phone's session compares with the one a speaker reports; null if one side has no text. */
data class TrackComparison(val title: Boolean?, val artist: Boolean?) {

    companion object {
        fun of(phone: TrackMetadata?, heos: HeosNowPlaying?) = TrackComparison(
            title = compare(phone?.title, heos?.song) { a, b -> a.startsWith(b) || b.startsWith(a) },
            artist = compare(phone?.artist, heos?.artist) { a, b ->
                a.contains(b) || b.contains(a) || words(a).intersect(words(b)).isNotEmpty()
            },
        )

        private fun compare(phone: String?, heos: String?, matches: (String, String) -> Boolean): Boolean? {
            val a = TargetResolver.normalize(phone)
            val b = TargetResolver.normalize(heos)
            return if (a.isEmpty() || b.isEmpty()) null else matches(a, b)
        }

        private fun words(text: String) = text.split(' ').filter { it.length > 1 }.toSet()
    }
}

/**
 * Finds the HEOS player or group that this phone's Spotify plays to via Connect.
 *
 * HEOS does not say which Spotify account a speaker plays for, and several people can use Spotify
 * on different speakers at the same time. So a speaker that merely plays Spotify is never enough:
 *
 * 1. Candidates are HEOS players whose source is Spotify (`sid` 4) and whose play state fits the
 *    phone's session: while the phone plays, the speaker must play. While the phone is paused, a
 *    playing speaker belongs to someone else, unless it was this phone's speaker just before.
 * 2. A candidate is this phone's speaker if its title (and artist, if both sides have one)
 *    matches the phone's session. From then on it is remembered.
 * 3. Phone and speaker do not change tracks at the same moment. The remembered speaker therefore
 *    stays the target for up to [graceMs] without a match, even if another speaker matches.
 * 4. A grouped player is resolved to its group; all members of one group count as one target.
 * 5. Anything unclear, such as the same track on two speakers, yields no target, so the key press
 *    is passed through and Spotify itself changes the volume of the right speaker.
 *
 * [resolve] must be called on every change of its inputs, and may be called at any time from any
 * thread; it never waits for anything slow.
 */
class TargetResolver(
    private val graceMs: Long = DEFAULT_GRACE_MS,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** Players known to play for this phone; empty if there are none. */
    private var own: Set<Int> = emptySet()

    /** Since when [own] no longer matches the phone's session; null while it matches. */
    private var unconfirmedSince: Long? = null

    @Synchronized
    fun resolve(spotify: SpotifyStatus, heos: HeosSystemState): Resolution {
        if (spotify !is SpotifyStatus.Remote) return forget(Resolution.Reason.SPOTIFY_NOT_REMOTE)
        if (!heos.synced) return forget(Resolution.Reason.HEOS_NOT_SYNCED)

        val candidates = heos.players.values.filter { p ->
            p.nowPlaying?.sid == HeosNowPlaying.SID_SPOTIFY && stateFits(spotify.playback, p)
        }
        val matching = candidates.filter { matches(spotify.metadata, it.nowPlaying) }

        if (matching.none { it.player.pid in own } && isWithinGrace()) {
            val remembered = candidates.filter { it.player.pid in own }
            if (remembered.isNotEmpty()) return found(remembered, heos, Resolution.MatchedBy.REMEMBERED)
        }
        if (matching.isEmpty()) return Resolution.NotFound(Resolution.Reason.NO_SPOTIFY_PLAYER)

        val resolution = found(matching, heos, Resolution.MatchedBy.METADATA)
        if (resolution is Resolution.Found) {
            own = matching.mapTo(mutableSetOf()) { it.player.pid }
            unconfirmedSince = null
        } else {
            // The same track on several speakers: from here on any of them could be someone else's.
            forget()
        }
        return resolution
    }

    private fun stateFits(playback: PlaybackStatus, p: HeosPlayerState): Boolean = when (playback) {
        PlaybackStatus.PLAYING, PlaybackStatus.BUFFERING -> p.playState == HeosPlayState.PLAY
        PlaybackStatus.PAUSED, PlaybackStatus.STOPPED, PlaybackStatus.OTHER ->
            p.playState == HeosPlayState.PAUSE || (p.playState == HeosPlayState.PLAY && p.player.pid in own)
    }

    /** Whether [own] still counts without a match. Starts the grace period on the first call without one. */
    private fun isWithinGrace(): Boolean {
        if (own.isEmpty()) return false
        val now = clock()
        val since = unconfirmedSince ?: now.also { unconfirmedSince = it }
        // A clock that was set back must not extend the period.
        if (now - since in 0 until graceMs) return true
        forget()
        return false
    }

    private fun forget() {
        own = emptySet()
        unconfirmedSince = null
    }

    private fun forget(reason: Resolution.Reason): Resolution {
        forget()
        return Resolution.NotFound(reason)
    }

    private fun found(players: List<HeosPlayerState>, heos: HeosSystemState, matchedBy: Resolution.MatchedBy): Resolution {
        val target = players.map { targetOf(it, heos) }.distinct().singleOrNull()
            ?: return Resolution.NotFound(Resolution.Reason.AMBIGUOUS)
        val volume = when (target) {
            is VolumeTarget.Group -> heos.groupVolumes[target.gid]
            is VolumeTarget.Player -> heos.players[target.pid]?.volume
        }
        return Resolution.Found(target, volume, matchedBy)
    }

    private fun targetOf(p: HeosPlayerState, heos: HeosSystemState): VolumeTarget {
        val group = heos.groupOf(p.player.pid)
        return if (group != null) {
            VolumeTarget.Group(group.gid, group.name.trim())
        } else {
            VolumeTarget.Player(p.player.pid, p.player.name.trim())
        }
    }

    companion object {
        /** How long phone and speaker may show different tracks before the speaker no longer counts as the phone's. */
        const val DEFAULT_GRACE_MS = 5_000L

        /** Title must match; artist must overlap when both sides have one. */
        internal fun matches(phone: TrackMetadata?, heos: HeosNowPlaying?): Boolean =
            TrackComparison.of(phone, heos).let { it.title == true && it.artist != false }

        internal fun normalize(text: String?): String {
            if (text.isNullOrBlank()) return ""
            val noAccents = Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            return noAccents.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
        }
    }
}
