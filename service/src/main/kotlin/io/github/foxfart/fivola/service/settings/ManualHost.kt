// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.settings

import io.github.foxfart.fivola.heos.LocalAddress

/** Rules for a manually entered HEOS address. */
object ManualHost {

    /** True for an IPv4 address of a local network, such as `192.168.1.20`; see [LocalAddress]. */
    fun isValid(text: String): Boolean = LocalAddress.isPrivateIpv4(text)
}
