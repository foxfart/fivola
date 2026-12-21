// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActiveSessionsSubscriptionTest {

    private val system = FakeSystem()
    private var seen: List<String>? = null
    private val subscription = ActiveSessionsSubscription(system) { seen = it }

    @Test
    fun `reports the active sessions once subscribed`() {
        assertTrue(subscription.refresh(accessExpected = true))

        assertEquals(listOf("spotify"), seen)
        assertTrue(system.subscribed)
    }

    @Test
    fun `refreshing again keeps the subscription`() {
        subscription.refresh(accessExpected = true)

        assertTrue(subscription.refresh(accessExpected = true))

        assertEquals(1, system.subscriptions)
    }

    @Test
    fun `sees the sessions again after access was switched off and on`() {
        subscription.refresh(accessExpected = true)
        system.revokeAccess()
        // The stored setting still lists FIVOLA when the service is disconnected.
        assertFalse(subscription.renew(accessExpected = true))
        assertEquals(emptyList<String>(), seen)

        system.access = true
        assertTrue(subscription.renew(accessExpected = true))

        assertEquals(listOf("spotify"), seen)
        assertTrue(system.subscribed)
    }

    @Test
    fun `subscribes again on connect even if the disconnect was never reported`() {
        subscription.refresh(accessExpected = true)
        system.revokeAccess()
        system.access = true

        assertTrue(subscription.renew(accessExpected = true))

        assertEquals(listOf("spotify"), seen)
        assertTrue(system.subscribed)
    }

    @Test
    fun `tries again after the system refused the subscription`() {
        system.access = false
        assertFalse(subscription.refresh(accessExpected = true))

        system.access = true
        assertTrue(subscription.refresh(accessExpected = true))

        assertEquals(listOf("spotify"), seen)
    }

    @Test
    fun `leaves no subscription behind when access ends while subscribing`() {
        system.failWhileReading = true

        assertFalse(subscription.refresh(accessExpected = true))

        assertFalse(system.subscribed)
        assertEquals(emptyList<String>(), seen)
    }

    @Test
    fun `unsubscribes and reports no sessions without access`() {
        subscription.refresh(accessExpected = true)

        assertFalse(subscription.refresh(accessExpected = false))

        assertFalse(system.subscribed)
        assertEquals(emptyList<String>(), seen)
    }

    /** Behaves like Android: a second subscription is ignored, losing access drops the current one. */
    private class FakeSystem : ActiveSessionsSubscription.Source<String> {
        var access = true
        var failWhileReading = false
        var subscribed = false
        var subscriptions = 0

        /** The app's side of the subscription, which outlives the system's. */
        private var registered = false

        fun revokeAccess() {
            access = false
            subscribed = false
        }

        override fun subscribe(): List<String> {
            if (!access) throw SecurityException("no notification access")
            if (!registered) {
                registered = true
                subscribed = true
                subscriptions++
            }
            if (failWhileReading) throw SecurityException("access ended")
            return listOf("spotify")
        }

        override fun unsubscribe() {
            registered = false
            subscribed = false
        }
    }
}
