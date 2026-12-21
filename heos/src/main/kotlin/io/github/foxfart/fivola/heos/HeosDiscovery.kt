// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.heos

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException

/**
 * Finds HEOS devices with an SSDP M-SEARCH (spec 1.24, section 2).
 *
 * Responses to M-SEARCH are unicast to the sending socket, so no multicast receive
 * permission (Android: multicast lock) is needed.
 */
object HeosDiscovery {

    /** Search target from spec section 2; verified on real devices (docs/findings.md). */
    const val SEARCH_TARGET = "urn:schemas-denon-com:device:ACT-Denon:1"

    private const val SSDP_ADDRESS = "239.255.255.250"
    private const val SSDP_PORT = 1900

    fun searchRequest(searchTarget: String = SEARCH_TARGET, mxSeconds: Int = 2): ByteArray = buildString {
        append("M-SEARCH * HTTP/1.1\r\n")
        append("HOST: $SSDP_ADDRESS:$SSDP_PORT\r\n")
        append("MAN: \"ssdp:discover\"\r\n")
        append("MX: $mxSeconds\r\n")
        append("ST: $searchTarget\r\n")
        append("\r\n")
    }.toByteArray(Charsets.US_ASCII)

    /** True if [response] is an SSDP answer for [searchTarget]. */
    fun isMatchingResponse(response: String, searchTarget: String = SEARCH_TARGET): Boolean {
        val lines = response.lineSequence().map { it.trim() }
        val statusOk = response.startsWith("HTTP/1.1 200", ignoreCase = true)
        val st = lines.firstOrNull { it.startsWith("ST:", ignoreCase = true) }?.substringAfter(':')?.trim()
        return statusOk && st.equals(searchTarget, ignoreCase = true)
    }

    /**
     * Sends the search a few times and returns the IP addresses of all responders,
     * in order of their first answer.
     */
    suspend fun discover(timeoutMs: Int = 3_000, repeats: Int = 2): List<String> = withContext(Dispatchers.IO) {
        val found = LinkedHashSet<String>()
        DatagramSocket(InetSocketAddress(0)).use { socket ->
            val request = searchRequest()
            val target = InetAddress.getByName(SSDP_ADDRESS)
            repeat(repeats) { socket.send(DatagramPacket(request, request.size, target, SSDP_PORT)) }
            val deadline = System.currentTimeMillis() + timeoutMs
            val buffer = ByteArray(2048)
            while (true) {
                val remaining = deadline - System.currentTimeMillis()
                if (remaining <= 0) break
                socket.soTimeout = remaining.toInt()
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    break
                }
                val text = String(packet.data, 0, packet.length, Charsets.US_ASCII)
                if (isMatchingResponse(text)) packet.address.hostAddress?.let { found += it }
            }
        }
        found.toList()
    }
}
