// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.foxfart.fivola.core.KeyLogEntry
import io.github.foxfart.fivola.heos.HeosClient
import io.github.foxfart.fivola.heos.HeosConnector
import io.github.foxfart.fivola.heos.HeosLineConnection
import io.github.foxfart.fivola.heos.HeosMessage
import io.github.foxfart.fivola.service.engine.EngineControl
import io.github.foxfart.fivola.service.engine.EngineState
import io.github.foxfart.fivola.service.settings.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One line of the HEOS console. */
data class ConsoleLine(val direction: Direction, val text: String) {
    enum class Direction { OUT, IN, INFO }
}

data class DeveloperUiState(
    val engine: EngineState,
    val keyLog: List<KeyLogEntry>,
    val consoleConnected: Boolean = false,
    val consoleBusy: Boolean = false,
    val console: List<ConsoleLine> = emptyList(),
)

/**
 * The developer screen: live engine internals, the key log and a raw HEOS console. The console
 * opens its own connection to the device the engine uses, so it never disturbs the engine.
 */
class DeveloperViewModel(
    private val engine: EngineControl,
    private val settings: SettingsStore,
    private val versionName: String,
) : ViewModel() {

    private data class Console(val connected: Boolean = false, val busy: Boolean = false, val lines: List<ConsoleLine> = emptyList())

    private val console = MutableStateFlow(Console())
    private var connection: HeosLineConnection? = null
    private var readerJob: Job? = null

    val uiState: StateFlow<DeveloperUiState> = combine(engine.state, engine.keyLog, console) { state, log, c ->
        DeveloperUiState(state, log, c.connected, c.busy, c.lines)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, DeveloperUiState(engine.state.value, engine.keyLog.value))

    /** The device the engine talks to, if any. */
    private fun currentHost(): String? = when (val c = engine.state.value.heosConnection) {
        is HeosClient.ConnectionState.Connected -> c.host
        is HeosClient.ConnectionState.Connecting -> c.host
        HeosClient.ConnectionState.Disconnected -> (engine.state.value.heosDevice as? HeosConnector.Status.Using)?.host
    }

    fun onConnectConsole() {
        val host = currentHost()
        if (host == null) {
            log(ConsoleLine.Direction.INFO, "no HEOS device known yet")
            return
        }
        if (connection != null) return
        console.update { it.copy(busy = true) }
        viewModelScope.launch {
            val conn = HeosLineConnection(host)
            try {
                conn.connect()
                connection = conn
                console.update { it.copy(connected = true, busy = false) }
                log(ConsoleLine.Direction.INFO, "connected to $host:${HeosLineConnection.DEFAULT_PORT}")
                readerJob = launch {
                    conn.lines().collect { line -> log(ConsoleLine.Direction.IN, describe(line)) }
                    log(ConsoleLine.Direction.INFO, "connection closed")
                    onDisconnectConsole()
                }
            } catch (e: CancellationException) {
                conn.close()
                throw e
            } catch (e: Exception) {
                conn.close()
                console.update { it.copy(busy = false) }
                log(ConsoleLine.Direction.INFO, "connect failed: ${e.message}")
            }
        }
    }

    fun onDisconnectConsole() {
        readerJob?.cancel()
        readerJob = null
        connection?.close()
        connection = null
        console.update { it.copy(connected = false, busy = false) }
    }

    /** Sends a raw command such as `heos://player/get_players`. */
    fun onSend(command: String) {
        val conn = connection ?: return
        val cmd = command.trim()
        if (cmd.isEmpty()) return
        viewModelScope.launch {
            log(ConsoleLine.Direction.OUT, cmd)
            try {
                conn.send(cmd)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log(ConsoleLine.Direction.INFO, "send failed: ${e.message}")
            }
        }
    }

    fun onClearConsole() = console.update { it.copy(lines = emptyList()) }

    fun onDeveloperModeOff() {
        viewModelScope.launch { settings.setDeveloperMode(false) }
    }

    /** Plain-text report for bug reports, without anything that identifies the user's home (see [Diagnostics]). */
    fun diagnostics(): String = Diagnostics.build(engine.state.value, engine.keyLog.value, versionName)

    override fun onCleared() = onDisconnectConsole()

    private fun describe(line: String): String {
        val msg = HeosMessage.parse(line) ?: return line
        val head = buildString {
            if (msg.isEvent) append("EVENT ")
            append(msg.command)
            msg.result?.let { append(" [").append(it).append(']') }
            if (!msg.message.isNullOrEmpty()) append(' ').append(msg.message)
        }
        return msg.payload?.let { "$head\n$it" } ?: head
    }

    private fun log(direction: ConsoleLine.Direction, text: String) {
        // A single answer can be very long; the console shows its beginning.
        val shown = if (text.length > MAX_CONSOLE_LINE_CHARS) text.take(MAX_CONSOLE_LINE_CHARS) + "…" else text
        console.update { it.copy(lines = (it.lines + ConsoleLine(direction, shown)).takeLast(MAX_CONSOLE_LINES)) }
    }

    private companion object {
        const val MAX_CONSOLE_LINES = 300
        const val MAX_CONSOLE_LINE_CHARS = 4_000
    }
}
