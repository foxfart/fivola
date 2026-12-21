// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.engine

/** Problems worth a one-time notification, because FIVOLA stopped working without the user noticing. */
enum class Problem {
    /** The volume key service stopped although it is still switched on. */
    KEY_SERVICE_STOPPED,

    /** A permission FIVOLA needs was taken away. */
    PERMISSION_REVOKED,
}

/** Compares two permission snapshots and tells which problem appeared, if any. */
object ProblemDetector {

    fun detect(before: EngineState.Permissions, after: EngineState.Permissions): Problem? = when {
        revoked(before.localNetworkOk, after.localNetworkOk) ||
            revoked(before.notificationAccess, after.notificationAccess) ||
            revoked(before.keyServiceEnabled, after.keyServiceEnabled) -> Problem.PERMISSION_REVOKED
        before.keyServiceRunning && !after.keyServiceRunning && after.keyServiceEnabled -> Problem.KEY_SERVICE_STOPPED
        else -> null
    }

    private fun revoked(before: Boolean, after: Boolean) = before && !after
}
