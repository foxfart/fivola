// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service

import io.github.foxfart.fivola.service.engine.InterceptionEngine
import io.github.foxfart.fivola.service.media.SpotifySessionMonitor

/**
 * Implemented by the app's `Application`. Android creates services itself, so they cannot get
 * their dependencies through a constructor; they look them up through this interface instead,
 * and only in their Android entry points.
 */
interface EngineProvider {
    val engine: InterceptionEngine
    val spotifySessionMonitor: SpotifySessionMonitor

    /** Starts the engine and the system signals it follows (network, screen on). Idempotent. */
    fun startEngine()

    /** Re-reads permissions that can change outside the app (system settings). */
    fun refreshPermissions()

    /** Switches fine volume steps on or off (stored in the settings). */
    fun setMainSwitch(enabled: Boolean)
}
