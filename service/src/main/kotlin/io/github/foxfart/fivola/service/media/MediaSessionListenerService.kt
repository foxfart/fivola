// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.media

import android.service.notification.NotificationListenerService
import io.github.foxfart.fivola.service.EngineProvider

/**
 * Exists only so the user can grant notification access, which Android requires for reading
 * the list of active media sessions (MediaSessionManager.getActiveSessions).
 * FIVOLA does not read, store or react to notifications themselves.
 */
class MediaSessionListenerService : NotificationListenerService() {

    private val monitor get() = (application as EngineProvider).spotifySessionMonitor

    override fun onListenerConnected() = monitor.onListenerConnected(true)

    override fun onListenerDisconnected() = monitor.onListenerConnected(false)
}
