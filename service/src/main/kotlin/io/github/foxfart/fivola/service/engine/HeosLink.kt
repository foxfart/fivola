// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.engine

import io.github.foxfart.fivola.core.VolumeTarget
import io.github.foxfart.fivola.heos.DebugLog
import io.github.foxfart.fivola.heos.HeosClient
import io.github.foxfart.fivola.heos.HeosConnector
import io.github.foxfart.fivola.heos.HeosException
import io.github.foxfart.fivola.heos.HeosLineConnection
import io.github.foxfart.fivola.heos.HeosStateRepository
import io.github.foxfart.fivola.heos.HeosSystemState
import io.github.foxfart.fivola.heos.d
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** What the engine needs from the HEOS side. Lets tests replace the network with a fake. */
interface HeosLink {
    val connection: StateFlow<HeosClient.ConnectionState>

    /** Which device the connection uses, or what the search is doing. */
    val device: StateFlow<HeosConnector.Status>

    /** Live state of players, groups and volumes. */
    val system: StateFlow<HeosSystemState>

    /** Starts following the HEOS state; call once. */
    fun startStateSync()

    /** Finds a device (or uses [manualHost] when set) and keeps the connection up. */
    fun connect(manualHost: Flow<String?>)

    suspend fun disconnect()

    /** Skips the current reconnect wait; no effect while connected. */
    fun reconnectNow()

    /**
     * Sets the volume of [target]. Returns once the system confirmed the change; throws a
     * [HeosException] if the command failed or the speaker did not take it.
     */
    suspend fun setVolume(target: VolumeTarget, level: Int)

    /**
     * Whether the speaker behind [target] (the leader of a group) accepts connections right now,
     * or null when its address is unknown.
     */
    suspend fun isReachable(target: VolumeTarget): Boolean?
}

/** [HeosLink] over a real [HeosClient], [HeosConnector] and [HeosStateRepository]. */
class DefaultHeosLink(
    scope: CoroutineScope,
    private val log: DebugLog = DebugLog.NONE,
    private val echoTimeoutMs: Long = DEFAULT_ECHO_TIMEOUT_MS,
) : HeosLink {
    private val client = HeosClient(scope, log = log)
    private val connector = HeosConnector(client, scope, log = log)
    private val repository = HeosStateRepository(client, scope)

    override val connection: StateFlow<HeosClient.ConnectionState> = client.connectionState
    override val device: StateFlow<HeosConnector.Status> = connector.status
    override val system: StateFlow<HeosSystemState> = repository.state

    override fun startStateSync() = repository.start()

    override fun connect(manualHost: Flow<String?>) = connector.start(manualHost)

    override suspend fun disconnect() = connector.stop()

    override fun reconnectNow() = client.reconnectNow()

    override suspend fun setVolume(target: VolumeTarget, level: Int) {
        log.d { "heos: set volume of ${target.name} to $level" }
        try {
            when (target) {
                is VolumeTarget.Player -> client.setPlayerVolumeConfirmed(target.pid, level, echoTimeoutMs)
                is VolumeTarget.Group -> client.setGroupVolumeConfirmed(target.gid, level, echoTimeoutMs)
            }
        } catch (e: HeosException) {
            log.d { "heos: setting the volume of ${target.name} failed: ${e.message}" }
            throw e
        }
    }

    override suspend fun isReachable(target: VolumeTarget): Boolean? {
        val system = repository.state.value
        val pid = when (target) {
            is VolumeTarget.Player -> target.pid
            is VolumeTarget.Group -> system.groups[target.gid]?.leaderPid ?: target.gid
        }
        val ip = system.players[pid]?.player?.ip
        if (ip == null) {
            log.d { "heos: address of ${target.name} unknown, cannot check it" }
            return null
        }
        return HeosLineConnection.isReachable(ip).also { reachable ->
            log.d { "heos: ${target.name} at $ip ${if (reachable) "is reachable" else "is not reachable"}" }
        }
    }

    companion object {
        /** Real devices confirm a volume change within a few milliseconds (docs/findings.md). */
        const val DEFAULT_ECHO_TIMEOUT_MS = 1_000L
    }
}
