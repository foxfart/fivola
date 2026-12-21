// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.heos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DebugLogTest {

    private class Recording(override val enabled: Boolean) : DebugLog {
        val lines = mutableListOf<String>()
        override fun write(message: String) {
            lines += message
        }
    }

    @Test
    fun `builds and writes messages while switched on`() {
        val log = Recording(enabled = true)
        log.d { "heos: connected to 192.168.1.22" }
        assertEquals(listOf("heos: connected to 192.168.1.22"), log.lines)
    }

    @Test
    fun `does not even build messages while switched off`() {
        val log = Recording(enabled = false)
        var built = false
        log.d {
            built = true
            "never"
        }
        assertFalse(built)
        assertEquals(emptyList<String>(), log.lines)
    }
}
