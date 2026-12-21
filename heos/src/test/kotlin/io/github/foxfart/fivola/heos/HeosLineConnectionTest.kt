// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.heos

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class HeosLineConnectionTest {

    /** All lines a connection with a limit of 10 characters reads when the device sends [text] and hangs up. */
    private fun read(text: String): List<String> = runBlocking {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            thread(isDaemon = true) {
                server.accept().use { it.getOutputStream().write(text.toByteArray(Charsets.UTF_8)) }
            }
            HeosLineConnection("127.0.0.1", server.localPort, maxLineChars = 10).use { connection ->
                connection.connect()
                withTimeout(5_000) { connection.lines().toList() }
            }
        }
    }

    @Test
    fun `splits lines at CR LF and at LF and skips empty ones`() {
        assertEquals(listOf("one", "zwölf", "three"), read("one\r\nzwölf\n\r\nthree\r\n"))
    }

    @Test
    fun `reads an unfinished last line`() {
        assertEquals(listOf("one", "two"), read("one\r\ntwo"))
    }

    @Test
    fun `accepts a line of exactly the maximum length`() {
        assertEquals(listOf("0123456789", "next"), read("0123456789\r\nnext\r\n"))
    }

    @Test
    fun `stops at a line that is too long`() {
        assertEquals(listOf("one"), read("one\r\n0123456789a\r\nnext\r\n"))
    }
}
