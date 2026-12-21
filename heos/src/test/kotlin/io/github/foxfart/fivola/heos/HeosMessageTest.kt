// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.heos

import kotlinx.serialization.json.JsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeosMessageTest {

    @Test
    fun parsesResponseWithPayload() {
        val line = """{"heos":{"command":"player/get_players","result":"success","message":""},"payload":[{"pid":1}]}"""
        val msg = HeosMessage.parse(line)!!
        assertEquals("player/get_players", msg.command)
        assertEquals("success", msg.result)
        assertTrue(msg.payload is JsonArray)
        assertFalse(msg.isEvent)
    }

    @Test
    fun parsesEventAndMessageParameters() {
        val line = """{"heos":{"command":"event/player_volume_changed","message":"pid=7&level=12&mute=off"}}"""
        val msg = HeosMessage.parse(line)!!
        assertTrue(msg.isEvent)
        assertNull(msg.result)
        assertEquals(mapOf("pid" to "7", "level" to "12", "mute" to "off"), msg.messageParameters())
    }

    @Test
    fun rejectsGarbage() {
        assertNull(HeosMessage.parse("not json"))
        assertNull(HeosMessage.parse("""{"foo":1}"""))
        assertNull(HeosMessage.parse("""[1,2]"""))
    }
}
