// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.heos

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalAddressTest {

    @Test
    fun `accepts private and link-local IPv4 addresses`() {
        listOf(
            "10.0.0.1", "10.255.255.255", "172.16.0.1", "172.31.255.254",
            "192.168.0.1", "192.168.1.20", "169.254.10.20",
        ).forEach { assertTrue(it, LocalAddress.isPrivateIpv4(it)) }
    }

    @Test
    fun `rejects addresses outside the local network`() {
        listOf(
            "8.8.8.8", "9.255.255.255", "11.0.0.1", "172.15.0.1", "172.32.0.1", "192.167.1.1", "192.169.1.1",
            "169.253.1.1", "127.0.0.1", "0.0.0.0", "224.0.0.1", "239.255.255.250", "255.255.255.255",
        ).forEach { assertFalse(it, LocalAddress.isPrivateIpv4(it)) }
    }

    @Test
    fun `rejects host names and everything that is no plain IPv4 address`() {
        listOf(
            "", " ", "localhost", "example.com", "10.0.0.1.example.com", "speaker.local", "192.168.1", "192.168.1.1.1",
            "192.168.1.256", "192.168.01.1", "192.168.1.-1", "192.168.1.+1", "192.168.1.", " 192.168.1.1", "192.168.1.1 ",
            "192.168.1.1:80", "192.168.1.1\n", "0xC0.168.1.1", "3232235777", "::1", "fe80::1", "::ffff:192.168.1.1",
            // Arabic digits: Kotlin would read them as numbers, the network code as a host name.
            "192.168.1.\u0661",
        ).forEach { assertFalse(it, LocalAddress.isPrivateIpv4(it)) }
    }
}
