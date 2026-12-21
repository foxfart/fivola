// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.heos

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeosDiscoveryTest {

    @Test
    fun requestContainsSpecSearchTarget() {
        val request = String(HeosDiscovery.searchRequest(), Charsets.US_ASCII)
        assertTrue(request.startsWith("M-SEARCH * HTTP/1.1\r\n"))
        assertTrue(request.contains("ST: urn:schemas-denon-com:device:ACT-Denon:1\r\n"))
        assertTrue(request.endsWith("\r\n\r\n"))
    }

    @Test
    fun acceptsOnlyMatchingResponses() {
        val ok = "HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=180\r\nST: urn:schemas-denon-com:device:ACT-Denon:1\r\n" +
            "LOCATION: http://192.168.1.22:60006/upnp/desc/aios_device/aios_device.xml\r\n\r\n"
        val other = ok.replace("ACT-Denon:1", "AiosDevice:1")
        assertTrue(HeosDiscovery.isMatchingResponse(ok))
        assertFalse(HeosDiscovery.isMatchingResponse(other))
        assertFalse(HeosDiscovery.isMatchingResponse("NOTIFY * HTTP/1.1\r\nNT: urn:schemas-denon-com:device:ACT-Denon:1\r\n"))
    }
}
