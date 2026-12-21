// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.heos

/**
 * Developer log shared by all modules. The Android app writes it to logcat in debug builds;
 * in release builds, tests and the desktop tool it is switched off and costs nothing.
 *
 * It lives in this module because it is the one every other module depends on.
 * Messages may name speakers, groups and addresses on the local network, but never anything
 * personal beyond that.
 */
interface DebugLog {
    /** False when messages are dropped; callers then skip building them. */
    val enabled: Boolean

    fun write(message: String)

    companion object {
        /** Drops everything. */
        val NONE: DebugLog = object : DebugLog {
            override val enabled = false
            override fun write(message: String) = Unit
        }
    }
}

/** Writes the message built by [message], but only builds it when the log is switched on. */
inline fun DebugLog.d(message: () -> String) {
    if (enabled) write(message())
}
