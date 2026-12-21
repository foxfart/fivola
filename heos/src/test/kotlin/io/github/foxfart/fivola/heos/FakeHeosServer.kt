// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.heos

import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Minimal fake HEOS device for tests: a real TCP server on localhost that answers each
 * received command line with whatever [handler] returns, and can push events or drop clients.
 */
class FakeHeosServer(
    var handler: (command: String) -> List<String> = { emptyList() },
) : AutoCloseable {

    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    private val clients = CopyOnWriteArrayList<Socket>()
    val received = LinkedBlockingQueue<String>()
    val port: Int get() = server.localPort
    val host: String = "127.0.0.1"
    @Volatile var acceptedConnections = 0
        private set

    /** While true, new connections are accepted and closed at once. */
    @Volatile var hangsUp = false

    init {
        thread(isDaemon = true, name = "fake-heos-accept") {
            while (!server.isClosed) {
                val socket = try {
                    server.accept()
                } catch (_: Exception) {
                    break
                }
                acceptedConnections++
                if (hangsUp) {
                    socket.close()
                    continue
                }
                clients += socket
                thread(isDaemon = true, name = "fake-heos-client") { serve(socket) }
            }
        }
    }

    private fun serve(socket: Socket) {
        val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
        val out = socket.getOutputStream()
        try {
            while (true) {
                val line = reader.readLine() ?: break
                received += line
                handler(line).forEach { write(out, it) }
            }
        } catch (_: Exception) {
        } finally {
            clients -= socket
            socket.close()
        }
    }

    /** Sends [line] to every connected client (e.g. an event). */
    fun push(line: String) {
        // A client that went away is simply skipped.
        for (client in clients) {
            try {
                write(client.getOutputStream(), line)
            } catch (_: Exception) {
            }
        }
    }

    /** Closes all client connections; the server keeps accepting new ones. */
    fun dropClients() {
        for (client in clients) {
            try {
                client.close()
            } catch (_: Exception) {
            }
        }
    }

    fun nextReceived(timeoutMs: Long = 2_000): String? = received.poll(timeoutMs, TimeUnit.MILLISECONDS)

    override fun close() {
        server.close()
        dropClients()
    }

    private fun write(out: OutputStream, line: String) = synchronized(out) {
        out.write((line + "\r\n").toByteArray(Charsets.UTF_8))
        out.flush()
    }

    companion object {
        fun response(command: String, message: String = "", payload: String? = null, result: String = "success") =
            buildString {
                append("""{"heos":{"command":"$command","result":"$result","message":"$message"}""")
                if (payload != null) append(""","payload":$payload""")
                append('}')
            }

        fun event(command: String, message: String? = null) =
            if (message == null) """{"heos":{"command":"$command"}}"""
            else """{"heos":{"command":"$command","message":"$message"}}"""

        /** Splits `heos://group/cmd?a=1&b=2` into key and params. */
        fun parse(command: String): Pair<String, Map<String, String>> {
            val body = command.removePrefix("heos://")
            val key = body.substringBefore('?')
            val params = body.substringAfter('?', "").split('&').filter { it.isNotEmpty() }
                .associate { it.substringBefore('=') to it.substringAfter('=', "") }
            return key to params
        }
    }
}
