// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.media

import android.content.Context
import android.media.MediaMetadata
import android.media.VolumeProvider
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import io.github.foxfart.fivola.core.TrackMetadata
import io.github.foxfart.fivola.core.VolumeDirection
import io.github.foxfart.fivola.service.engine.RemoteVolumeSessionControl

/**
 * While the screen is off, Android does not pass volume keys to accessibility services but to
 * the playing media session with the highest priority, which is Spotify's. This class registers
 * an own media session that plays "remotely" with a [VolumeProvider] (the public API cast apps
 * use). If Android ranks it above Spotify's session, the volume keys reach [onAdjust] in fine
 * steps, even with the screen off. Tested on a Pixel 8a with Android 17, also across track
 * changes; Android does not guarantee this ranking.
 *
 * Android ranks a session higher when it most recently started playing, so [reassert] moves it
 * back to the top after Spotify changed its own state. Play/pause/skip are passed on to Spotify.
 * The session posts no notification, so no second player shows up.
 *
 * With the screen on, the accessibility service consumes the keys first, so nothing is doubled.
 * [onAdjust] and [onSetLevel] check themselves whether the keys are currently intercepted.
 */
class RemoteVolumeSession(
    private val context: Context,
    private val onAdjust: (VolumeDirection) -> Unit,
    private val onSetLevel: (Int) -> Unit,
    private val spotifyControls: () -> MediaController.TransportControls?,
) : RemoteVolumeSessionControl {
    private val handler = Handler(Looper.getMainLooper())
    private var session: MediaSession? = null
    private var volumeProvider: VolumeProvider? = null

    override fun activate(level: Int, metadata: TrackMetadata?) {
        handler.post {
            val s = session ?: create()
            volumeProvider?.currentVolume = level.coerceIn(0, MAX_LEVEL)
            s.setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, metadata?.title.orEmpty())
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, metadata?.artist.orEmpty())
                    .build(),
            )
        }
    }

    /** Moves the session to the top again by restarting its "playing" state. */
    override fun reassert() {
        handler.post {
            val s = session ?: return@post
            s.setPlaybackState(state(PlaybackState.STATE_PAUSED))
            s.setPlaybackState(state(PlaybackState.STATE_PLAYING))
        }
    }

    override fun release() {
        handler.post {
            session?.run {
                isActive = false
                release()
            }
            session = null
            volumeProvider = null
        }
    }

    private fun create(): MediaSession {
        val provider = object : VolumeProvider(VOLUME_CONTROL_ABSOLUTE, MAX_LEVEL, 0) {
            override fun onAdjustVolume(direction: Int) {
                when {
                    direction > 0 -> onAdjust(VolumeDirection.UP)
                    direction < 0 -> onAdjust(VolumeDirection.DOWN)
                }
            }

            override fun onSetVolumeTo(volume: Int) = onSetLevel(volume.coerceIn(0, MAX_LEVEL))
        }
        val s = MediaSession(context, SESSION_TAG).apply {
            setPlaybackToRemote(provider)
            setCallback(
                object : MediaSession.Callback() {
                    override fun onPlay() {
                        spotifyControls()?.play()
                    }

                    override fun onPause() {
                        spotifyControls()?.pause()
                    }

                    override fun onSkipToNext() {
                        spotifyControls()?.skipToNext()
                    }

                    override fun onSkipToPrevious() {
                        spotifyControls()?.skipToPrevious()
                    }
                },
                handler,
            )
            setPlaybackState(state(PlaybackState.STATE_PLAYING))
            isActive = true
        }
        session = s
        volumeProvider = provider
        return s
    }

    private fun state(state: Int) = PlaybackState.Builder()
        .setActions(
            PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS,
        )
        .setState(state, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
        .build()

    private companion object {
        const val SESSION_TAG = "FivolaRemoteVolume"

        /** HEOS volume range is 0..100 (HEOS CLI Protocol Specification, section 4.2.7). */
        const val MAX_LEVEL = 100
    }
}
