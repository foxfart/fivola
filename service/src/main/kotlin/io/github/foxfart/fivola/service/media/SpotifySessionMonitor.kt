// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.media

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationManagerCompat
import io.github.foxfart.fivola.core.MediaSessionSnapshot
import io.github.foxfart.fivola.core.PlaybackStatus
import io.github.foxfart.fivola.core.SpotifyDetector
import io.github.foxfart.fivola.core.SpotifyStatus
import io.github.foxfart.fivola.core.TrackMetadata
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Watches the system's media sessions and reports what Spotify is doing ([status]).
 * Thin Android adapter: the decision itself is [SpotifyDetector] in the core module.
 *
 * Android only hands out the list of all sessions. Those of other apps are dropped by their package
 * name right away: neither their titles nor their playback state are ever read.
 *
 * Requires notification access ([hasNotificationAccess]); without it Spotify counts as inactive.
 */
class SpotifySessionMonitor(private val context: Context) {

    private val sessionManager = context.getSystemService(MediaSessionManager::class.java)
    private val listenerComponent = ComponentName(context, MediaSessionListenerService::class.java)
    private val handler = Handler(Looper.getMainLooper())

    private val _status = MutableStateFlow<SpotifyStatus>(SpotifyStatus.Inactive)
    val status: StateFlow<SpotifyStatus> = _status.asStateFlow()

    // Read right away, so the first screen already knows whether access is granted.
    private val _hasNotificationAccess = MutableStateFlow(
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName),
    )
    val hasNotificationAccess: StateFlow<Boolean> = _hasNotificationAccess.asStateFlow()

    /** Set by [MediaSessionListenerService]; the system setting can lag behind the bind. */
    @Volatile
    private var listenerConnected = false

    /** Spotify's sessions only. */
    private var controllers: List<MediaController> = emptyList()

    private val controllerCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = update()
        override fun onMetadataChanged(metadata: MediaMetadata?) = update()
        override fun onAudioInfoChanged(info: MediaController.PlaybackInfo) = update()
        override fun onSessionDestroyed() = update()
    }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        watch(list.orEmpty())
    }

    private val subscription = ActiveSessionsSubscription(
        source = object : ActiveSessionsSubscription.Source<MediaController> {
            override fun subscribe(): List<MediaController> {
                sessionManager.addOnActiveSessionsChangedListener(sessionsListener, listenerComponent, handler)
                return sessionManager.getActiveSessions(listenerComponent)
            }

            override fun unsubscribe() = sessionManager.removeOnActiveSessionsChangedListener(sessionsListener)
        },
        onSessions = ::watch,
    )

    /** Called by [MediaSessionListenerService]; only a new subscription is sure to work after this. */
    fun onListenerConnected(connected: Boolean) {
        listenerConnected = connected
        handler.post { _hasNotificationAccess.value = subscription.renew(isAccessExpected()) }
    }

    /** Re-checks notification access and (un)subscribes accordingly. Safe to call often. */
    fun refresh() {
        handler.post {
            _hasNotificationAccess.value = subscription.refresh(isAccessExpected())
            update()
        }
    }

    private fun isAccessExpected(): Boolean = listenerConnected ||
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    /** Spotify's own session (remote one preferred), for passing on play/pause. */
    fun spotifyController(): MediaController? {
        val spotify = controllers
        return spotify.firstOrNull {
            it.playbackInfo.playbackType == MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE
        } ?: spotify.firstOrNull()
    }

    private fun watch(list: List<MediaController>) {
        controllers.forEach { it.unregisterCallback(controllerCallback) }
        controllers = list.filter { SpotifyDetector.isSpotify(it.packageName) }
        controllers.forEach { it.registerCallback(controllerCallback, handler) }
        update()
    }

    private fun update() {
        _status.value = SpotifyDetector.evaluate(controllers.map { it.toSnapshot() })
    }

    private fun MediaController.toSnapshot(): MediaSessionSnapshot {
        val info = playbackInfo
        val remote = info.playbackType == MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE
        return MediaSessionSnapshot(
            packageName = packageName,
            isRemote = remote,
            playback = when (playbackState?.state) {
                PlaybackState.STATE_PLAYING -> PlaybackStatus.PLAYING
                PlaybackState.STATE_PAUSED -> PlaybackStatus.PAUSED
                PlaybackState.STATE_STOPPED, PlaybackState.STATE_NONE -> PlaybackStatus.STOPPED
                PlaybackState.STATE_BUFFERING, PlaybackState.STATE_CONNECTING -> PlaybackStatus.BUFFERING
                else -> PlaybackStatus.OTHER
            },
            metadata = metadata?.let {
                TrackMetadata(
                    title = it.getString(MediaMetadata.METADATA_KEY_TITLE),
                    artist = it.getString(MediaMetadata.METADATA_KEY_ARTIST),
                    album = it.getString(MediaMetadata.METADATA_KEY_ALBUM),
                )
            },
            remoteVolume = if (remote) info.currentVolume else null,
            remoteMaxVolume = if (remote) info.maxVolume else null,
        )
    }
}
