// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.heos

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HeosParsersTest {

    private val max = HeosParsers.MAX_TEXT_CHARS

    @Test
    fun `cuts long names and titles`() {
        val long = "x".repeat(10_000)
        val player = HeosParsers.players(Json.parseToJsonElement("""[{"pid":1,"name":"$long"}]""")).single()
        val playing = HeosParsers.nowPlaying(1, Json.parseToJsonElement("""{"song":"$long","artist":"$long"}"""))

        assertEquals(max, player.name.length)
        assertEquals(max, playing?.song?.length)
        assertEquals(max, playing?.artist?.length)
    }

    @Test
    fun `does not cut an emoji in half`() {
        val text = "x".repeat(max - 1) + "\uD83C\uDFB5"
        assertEquals("x".repeat(max - 1), HeosParsers.limited(text))
    }

    @Test
    fun `reads only a limited number of players and groups`() {
        val players = (1..5_000).joinToString(",", "[", "]") { """{"pid":$it,"name":"P$it"}""" }
        val groups = (1..5_000).joinToString(",", "[", "]") { """{"gid":$it,"name":"G$it","players":$PLAYER}""" }

        assertEquals(HeosParsers.MAX_ENTRIES, HeosParsers.players(Json.parseToJsonElement(players)).size)
        assertEquals(HeosParsers.MAX_ENTRIES, HeosParsers.groups(Json.parseToJsonElement(groups)).size)
    }

    @Test
    fun `keeps only player addresses of the local network`() {
        fun ip(reported: String) =
            HeosParsers.players(Json.parseToJsonElement("""[{"pid":1,"name":"P","ip":"$reported"}]""")).single().ip

        assertEquals("192.168.1.20", ip("192.168.1.20"))
        assertNull(ip("8.8.8.8"))
        assertNull(ip("example.com"))
        assertNull(ip("127.0.0.1"))
    }

    @Test
    fun `limits the volume to the HEOS range`() {
        assertEquals(HeosVolume(100, null), HeosParsers.volume(mapOf("level" to "2000000000")))
        assertEquals(HeosVolume(0, true), HeosParsers.volume(mapOf("level" to "-3", "mute" to "on")))
        assertNull(HeosParsers.volume(mapOf("level" to "loud")))
    }

    private companion object {
        const val PLAYER = """[{"pid":1,"name":"P","role":"leader"}]"""
    }
}
