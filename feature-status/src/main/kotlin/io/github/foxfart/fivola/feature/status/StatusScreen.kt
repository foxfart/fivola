// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.feature.status

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.foxfart.fivola.designsystem.FivolaIcon
import io.github.foxfart.fivola.designsystem.FivolaTheme
import io.github.foxfart.fivola.designsystem.FivolaWordmark
import io.github.foxfart.fivola.designsystem.IconBadge
import io.github.foxfart.fivola.designsystem.ManualHostDialog
import io.github.foxfart.fivola.designsystem.ValueSlider
import io.github.foxfart.fivola.designsystem.onContainerSliderColors
import io.github.foxfart.fivola.designsystem.R as DesignR

/** The start screen, connected to its ViewModel. */
@Composable
fun StatusRoute(
    viewModel: StatusViewModel,
    onOpenSettings: () -> Unit,
    onContinueSetup: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    StatusScreen(
        state = state,
        actions = StatusActions(
            onOpenSettings = onOpenSettings,
            onEnabledChanged = viewModel::onEnabledChanged,
            onStepChanged = viewModel::onStepChanged,
            onVolumeChanged = viewModel::onVolumeChanged,
            onContinueSetup = onContinueSetup,
            onOpenWifiSettings = { context.openWifiSettings() },
            onOpenAccessibilitySettings = { context.startSafely(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
            onSearchAgain = viewModel::onSearchAgain,
            isValidHost = viewModel::isValidHost,
            onManualHostEntered = viewModel::onManualHostEntered,
        ),
    )
}

/** Callbacks of the start screen, bundled to keep the composables readable. */
data class StatusActions(
    val onOpenSettings: () -> Unit = {},
    val onEnabledChanged: (Boolean) -> Unit = {},
    val onStepChanged: (Int) -> Unit = {},
    val onVolumeChanged: (Int) -> Unit = {},
    val onContinueSetup: () -> Unit = {},
    val onOpenWifiSettings: () -> Unit = {},
    val onOpenAccessibilitySettings: () -> Unit = {},
    val onSearchAgain: () -> Unit = {},
    val isValidHost: (String) -> Boolean = { true },
    val onManualHostEntered: (String) -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatusScreen(state: StatusUiState, actions: StatusActions) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { FivolaWordmark() },
                actions = {
                    IconButton(onClick = actions.onOpenSettings) {
                        FivolaIcon(DesignR.drawable.ic_settings, stringResource(R.string.status_open_settings))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            StatusCardView(state.card, actions)
            MainSwitchCard(state.enabled, actions.onEnabledChanged)
            StepChooser(state, actions.onStepChanged)
            Text(
                text = stringResource(R.string.status_footer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 8.dp),
            )
        }
    }
}

@Composable
private fun StatusCardView(card: StatusCard, actions: StatusActions) {
    val colors = MaterialTheme.colorScheme
    val (container, content) = when (card) {
        is StatusCard.Active -> colors.primaryContainer to colors.onPrimaryContainer
        is StatusCard.Ready -> colors.surfaceContainerHigh to colors.onSurface
        is StatusCard.Problem -> colors.errorContainer to colors.onErrorContainer
    }
    Card(
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (card) {
                is StatusCard.Active -> ActiveCard(card, actions.onVolumeChanged)
                is StatusCard.Ready -> ReadyCard(card)
                is StatusCard.Problem -> ProblemCard(card, actions)
            }
        }
    }
}

@Composable
private fun CardHeader(icon: Int, badgeContainer: Color, badgeContent: Color, label: String, labelColor: Color, line: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconBadge(icon, badgeContainer, badgeContent)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(label.uppercase(), style = MaterialTheme.typography.labelMedium, color = labelColor)
            if (line != null) Text(line, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun ActiveCard(card: StatusCard.Active, onVolumeChanged: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    CardHeader(
        icon = DesignR.drawable.ic_speaker,
        badgeContainer = colors.primary,
        badgeContent = colors.onPrimary,
        label = stringResource(R.string.status_label_active),
        labelColor = colors.onPrimaryContainer,
        line = stringResource(R.string.status_active_line),
    )
    Spacer(Modifier.size(8.dp))
    Text(card.targetName, style = MaterialTheme.typography.headlineSmall)
    Text(
        text = card.groupSize?.let { pluralStringResource(R.plurals.status_group_speakers, it, it) }
            ?: stringResource(R.string.status_single_speaker),
        style = MaterialTheme.typography.bodyMedium,
    )
    val volumeDescription = stringResource(R.string.status_volume_description, card.volume, card.maxVolume)
    Row(
        verticalAlignment = Alignment.Bottom,
        modifier = Modifier.semantics(mergeDescendants = true) { stateDescription = volumeDescription },
    ) {
        Text("${card.volume}", style = MaterialTheme.typography.displayLarge)
        Spacer(Modifier.width(4.dp))
        Text(
            stringResource(R.string.status_volume_of_max, card.maxVolume),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(bottom = 10.dp),
        )
    }
    if (card.title != null) {
        Text(
            text = if (card.artist != null) {
                stringResource(R.string.status_now_playing, card.title, card.artist)
            } else {
                card.title
            },
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    VolumeSlider(card, onVolumeChanged)
}

@Composable
private fun VolumeSlider(card: StatusCard.Active, onVolumeChanged: (Int) -> Unit) {
    val description = stringResource(R.string.status_volume_slider)
    var moved by remember { mutableStateOf(false) }
    ValueSlider(
        value = card.volume.toFloat(),
        onValueChange = {
            moved = true
            onVolumeChanged(it.toInt())
        },
        onValueChangeFinished = {
            // A speaker louder than the maximum already has the thumb at the right end, so a tap
            // there does not change the value; it still means "set the maximum".
            if (!moved && card.volume > card.maxVolume) onVolumeChanged(card.maxVolume)
            moved = false
        },
        valueRange = 0f..card.maxVolume.toFloat(),
        modifier = Modifier.semantics { contentDescription = description },
        colors = onContainerSliderColors(MaterialTheme.colorScheme.onPrimaryContainer),
    )
}

@Composable
private fun ReadyCard(card: StatusCard.Ready) {
    val colors = MaterialTheme.colorScheme
    val (title, text) = when (card.reason) {
        ReadyReason.WAITING_FOR_SPOTIFY -> R.string.status_waiting_title to R.string.status_waiting_text
        ReadyReason.PLAYS_ELSEWHERE -> R.string.status_elsewhere_title to R.string.status_elsewhere_text
        ReadyReason.PAUSED -> R.string.status_paused_title to R.string.status_paused_text
        ReadyReason.AMBIGUOUS -> R.string.status_ambiguous_title to R.string.status_ambiguous_text
        ReadyReason.OFF -> R.string.status_off_title to R.string.status_off_text
        ReadyReason.CONNECTING -> R.string.status_connecting_title to R.string.status_connecting_text
    }
    CardHeader(
        icon = DesignR.drawable.ic_music_note,
        badgeContainer = colors.secondaryContainer,
        badgeContent = colors.onSecondaryContainer,
        label = stringResource(if (card.reason == ReadyReason.OFF) R.string.status_label_off else R.string.status_label_ready),
        labelColor = colors.onSurfaceVariant,
        line = null,
    )
    Spacer(Modifier.size(4.dp))
    Text(stringResource(title), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(text), style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun ProblemCard(card: StatusCard.Problem, actions: StatusActions) {
    val colors = MaterialTheme.colorScheme
    var showHostDialog by rememberSaveable { mutableStateOf(false) }
    CardHeader(
        icon = DesignR.drawable.ic_error,
        badgeContainer = colors.error,
        badgeContent = colors.onError,
        label = stringResource(R.string.status_label_problem),
        labelColor = colors.onErrorContainer,
        line = null,
    )
    Spacer(Modifier.size(4.dp))
    val missing = card.missing?.let {
        stringResource(
            when (it) {
                MissingPermission.LOCAL_NETWORK -> R.string.status_missing_local_network
                MissingPermission.NOTIFICATION_ACCESS -> R.string.status_missing_notification_access
                MissingPermission.KEY_SERVICE -> R.string.status_missing_key_service
            },
        )
    }
    val title: String
    val text: String?
    when (card.kind) {
        ProblemKind.NO_WIFI -> {
            title = stringResource(R.string.status_no_wifi_title)
            text = stringResource(R.string.status_same_wifi_text)
        }
        ProblemKind.NO_SPEAKERS -> {
            title = stringResource(R.string.status_no_speakers_title)
            text = stringResource(R.string.status_same_wifi_text)
        }
        ProblemKind.SETUP_INCOMPLETE -> {
            title = stringResource(R.string.status_setup_incomplete_title)
            text = missing?.let { stringResource(R.string.status_setup_incomplete_text, it) }
        }
        ProblemKind.KEY_SERVICE_NOT_RUNNING -> {
            title = stringResource(R.string.status_key_service_title)
            text = stringResource(R.string.status_key_service_text)
        }
        ProblemKind.CONNECTION_LOST -> {
            title = stringResource(R.string.status_connection_lost_title)
            text = stringResource(R.string.status_connection_lost_text)
        }
        ProblemKind.SPEAKER_UNREACHABLE -> {
            title = stringResource(R.string.status_unreachable_title)
            text = stringResource(R.string.status_unreachable_text)
        }
    }
    Text(title, style = MaterialTheme.typography.titleLarge)
    if (text != null) Text(text, style = MaterialTheme.typography.bodyMedium)

    val action: Pair<Int, () -> Unit>? = when (card.kind) {
        ProblemKind.NO_WIFI -> R.string.status_action_wifi_settings to actions.onOpenWifiSettings
        ProblemKind.NO_SPEAKERS -> R.string.status_action_search_again to actions.onSearchAgain
        ProblemKind.SETUP_INCOMPLETE -> R.string.status_action_continue_setup to actions.onContinueSetup
        ProblemKind.KEY_SERVICE_NOT_RUNNING ->
            R.string.status_action_accessibility_settings to actions.onOpenAccessibilitySettings
        ProblemKind.CONNECTION_LOST, ProblemKind.SPEAKER_UNREACHABLE -> null
    }
    if (action != null) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            Button(
                onClick = action.second,
                colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
                modifier = Modifier.heightIn(min = 40.dp),
            ) {
                Text(stringResource(action.first))
            }
            if (card.kind == ProblemKind.NO_SPEAKERS) {
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { showHostDialog = true }) {
                    Text(stringResource(R.string.status_action_enter_ip), color = colors.onErrorContainer)
                }
            }
        }
    }
    if (showHostDialog) {
        ManualHostDialog(
            initial = "",
            isValid = actions.isValidHost,
            onSave = {
                actions.onManualHostEntered(it)
                showHostDialog = false
            },
            onDismiss = { showHostDialog = false },
        )
    }
}

@Composable
private fun MainSwitchCard(enabled: Boolean, onEnabledChanged: (Boolean) -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.status_switch_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.status_switch_text),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(16.dp))
            Switch(checked = enabled, onCheckedChange = onEnabledChanged)
        }
    }
}

@Composable
private fun StepChooser(state: StatusUiState, onStepChanged: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.status_step_label), style = MaterialTheme.typography.titleMedium)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val presets = StatusUiState.STEP_PRESETS
            presets.forEachIndexed { index, value ->
                SegmentedButton(
                    selected = state.selectedPreset == value,
                    onClick = { onStepChanged(value) },
                    shape = SegmentedButtonDefaults.itemShape(index, presets.size),
                    icon = {
                        if (state.selectedPreset == value) {
                            FivolaIcon(DesignR.drawable.ic_check, null, Modifier.size(18.dp))
                        }
                    },
                ) {
                    Text("$value")
                }
            }
        }
        Text(
            text = if (state.selectedPreset != null) {
                stringResource(R.string.status_step_helper)
            } else {
                stringResource(R.string.status_step_helper_other, state.step)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun Context.openWifiSettings() {
    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        Intent(Settings.Panel.ACTION_WIFI)
    } else {
        Intent(Settings.ACTION_WIFI_SETTINGS)
    }
    startSafely(intent)
}

private fun Context.startSafely(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // Some devices lack the screen; there is nothing better to offer.
    }
}

private val previewActive = StatusUiState(
    card = StatusCard.Active(
        targetName = "Living room + Kitchen",
        groupSize = 2,
        volume = 23,
        maxVolume = 60,
        title = "Song title",
        artist = "Artist",
    ),
    enabled = true,
    step = 1,
)

@Preview(name = "Active, light")
@Composable
private fun ActivePreview() = FivolaTheme(darkTheme = false, dynamicColor = false) {
    StatusScreen(previewActive, StatusActions())
}

@Preview(name = "Active, dark")
@Composable
private fun ActiveDarkPreview() = FivolaTheme(darkTheme = true, dynamicColor = false) {
    StatusScreen(previewActive, StatusActions())
}

@Preview(name = "Ready, light")
@Composable
private fun ReadyPreview() = FivolaTheme(darkTheme = false, dynamicColor = false) {
    StatusScreen(StatusUiState(StatusCard.Ready(ReadyReason.WAITING_FOR_SPOTIFY), enabled = true, step = 4), StatusActions())
}

@Preview(name = "Problem, dark")
@Composable
private fun ProblemDarkPreview() = FivolaTheme(darkTheme = true, dynamicColor = false) {
    StatusScreen(StatusUiState(StatusCard.Problem(ProblemKind.NO_SPEAKERS), enabled = true, step = 2), StatusActions())
}

@Preview(name = "Problem, light")
@Composable
private fun ProblemPreview() = FivolaTheme(darkTheme = false, dynamicColor = false) {
    StatusScreen(
        StatusUiState(StatusCard.Problem(ProblemKind.SETUP_INCOMPLETE, MissingPermission.KEY_SERVICE), enabled = true, step = 2),
        StatusActions(),
    )
}
