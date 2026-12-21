// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.engine

import io.github.foxfart.fivola.core.Decision
import io.github.foxfart.fivola.core.KeyLogEntry
import io.github.foxfart.fivola.core.SpotifyStatus
import io.github.foxfart.fivola.core.VolumeFeedback
import io.github.foxfart.fivola.heos.HeosClient
import io.github.foxfart.fivola.heos.HeosConnector
import io.github.foxfart.fivola.heos.HeosSystemState
import io.github.foxfart.fivola.service.settings.FivolaSettings
import kotlinx.coroutines.flow.StateFlow

/** Everything the UI shows about the engine, as one immutable snapshot. */
data class EngineState(
    /** What a volume key press would do right now. */
    val decision: Decision,
    val settings: FivolaSettings,
    val spotify: SpotifyStatus,
    val heosConnection: HeosClient.ConnectionState,
    /** Which device the connection uses, or what the search is doing. */
    val heosDevice: HeosConnector.Status,
    /** Live state of all HEOS speakers and groups. */
    val heos: HeosSystemState,
    /** Whether the phone is on Wi-Fi or Ethernet. */
    val onLocalNetwork: Boolean,
    /** The HEOS connection broke and has not come back for a while. */
    val connectionLost: Boolean,
    /** Sending a volume change failed; keys pass through until HEOS answers again. */
    val speakerUnreachable: Boolean,
    val permissions: Permissions,
    /** The most recent volume change FIVOLA made, if any. */
    val lastChange: VolumeFeedback.Changed?,
) {
    val heosSynced: Boolean get() = heos.synced
    val heosPlayerCount: Int get() = heos.players.size

    /** What FIVOLA has been allowed to do. Missing permissions mean the keys always pass through. */
    data class Permissions(
        /** Android 17 and newer ask for local network access; older versions allow it anyway. */
        val localNetworkRequired: Boolean = false,
        val localNetworkAccess: Boolean = true,
        val notificationAccess: Boolean = false,
        /** The volume key service is switched on in the accessibility settings. */
        val keyServiceEnabled: Boolean = false,
        /** The volume key service is actually running (Android bound it). */
        val keyServiceRunning: Boolean = false,
        /** FIVOLA may post notifications (needed only for problem messages). */
        val postNotifications: Boolean = false,
    ) {
        val localNetworkOk: Boolean get() = !localNetworkRequired || localNetworkAccess

        /** All permissions FIVOLA needs to work. Notifications are optional. */
        val complete: Boolean get() = localNetworkOk && notificationAccess && keyServiceEnabled
    }
}

/** Permissions as read from the system; notification access comes from the media session monitor. */
data class SystemPermissions(
    val localNetworkRequired: Boolean,
    val localNetworkAccess: Boolean,
    val keyServiceEnabled: Boolean,
    val postNotifications: Boolean,
)

/** The part of the engine the screens use. */
interface EngineControl {
    val state: StateFlow<EngineState>

    /** The last key presses with their decision, newest last. */
    val keyLog: StateFlow<List<KeyLogEntry>>

    /** Sets the volume of the current target directly (volume slider); never above the maximum. */
    fun setVolume(level: Int)

    /** Starts the search for HEOS speakers again. */
    fun searchAgain()
}
