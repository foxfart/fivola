// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualHostTest {

    @Test
    fun `accepts addresses of the local network`() {
        assertTrue(ManualHost.isValid("192.168.1.20"))
        assertTrue(ManualHost.isValid("10.0.0.1"))
    }

    @Test
    fun `rejects public addresses, host names and typing errors`() {
        listOf("", "8.8.8.8", "255.255.255.255", "speaker.local", "192.168.1", "192.168.1.256", " 192.168.1.1")
            .forEach { assertFalse(it, ManualHost.isValid(it)) }
    }
}
