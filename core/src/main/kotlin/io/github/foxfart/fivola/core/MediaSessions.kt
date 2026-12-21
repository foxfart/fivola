// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.core

/** Platform-independent copy of what the app needs from one Android media session. */
data class MediaSessionSnapshot(
    val packageName: String,
    /** True if the session plays on a remote device (Android `PLAYBACK_TYPE_REMOTE`), e.g. Spotify Connect. */
    val isRemote: Boolean,
    val playback: PlaybackStatus,
    val metadata: TrackMetadata?,
    /** Remote volume as the session reports it (current, max); only meaningful when [isRemote]. */
    val remoteVolume: Int? = null,
    val remoteMaxVolume: Int? = null,
)

enum class PlaybackStatus { PLAYING, PAUSED, STOPPED, BUFFERING, OTHER }

data class TrackMetadata(val title: String?, val artist: String?, val album: String?)

/** What Spotify is doing on this phone right now. */
sealed interface SpotifyStatus {
    /** No Spotify media session (Spotify closed, or notification access missing). */
    data object Inactive : SpotifyStatus

    /** Spotify plays on the phone itself (or to Bluetooth/headphones). */
    data class Local(val playback: PlaybackStatus, val metadata: TrackMetadata?) : SpotifyStatus

    /** Spotify controls a remote device via Spotify Connect. */
    data class Remote(
        val playback: PlaybackStatus,
        val metadata: TrackMetadata?,
        val remoteVolume: Int?,
        val remoteMaxVolume: Int?,
    ) : SpotifyStatus
}

object SpotifyDetector {

    /** Package names of Spotify apps whose sessions are considered. */
    private val SPOTIFY_PACKAGES = setOf("com.spotify.music")

    /** Whether [packageName] is a Spotify app. Sessions of all other apps are none of FIVOLA's business. */
    fun isSpotify(packageName: String): Boolean = packageName in SPOTIFY_PACKAGES

    /**
     * Derives the Spotify status from the active media sessions, which Android lists in
     * priority order. If Spotify has several sessions, a remote one wins: that is the one
     * the volume keys act on while Spotify Connect is in use.
     */
    fun evaluate(sessions: List<MediaSessionSnapshot>): SpotifyStatus {
        val spotify = sessions.filter { isSpotify(it.packageName) }
        val session = spotify.firstOrNull { it.isRemote } ?: spotify.firstOrNull() ?: return SpotifyStatus.Inactive
        return if (session.isRemote) {
            SpotifyStatus.Remote(session.playback, session.metadata, session.remoteVolume, session.remoteMaxVolume)
        } else {
            SpotifyStatus.Local(session.playback, session.metadata)
        }
    }
}
