// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.feature.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.foxfart.fivola.designsystem.BackTopBar
import io.github.foxfart.fivola.designsystem.SectionHeader

/**
 * The developer screen. Technical on purpose: it shows the engine's internals as plain text for
 * testing with real speakers and for bug reports.
 */
@Composable
fun DeveloperRoute(viewModel: DeveloperViewModel, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var command by rememberSaveable { mutableStateOf("heos://player/get_players") }
    val copied = stringResource(R.string.developer_copied)

    Scaffold(topBar = { BackTopBar(stringResource(R.string.developer_title), onBack) }) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    context.copyToClipboard(viewModel.diagnostics())
                    Toast.makeText(context, copied, Toast.LENGTH_SHORT).show()
                }) { Text(stringResource(R.string.developer_copy)) }
                OutlinedButton(onClick = {
                    viewModel.onDeveloperModeOff()
                    onBack()
                }) { Text(stringResource(R.string.developer_turn_off)) }
            }

            SectionHeader(stringResource(R.string.developer_decision))
            Mono(Diagnostics.describe(state.engine.decision))

            SectionHeader(stringResource(R.string.developer_spotify))
            Mono(Diagnostics.describe(state.engine.spotify))

            SectionHeader(stringResource(R.string.developer_heos))
            Mono(
                buildString {
                    appendLine("connection: ${state.engine.heosConnection}")
                    appendLine("device: ${state.engine.heosDevice}")
                    appendLine("synced: ${state.engine.heos.synced}")
                    state.engine.heos.players.values.sortedBy { it.player.name }.forEach { p ->
                        appendLine("${p.player.name.trim()} (${p.player.pid}) ${p.playState} volume ${p.volume} sid ${p.nowPlaying?.sid}")
                    }
                    state.engine.heos.groups.values.forEach { g ->
                        appendLine("group ${g.name} (${g.gid}) volume ${state.engine.heos.groupVolumes[g.gid]}")
                    }
                }.trim(),
            )

            SectionHeader(stringResource(R.string.developer_key_log))
            Mono(
                state.keyLog.reversed().joinToString("\n") { e ->
                    "${e.timeMs % 100_000} ${e.direction} ${Diagnostics.describe(e.decision)} -> ${e.level}"
                }.ifEmpty { "-" },
            )

            SectionHeader(stringResource(R.string.developer_console))
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.consoleConnected) {
                        OutlinedButton(onClick = viewModel::onDisconnectConsole) {
                            Text(stringResource(R.string.developer_disconnect))
                        }
                    } else {
                        Button(onClick = viewModel::onConnectConsole, enabled = !state.consoleBusy) {
                            Text(stringResource(R.string.developer_connect))
                        }
                    }
                    TextButton(onClick = viewModel::onClearConsole) { Text(stringResource(R.string.developer_clear)) }
                }
                OutlinedTextField(
                    value = command,
                    onValueChange = { command = it },
                    label = { Text(stringResource(R.string.developer_command)) },
                    singleLine = true,
                    enabled = state.consoleConnected,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { viewModel.onSend(command) }),
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(onClick = { viewModel.onSend(command) }, enabled = state.consoleConnected) {
                    Text(stringResource(R.string.developer_send))
                }
            }
            Mono(
                state.console.joinToString("\n") { line ->
                    val prefix = when (line.direction) {
                        ConsoleLine.Direction.OUT -> "> "
                        ConsoleLine.Direction.IN -> "< "
                        ConsoleLine.Direction.INFO -> "# "
                    }
                    prefix + line.text
                }.ifEmpty { "-" },
            )
        }
    }
}

@Composable
private fun Mono(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
        modifier = Modifier.padding(horizontal = 16.dp),
    )
}

private fun Context.copyToClipboard(text: String) {
    getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("FIVOLA diagnostics", text))
}
