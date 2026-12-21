// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.media

/**
 * Keeps FIVOLA subscribed to the system's list of active media sessions.
 *
 * Android ends the subscription by itself when the user takes notification access away, and does not
 * bring it back when access is granted again. A subscription made earlier therefore says nothing
 * once the listener service was connected or disconnected: [renew] replaces it in any case.
 *
 * Not thread-safe; call it from one thread only.
 */
internal class ActiveSessionsSubscription<T>(
    private val source: Source<T>,
    private val onSessions: (List<T>) -> Unit,
) {

    /** The system's side of the subscription. */
    interface Source<T> {
        /**
         * Subscribes to changes and returns the sessions that are active now.
         *
         * @throws SecurityException without notification access
         */
        fun subscribe(): List<T>

        /** Ends the subscription. Does nothing if there is none. */
        fun unsubscribe()
    }

    private var subscribed = false

    /**
     * Subscribes if [accessExpected] and not done yet, or unsubscribes without access.
     * Returns whether the sessions can be read.
     */
    fun refresh(accessExpected: Boolean): Boolean = when {
        accessExpected && subscribed -> true
        accessExpected || subscribed -> renew(accessExpected)
        else -> false
    }

    /**
     * Drops the current subscription and, if [accessExpected], subscribes again.
     * Returns whether the sessions can be read: the system has the last word, as the stored setting
     * behind [accessExpected] can be out of date.
     */
    fun renew(accessExpected: Boolean): Boolean {
        source.unsubscribe()
        subscribed = false
        var sessions = emptyList<T>()
        if (accessExpected) {
            try {
                sessions = source.subscribe()
                subscribed = true
            } catch (_: SecurityException) {
                // Access can end between subscribing and reading the list; leave nothing half done.
                source.unsubscribe()
            }
        }
        onSessions(sessions)
        return subscribed
    }
}
