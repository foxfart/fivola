// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.heos

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Long-lived client for the HEOS CLI of one HEOS system (any device controls all; spec 2).
 *
 * - keeps one TCP connection and reconnects with exponential backoff; only a connection that lasted
 *   for [Config.healthyAfterMs] resets the waiting time, so a device that accepts connections and
 *   closes them at once is not tried again every second,
 * - matches responses to requests (by command and, where present, `pid`/`gid`),
 * - ignores the interim "command under process" answer (spec 3.2),
 * - publishes change events (spec 5) on [events],
 * - sends `system/heart_beat` periodically to notice dead connections.
 *
 * Requests never wait for a connection: without one they fail at once with
 * [HeosNotConnectedException], so callers can fall back immediately.
 * Registering for change events is the caller's job after each (re)connect
 * (see [connectionState]), as recommended by spec 2.1.1.
 */
class HeosClient(
    private val scope: CoroutineScope,
    private val config: Config = Config(),
    private val connectionFactory: (host: String, port: Int) -> HeosLineConnection =
        { host, port -> HeosLineConnection(host, port) },
    private val log: DebugLog = DebugLog.NONE,
) {
    data class Config(
        val port: Int = HeosLineConnection.DEFAULT_PORT,
        val requestTimeoutMs: Long = 5_000,
        val heartbeatIntervalMs: Long = 30_000,
        val initialBackoffMs: Long = 1_000,
        val maxBackoffMs: Long = 60_000,
        val healthyAfterMs: Long = 30_000,
    )

    sealed interface ConnectionState {
        data object Disconnected : ConnectionState

        /** [attempt] counts from 1, starting again after a connection that stayed healthy. */
        data class Connecting(val host: String, val attempt: Int) : ConnectionState
        data class Connected(val host: String) : ConnectionState
    }

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _events = MutableSharedFlow<HeosEvent>(
        extraBufferCapacity = 256,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val events: SharedFlow<HeosEvent> = _events.asSharedFlow()

    private class Pending(val command: HeosCommand, val result: CompletableDeferred<HeosMessage>)

    private val lock = Any()
    private val pending = HashMap<String, ArrayDeque<Pending>>()

    @Volatile
    private var connection: HeosLineConnection? = null
    private val wakeUp = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    private var loopJob: Job? = null

    /** True once a connection since the last [start] lasted for [Config.healthyAfterMs]. */
    @Volatile
    var wasHealthy: Boolean = false
        private set

    val isConnected: Boolean get() = _connectionState.value is ConnectionState.Connected

    /** Connects to [host] and keeps the connection alive until [stop]. Replaces an earlier host. */
    fun start(host: String) {
        val previous = loopJob
        loopJob = scope.launch {
            previous?.cancelAndJoin()
            connectionLoop(host)
        }
    }

    /**
     * Skips the current reconnect wait, e.g. when the screen turns on or Spotify starts playing
     * remotely, so the connection is back before the first key press. No effect while connected.
     */
    fun reconnectNow() {
        wakeUp.trySend(Unit)
    }

    suspend fun stop() {
        loopJob?.cancelAndJoin()
        loopJob = null
        _connectionState.value = ConnectionState.Disconnected
    }

    /** Sends [command] and returns its final response. */
    suspend fun request(command: HeosCommand): HeosMessage {
        val conn = connection ?: throw HeosNotConnectedException()
        val entry = Pending(command, CompletableDeferred())
        val key = HeosCommand.normalizeKey(command.key)
        synchronized(lock) { pending.getOrPut(key) { ArrayDeque() }.addLast(entry) }
        try {
            try {
                conn.send(command.toLine())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw HeosNotConnectedException(e)
            }
            val response = try {
                withTimeout(config.requestTimeoutMs) { entry.result.await() }
            } catch (e: TimeoutCancellationException) {
                throw HeosTimeoutException(command)
            }
            if (response.result == "fail") {
                val p = response.messageParameters()
                throw HeosCommandException(command, p["eid"]?.toIntOrNull(), p["text"])
            }
            return response
        } finally {
            synchronized(lock) { pending[key]?.remove(entry) }
        }
    }

    // --- typed commands -------------------------------------------------------------------

    suspend fun registerForChangeEvents(enable: Boolean) {
        request(HeosCommand.registerForChangeEvents(enable))
    }

    suspend fun heartBeat() {
        request(HeosCommand.heartBeat())
    }

    suspend fun getPlayers(): List<HeosPlayer> = HeosParsers.players(request(HeosCommand.getPlayers()).payload)

    suspend fun getGroups(): List<HeosGroup> = HeosParsers.groups(request(HeosCommand.getGroups()).payload)

    suspend fun getPlayState(pid: Int): HeosPlayState =
        HeosPlayState.parse(request(HeosCommand.getPlayState(pid)).messageParameters()["state"])

    suspend fun getNowPlaying(pid: Int): HeosNowPlaying? =
        HeosParsers.nowPlaying(pid, request(HeosCommand.getNowPlayingMedia(pid)).payload)

    suspend fun getPlayerVolume(pid: Int): Int = level(request(HeosCommand.getPlayerVolume(pid)))

    suspend fun setPlayerVolume(pid: Int, level: Int) {
        request(HeosCommand.setPlayerVolume(pid, level))
    }

    suspend fun getGroupVolume(gid: Int): Int = level(request(HeosCommand.getGroupVolume(gid)))

    suspend fun setGroupVolume(gid: Int, level: Int) {
        request(HeosCommand.setGroupVolume(gid, level))
    }

    /**
     * Sets the volume of a player and waits until the system confirms the change with
     * `player_volume_changed` (spec 5.9). Real devices send that event right after the response,
     * also when the level did not change and also to the connection that sent the command
     * (docs/findings.md). A response without the event within [echoTimeoutMs] means the player
     * did not take the command, e.g. because it lost power; that throws [HeosNoEchoException].
     * Needs a registration for change events (see [registerForChangeEvents]).
     */
    suspend fun setPlayerVolumeConfirmed(pid: Int, level: Int, echoTimeoutMs: Long) =
        confirmed(HeosCommand.setPlayerVolume(pid, level), echoTimeoutMs) {
            it is HeosEvent.PlayerVolumeChanged && it.pid == pid
        }

    /**
     * Like [setPlayerVolumeConfirmed] for a group: waits for `group_volume_changed` (spec 5.12), or
     * for `player_volume_changed` of the leader, whose pid is the gid.
     */
    suspend fun setGroupVolumeConfirmed(gid: Int, level: Int, echoTimeoutMs: Long) =
        confirmed(HeosCommand.setGroupVolume(gid, level), echoTimeoutMs) {
            (it is HeosEvent.GroupVolumeChanged && it.gid == gid) || (it is HeosEvent.PlayerVolumeChanged && it.pid == gid)
        }

    private suspend fun confirmed(command: HeosCommand, echoTimeoutMs: Long, isEcho: (HeosEvent) -> Boolean) {
        coroutineScope {
            // Listen before sending: the event can arrive together with the response.
            val echo = async(start = CoroutineStart.UNDISPATCHED) { events.first(isEcho) }
            request(command)
            if (withTimeoutOrNull(echoTimeoutMs) { echo.await() } == null) {
                echo.cancel()
                throw HeosNoEchoException(command)
            }
        }
    }

    private fun level(response: HeosMessage): Int =
        HeosParsers.level(response.messageParameters())
            ?: throw HeosProtocolException("No volume level in the answer to ${HeosParsers.limited(response.command)}")

    // --- connection handling --------------------------------------------------------------

    private suspend fun connectionLoop(host: String) {
        wasHealthy = false
        var backoff = config.initialBackoffMs
        var attempt = 0
        while (true) {
            attempt++
            _connectionState.value = ConnectionState.Connecting(host, attempt)
            log.d { "heos: connecting to $host (attempt $attempt)" }
            val conn = connectionFactory(host, config.port)
            try {
                conn.connect()
                connection = conn
                _connectionState.value = ConnectionState.Connected(host)
                log.d { "heos: connected to $host" }
                coroutineScope {
                    // Blocking socket reads ignore coroutine cancellation; closing the socket ends them.
                    // Started undispatched, so it also runs when stop() comes right after connecting.
                    val closer = launch(start = CoroutineStart.UNDISPATCHED) {
                        try {
                            awaitCancellation()
                        } finally {
                            conn.close()
                        }
                    }
                    val heartbeat = launch { heartbeatLoop(conn) }
                    val health = launch {
                        delay(config.healthyAfterMs)
                        wasHealthy = true
                        backoff = config.initialBackoffMs
                        attempt = 0
                    }
                    conn.lines().collect { handleLine(it) }
                    health.cancel()
                    heartbeat.cancel()
                    closer.cancel()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // connect or read failed; reconnect below
                log.d { "heos: connection to $host failed: ${e.javaClass.simpleName} ${e.message.orEmpty()}" }
            } finally {
                connection = null
                conn.close()
                failAllPending()
                // Drop a wake-up that arrived while connected, before Disconnected becomes visible:
                // a reconnectNow() from someone who has already seen Disconnected must not be lost.
                wakeUp.tryReceive()
                _connectionState.value = ConnectionState.Disconnected
            }
            log.d { "heos: disconnected from $host, next attempt in at most $backoff ms" }
            val woken = kotlinx.coroutines.withTimeoutOrNull(backoff) { wakeUp.receive() } != null
            backoff = if (woken) config.initialBackoffMs else (backoff * 2).coerceAtMost(config.maxBackoffMs)
        }
    }

    private suspend fun heartbeatLoop(conn: HeosLineConnection) {
        while (true) {
            delay(config.heartbeatIntervalMs)
            try {
                heartBeat()
            } catch (_: HeosCommandException) {
                // device answered: connection is alive
            } catch (_: HeosException) {
                conn.close() // ends the read loop, which triggers a reconnect
                return
            }
        }
    }

    private fun handleLine(line: String) {
        val message = HeosMessage.parse(line) ?: return
        if (message.isEvent) {
            HeosEvent.from(message)?.let { _events.tryEmit(it) }
            return
        }
        if (message.isUnderProcess) return
        val key = HeosCommand.normalizeKey(message.command)
        val params = message.messageParameters()
        val match = synchronized(lock) {
            val queue = pending[key] ?: return
            val entry = queue.firstOrNull { matches(it.command, params) } ?: return
            queue.remove(entry)
            entry
        }
        match.result.complete(message)
    }

    /** A response belongs to a request if the ids it echoes (`pid`, `gid`) match the request's. */
    private fun matches(command: HeosCommand, responseParams: Map<String, String>): Boolean {
        val requestParams = command.params.toMap()
        return ID_KEYS.all { id ->
            val sent = requestParams[id] ?: return@all true
            val echoed = responseParams[id] ?: return@all true
            sent == echoed
        }
    }

    private fun failAllPending() {
        val all = synchronized(lock) {
            val list = pending.values.flatten()
            pending.clear()
            list
        }
        all.forEach { it.result.completeExceptionally(HeosNotConnectedException()) }
    }

    private companion object {
        val ID_KEYS = listOf("pid", "gid")
    }
}

sealed class HeosException(message: String, cause: Throwable? = null) : Exception(message, cause)

class HeosNotConnectedException(cause: Throwable? = null) : HeosException("Not connected to HEOS", cause)

class HeosTimeoutException(command: HeosCommand) : HeosException("No response to $command")

/** The device answered with `result=fail`; [errorId] as in spec 6.2. */
class HeosCommandException(command: HeosCommand, val errorId: Int?, val errorText: String?) :
    HeosException("$command failed: eid=$errorId $errorText")

class HeosProtocolException(message: String) : HeosException(message)

/** The device answered a volume command, but no volume event followed: the speaker did not take it. */
class HeosNoEchoException(command: HeosCommand) : HeosException("No volume event after $command")
