// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProblemDetectorTest {

    private val working = EngineState.Permissions(
        localNetworkRequired = true,
        localNetworkAccess = true,
        notificationAccess = true,
        keyServiceEnabled = true,
        keyServiceRunning = true,
        postNotifications = true,
    )

    @Test
    fun `no problem while nothing changes`() {
        assertNull(ProblemDetector.detect(working, working))
    }

    @Test
    fun `key service stopping while still switched on is a problem`() {
        assertEquals(Problem.KEY_SERVICE_STOPPED, ProblemDetector.detect(working, working.copy(keyServiceRunning = false)))
    }

    @Test
    fun `revoked permissions are a problem`() {
        assertEquals(Problem.PERMISSION_REVOKED, ProblemDetector.detect(working, working.copy(notificationAccess = false)))
        assertEquals(Problem.PERMISSION_REVOKED, ProblemDetector.detect(working, working.copy(localNetworkAccess = false)))
        assertEquals(
            Problem.PERMISSION_REVOKED,
            ProblemDetector.detect(working, working.copy(keyServiceEnabled = false, keyServiceRunning = false)),
        )
    }

    @Test
    fun `permissions granted for the first time are no problem`() {
        val before = EngineState.Permissions()
        assertNull(ProblemDetector.detect(before, working))
    }

    @Test
    fun `local network access does not matter before Android 17`() {
        val old = working.copy(localNetworkRequired = false, localNetworkAccess = false)
        assertNull(ProblemDetector.detect(old, old.copy(localNetworkAccess = false)))
    }
}
