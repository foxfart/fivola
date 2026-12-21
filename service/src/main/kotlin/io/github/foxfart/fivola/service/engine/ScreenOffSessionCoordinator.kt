// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.engine

import io.github.foxfart.fivola.core.Decision
import io.github.foxfart.fivola.core.SpotifyStatus
import io.github.foxfart.fivola.core.TrackMetadata
import io.github.foxfart.fivola.service.settings.FivolaSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** The remote-volume media session as the coordinator sees it. */
interface RemoteVolumeSessionControl {
    /** Opens the session if needed and shows [level] and the current track. */
    fun activate(level: Int, metadata: TrackMetadata?)

    /** Moves the session back to the top of the system's media session ranking. */
    fun reassert()

    fun release()
}

/**
 * With the screen off, Android sends the volume keys to the top playing media session instead of
 * to accessibility services. While the keys are intercepted and the setting is on, this keeps
 * FIVOLA's own remote-volume session open, so the keys reach FIVOLA with the screen off too.
 *
 * The session exists only while the volume key service runs and no permission is missing. Without
 * the key service nothing consumes the keys while the screen is on: Android would send them to this
 * session and show its own volume dialog for it, next to the one for Spotify's session. That
 * happens after a force stop, which also switches the accessibility service off.
 *
 * Android ranks the session that most recently started playing highest. After Spotify changed
 * its own state (track change, pause), the session is moved back to the top after
 * [reassertDelayMs], when Spotify has finished updating its session.
 *
 * @param settings the stored settings; nothing is opened before they were read.
 */
class ScreenOffSessionCoordinator(
    private val scope: CoroutineScope,
    private val decision: Flow<Decision>,
    private val settings: Flow<FivolaSettings>,
    private val spotify: Flow<SpotifyStatus>,
    private val permissions: Flow<EngineState.Permissions>,
    private val session: RemoteVolumeSessionControl,
    private val reassertDelayMs: Long = DEFAULT_REASSERT_DELAY_MS,
) {
    private var job: Job? = null

    /** Starts following the state; safe to call more than once. */
    fun launch() {
        if (job != null) return
        job = scope.launch {
            var active = false
            var lastSpotify: SpotifyStatus? = null
            val allowed = combine(settings, permissions) { s, p -> s.screenOffSession && p.complete && p.keyServiceRunning }
                .distinctUntilChanged()
            combine(decision, allowed, spotify, ::Triple)
                .collectLatest { (d, allowed, status) ->
                    if (allowed && d is Decision.Intercept) {
                        val wasActive = active
                        session.activate(d.currentVolume ?: 0, (status as? SpotifyStatus.Remote)?.metadata)
                        active = true
                        val spotifyChanged = status != lastSpotify
                        lastSpotify = status
                        if (wasActive && spotifyChanged) {
                            delay(reassertDelayMs)
                            session.reassert()
                        }
                    } else {
                        lastSpotify = null
                        if (active) {
                            session.release()
                            active = false
                        }
                    }
                }
        }
    }

    companion object {
        const val DEFAULT_REASSERT_DELAY_MS = 300L
    }
}
