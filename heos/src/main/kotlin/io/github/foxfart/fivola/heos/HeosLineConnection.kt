// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.heos

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.Closeable
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.Reader
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Raw, line-based TCP connection to the HEOS CLI of one device.
 *
 * Used directly for manual experiments (the desktop heos-cli tool) and as the transport of
 * [HeosClient]. It does no request/response matching and no reconnecting; that is the job of
 * [HeosClient].
 *
 * Protocol facts (port, line terminator, command format) are defined in the official
 * "HEOS CLI Protocol Specification" by Denon/Marantz (Sound United). See docs/findings.md
 * for the version this code was checked against.
 */
class HeosLineConnection(
    private val host: String,
    private val port: Int = DEFAULT_PORT,
    private val connectTimeoutMs: Int = 3_000,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val maxLineChars: Int = MAX_LINE_CHARS,
) : Closeable {

    private var socket: Socket? = null
    private var output: OutputStream? = null
    private val writeLock = Mutex()

    val isConnected: Boolean
        get() = socket?.let { it.isConnected && !it.isClosed } == true

    suspend fun connect() = withContext(ioDispatcher) {
        check(socket == null) { "Already connected" }
        val s = Socket()
        try {
            s.connect(InetSocketAddress(host, port), connectTimeoutMs)
            s.tcpNoDelay = true
        } catch (e: Exception) {
            s.close()
            throw e
        }
        socket = s
        output = s.getOutputStream()
    }

    /** Sends one command line, e.g. `heos://system/heart_beat`. The terminator is added here. */
    suspend fun send(command: String) = withContext(ioDispatcher) {
        val out = checkNotNull(output) { "Not connected" }
        writeLock.withLock {
            out.write((command.trimEnd() + LINE_TERMINATOR).toByteArray(Charsets.UTF_8))
            out.flush()
        }
    }

    /**
     * Every line received from the device (responses and events), in arrival order.
     * Collect it once; the flow completes when the connection is closed by either side.
     *
     * Any device in the network can answer the search for speakers, so what arrives here is not
     * trusted: a line longer than [maxLineChars] ends the flow like a closed connection, and only
     * a few lines wait for a slow collector. The sender then has to wait, too.
     */
    fun lines(): Flow<String> = flow {
        val s = checkNotNull(socket) { "Not connected" }
        val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
        while (true) {
            val line = try {
                reader.readLineUpTo(maxLineChars)
            } catch (_: IOException) {
                null
            } ?: break
            if (line.isNotBlank()) emit(line)
        }
    }.buffer(WAITING_LINES).flowOn(ioDispatcher)

    /** Like [BufferedReader.readLine], but throws when a line is longer than [maxChars]. */
    private fun Reader.readLineUpTo(maxChars: Int): String? {
        val line = StringBuilder()
        while (true) {
            val c = read()
            when {
                c < 0 -> return line.toString().ifEmpty { null }
                // A line ends with CR LF; the empty line between the two is skipped by the caller.
                c == '\n'.code || c == '\r'.code -> return line.toString()
                line.length >= maxChars -> throw IOException("Line longer than $maxChars characters")
                else -> line.append(c.toChar())
            }
        }
    }

    override fun close() {
        socket?.close()
        socket = null
        output = null
    }

    companion object {
        /** HEOS CLI TCP port, per the official specification. */
        const val DEFAULT_PORT = 1255
        const val LINE_TERMINATOR = "\r\n"

        /** Far more than any real answer; the player list of a large system has a few thousand. */
        const val MAX_LINE_CHARS = 1 shl 20

        private const val WAITING_LINES = 4

        /**
         * True if a device accepts a TCP connection on [port] within [timeoutMs]. Every powered
         * HEOS device listens on the CLI port, so this tells quickly whether one speaker is still
         * there, while the rest of the system may report it for minutes after it lost power
         * (docs/findings.md). The connection is closed right away.
         */
        suspend fun isReachable(
            host: String,
            port: Int = DEFAULT_PORT,
            timeoutMs: Int = 700,
            ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        ): Boolean = withContext(ioDispatcher) {
            try {
                Socket().use { it.connect(InetSocketAddress(host, port), timeoutMs) }
                true
            } catch (_: IOException) {
                false
            }
        }
    }
}
