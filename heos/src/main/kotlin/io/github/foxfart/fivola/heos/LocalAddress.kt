// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.heos

/**
 * Decides which addresses FIVOLA connects to: only those of the local network. Every address
 * passes this check, whether a device reported it, the search found it or the user typed it.
 */
object LocalAddress {

    /**
     * True for a plain IPv4 address such as `192.168.1.20` (four numbers 0..255, no leading zeros)
     * from a range that is never used on the internet: 10.0.0.0/8, 172.16.0.0/12 and
     * 192.168.0.0/16 (RFC 1918), or 169.254.0.0/16 (link-local, RFC 3927).
     *
     * Host names are refused, so checking or using an address never causes a DNS request.
     */
    fun isPrivateIpv4(text: String): Boolean {
        val parts = text.split('.')
        if (parts.size != 4) return false
        val numbers = parts.map { number(it) ?: return false }
        val (first, second) = numbers
        return when (first) {
            10 -> true
            172 -> second in 16..31
            192 -> second == 168
            169 -> second == 254
            else -> false
        }
    }

    private fun number(part: String): Int? {
        // Not Char.isDigit: that also accepts digits of other scripts.
        if (part.length !in 1..3 || part.any { it !in '0'..'9' }) return null
        if (part.length > 1 && part.startsWith('0')) return null
        return part.toInt().takeIf { it <= 255 }
    }
}
