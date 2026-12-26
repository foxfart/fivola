// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.feature.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.foxfart.fivola.designsystem.BackTopBar
import io.github.foxfart.fivola.designsystem.FivolaTheme
import io.github.foxfart.fivola.designsystem.ListRow
import io.github.foxfart.fivola.designsystem.ManualHostDialog
import io.github.foxfart.fivola.designsystem.SectionHeader
import io.github.foxfart.fivola.designsystem.ValueSlider
import io.github.foxfart.fivola.service.settings.FivolaSettings
import io.github.foxfart.fivola.service.settings.HintColors
import io.github.foxfart.fivola.service.settings.ThemeMode
import io.github.foxfart.fivola.service.system.LOCAL_NETWORK_PERMISSION

/** The settings screen, connected to its ViewModel. */
@Composable
fun SettingsRoute(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenDeveloper: () -> Unit,
    onRunSetup: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val localNetworkLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // Android stops asking after two refusals; then only the app settings can grant it.
        if (!granted) context.startSafely(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()))
    }
    SettingsScreen(
        state = state,
        actions = SettingsActions(
            onBack = onBack,
            onStepChanged = viewModel::onStepChanged,
            onMaxLevelChanged = viewModel::onMaxLevelChanged,
            onSpeakerMaximumChanged = viewModel::onSpeakerMaximumChanged,
            onOnScreenHintChanged = viewModel::onOnScreenHintChanged,
            onHintColorsChanged = viewModel::onHintColorsChanged,
            onVibrationChanged = viewModel::onVibrationChanged,
            onScreenOffSessionChanged = viewModel::onScreenOffSessionChanged,
            onThemeModeChanged = viewModel::onThemeModeChanged,
            onRepeatChanged = viewModel::onRepeatChanged,
            isValidHost = viewModel::isValidHost,
            onManualHostEntered = viewModel::onManualHostEntered,
            onUseAutomaticSearch = viewModel::onUseAutomaticSearch,
            onOpenLanguageSettings = { context.openAppLanguageSettings() },
            onGrantLocalNetwork = { localNetworkLauncher.launch(LOCAL_NETWORK_PERMISSION) },
            onGrantNotificationAccess = { context.startSafely(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
            onGrantKeyService = { context.startSafely(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
            onRunSetup = onRunSetup,
            onOpenAbout = onOpenAbout,
            onOpenDeveloper = onOpenDeveloper,
        ),
    )
}

data class SettingsActions(
    val onBack: () -> Unit = {},
    val onStepChanged: (Int) -> Unit = {},
    val onMaxLevelChanged: (Int) -> Unit = {},
    val onSpeakerMaximumChanged: (SpeakerMaximum, Int?) -> Unit = { _, _ -> },
    val onOnScreenHintChanged: (Boolean) -> Unit = {},
    val onHintColorsChanged: (HintColors) -> Unit = {},
    val onVibrationChanged: (Boolean) -> Unit = {},
    val onScreenOffSessionChanged: (Boolean) -> Unit = {},
    val onThemeModeChanged: (ThemeMode) -> Unit = {},
    val onRepeatChanged: (Long, Long) -> Unit = { _, _ -> },
    val isValidHost: (String) -> Boolean = { true },
    val onManualHostEntered: (String) -> Unit = {},
    val onUseAutomaticSearch: () -> Unit = {},
    val onOpenLanguageSettings: () -> Unit = {},
    val onGrantLocalNetwork: () -> Unit = {},
    val onGrantNotificationAccess: () -> Unit = {},
    val onGrantKeyService: () -> Unit = {},
    val onRunSetup: () -> Unit = {},
    val onOpenAbout: () -> Unit = {},
    val onOpenDeveloper: () -> Unit = {},
)

@Composable
fun SettingsScreen(state: SettingsUiState, actions: SettingsActions) {
    var showSpeakersDialog by rememberSaveable { mutableStateOf(false) }
    var showHostDialog by rememberSaveable { mutableStateOf(false) }
    var showHintColorsDialog by rememberSaveable { mutableStateOf(false) }
    var showThemeDialog by rememberSaveable { mutableStateOf(false) }
    var showRepeatDialog by rememberSaveable { mutableStateOf(false) }
    Scaffold(topBar = { BackTopBar(stringResource(R.string.settings_title), actions.onBack) }) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            SectionHeader(stringResource(R.string.settings_section_volume))
            SliderSetting(
                title = stringResource(R.string.settings_step),
                value = state.step,
                range = FivolaSettings.STEP_RANGE,
                helper = stringResource(R.string.settings_step_helper),
                onChange = actions.onStepChanged,
            )
            SliderSetting(
                title = stringResource(R.string.settings_max),
                value = state.maxLevel,
                range = FivolaSettings.MAX_LEVEL_RANGE,
                helper = stringResource(R.string.settings_max_helper),
                onChange = actions.onMaxLevelChanged,
            )
            ClickableSetting(
                stringResource(R.string.settings_speaker_max),
                speakerMaximumsLabel(state.speakers),
            ) { showSpeakersDialog = true }

            SectionHeader(stringResource(R.string.settings_section_feedback))
            SwitchSetting(
                stringResource(R.string.settings_hint),
                stringResource(R.string.settings_hint_text),
                state.onScreenHint,
                actions.onOnScreenHintChanged,
            )
            ClickableSetting(
                stringResource(R.string.settings_hint_colors),
                hintColorsLabel(state.hintColors),
            ) { showHintColorsDialog = true }
            SwitchSetting(
                stringResource(R.string.settings_vibration),
                stringResource(R.string.settings_vibration_text),
                state.vibration,
                actions.onVibrationChanged,
            )

            SectionHeader(stringResource(R.string.settings_section_screen_off))
            SwitchSetting(
                stringResource(R.string.settings_screen_off),
                stringResource(R.string.settings_screen_off_text),
                state.screenOffSession,
                actions.onScreenOffSessionChanged,
            )

            SectionHeader(stringResource(R.string.settings_section_heos))
            HeosConnectionRow(state.heos)
            ClickableSetting(
                stringResource(R.string.settings_enter_ip),
                stringResource(R.string.settings_enter_ip_text),
            ) { showHostDialog = true }
            if (state.manualHost != null) {
                ClickableSetting(
                    stringResource(R.string.settings_search_automatically),
                    stringResource(R.string.settings_manual_host_in_use, state.manualHost),
                    actions.onUseAutomaticSearch,
                )
            }

            SectionHeader(stringResource(R.string.settings_section_advanced))
            ClickableSetting(
                stringResource(R.string.settings_repeat),
                stringResource(R.string.settings_repeat_text, state.repeatIntervalMs.toInt(), state.repeatDelayMs.toInt()),
            ) { showRepeatDialog = true }

            SectionHeader(stringResource(R.string.settings_section_appearance))
            ClickableSetting(
                stringResource(R.string.settings_theme),
                themeModeLabel(state.themeMode),
            ) { showThemeDialog = true }

            SectionHeader(stringResource(R.string.settings_section_language))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ClickableSetting(
                    stringResource(R.string.settings_language),
                    languageName(LocalConfiguration.current.locales[0]),
                    actions.onOpenLanguageSettings,
                )
            } else {
                ListRow(title = stringResource(R.string.settings_language), text = stringResource(R.string.settings_language_system))
            }

            SectionHeader(stringResource(R.string.settings_section_permissions))
            if (state.localNetworkRequired) {
                PermissionRow(stringResource(R.string.settings_permission_network), state.localNetworkGranted, actions.onGrantLocalNetwork)
            }
            PermissionRow(
                stringResource(R.string.settings_permission_notifications),
                state.notificationAccessGranted,
                actions.onGrantNotificationAccess,
            )
            PermissionRow(stringResource(R.string.settings_permission_keys), state.keyServiceGranted, actions.onGrantKeyService)
            ClickableSetting(stringResource(R.string.settings_run_setup), null, actions.onRunSetup)

            SectionHeader(stringResource(R.string.settings_section_about))
            ClickableSetting(
                stringResource(R.string.settings_about, state.versionName),
                stringResource(R.string.settings_about_text),
                actions.onOpenAbout,
            )
            if (state.developerMode) {
                ClickableSetting(stringResource(R.string.settings_developer), stringResource(R.string.settings_developer_text), actions.onOpenDeveloper)
            }
        }
    }
    if (showSpeakersDialog) {
        SpeakerMaximumsDialog(
            speakers = state.speakers,
            commonMaximum = state.maxLevel,
            onChange = actions.onSpeakerMaximumChanged,
            onDismiss = { showSpeakersDialog = false },
        )
    }
    if (showHostDialog) {
        ManualHostDialog(
            initial = state.manualHost.orEmpty(),
            isValid = actions.isValidHost,
            onSave = {
                actions.onManualHostEntered(it)
                showHostDialog = false
            },
            onDismiss = { showHostDialog = false },
        )
    }
    if (showHintColorsDialog) {
        ChoiceDialog(
            title = stringResource(R.string.settings_hint_colors),
            choices = HintColors.entries,
            selected = state.hintColors,
            label = { hintColorsLabel(it) },
            onSelect = {
                actions.onHintColorsChanged(it)
                showHintColorsDialog = false
            },
            onDismiss = { showHintColorsDialog = false },
        )
    }
    if (showThemeDialog) {
        ChoiceDialog(
            title = stringResource(R.string.settings_theme),
            choices = ThemeMode.entries,
            selected = state.themeMode,
            label = { themeModeLabel(it) },
            onSelect = {
                actions.onThemeModeChanged(it)
                showThemeDialog = false
            },
            onDismiss = { showThemeDialog = false },
        )
    }
    if (showRepeatDialog) {
        RepeatDialog(
            delayMs = state.repeatDelayMs,
            intervalMs = state.repeatIntervalMs,
            onSave = { delay, interval ->
                actions.onRepeatChanged(delay, interval)
                showRepeatDialog = false
            },
            onDismiss = { showRepeatDialog = false },
        )
    }
}

@Composable
private fun SliderSetting(title: String, value: Int, range: IntRange, helper: String, onChange: (Int) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text("$value", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        }
        ValueSlider(
            value = value.toFloat(),
            onValueChange = { onChange(it.toInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            // Snap to whole numbers on short ranges; long ranges are fine-grained enough anyway.
            steps = if (range.last - range.first <= MAX_SNAPPING_RANGE) range.last - range.first - 1 else 0,
            modifier = Modifier.semantics { contentDescription = title },
        )
        Text(helper, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SwitchSetting(title: String, text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListRow(
        title = title,
        text = text,
        trailing = { Switch(checked = checked, onCheckedChange = null) },
        modifier = Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
    )
}

@Composable
private fun ClickableSetting(title: String, text: String?, onClick: () -> Unit) {
    ListRow(title = title, text = text, modifier = Modifier.clickable(onClick = onClick))
}

@Composable
private fun PermissionRow(title: String, granted: Boolean, onGrant: () -> Unit) {
    ListRow(
        title = title,
        trailing = {
            if (granted) {
                Text(stringResource(R.string.settings_granted), color = MaterialTheme.colorScheme.primary)
            } else {
                FilledTonalButton(onClick = onGrant) { Text(stringResource(R.string.settings_grant)) }
            }
        },
    )
}

@Composable
private fun HeosConnectionRow(info: HeosConnectionInfo) {
    val (title, text) = when (info) {
        is HeosConnectionInfo.Connected -> {
            val speakers = pluralStringResource(R.plurals.settings_speakers, info.speakers, info.speakers)
            stringResource(R.string.settings_connected_to, info.deviceName ?: info.host) to stringResource(
                if (info.manual) R.string.settings_connected_manual else R.string.settings_connected_auto,
                info.host,
                speakers,
            )
        }
        HeosConnectionInfo.Searching -> stringResource(R.string.settings_searching) to null
        HeosConnectionInfo.NothingFound ->
            stringResource(R.string.settings_nothing_found) to stringResource(R.string.settings_nothing_found_text)
        is HeosConnectionInfo.NotConnected -> stringResource(R.string.settings_not_connected) to
            stringResource(R.string.settings_not_connected_text)
    }
    ListRow(title = title, text = text)
}

@Composable
private fun themeModeLabel(mode: ThemeMode): String = stringResource(
    when (mode) {
        ThemeMode.LIGHT -> R.string.settings_theme_light
        ThemeMode.DARK -> R.string.settings_theme_dark
        ThemeMode.SYSTEM -> R.string.settings_theme_system
    },
)

@Composable
private fun hintColorsLabel(colors: HintColors): String = stringResource(
    when (colors) {
        HintColors.CONTRAST -> R.string.settings_hint_colors_contrast
        HintColors.SYSTEM -> R.string.settings_hint_colors_system
        HintColors.LIGHT -> R.string.settings_theme_light
        HintColors.DARK -> R.string.settings_theme_dark
    },
)

/** The speakers with their own maximum, or a note that there are none. */
@Composable
private fun speakerMaximumsLabel(speakers: List<SpeakerMaximum>): String {
    val own = speakers.mapNotNull { s ->
        s.maxLevel?.let { stringResource(R.string.settings_speaker_max_entry, s.name, it) }
    }
    return if (own.isEmpty()) stringResource(R.string.settings_speaker_max_none) else own.joinToString()
}

/** One switch per speaker, with a slider while it is on. Changes apply at once, so there is no save button. */
@Composable
private fun SpeakerMaximumsDialog(
    speakers: List<SpeakerMaximum>,
    commonMaximum: Int,
    onChange: (SpeakerMaximum, Int?) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_speaker_max)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.settings_speaker_max_text), style = MaterialTheme.typography.bodyMedium)
                if (speakers.isEmpty()) {
                    Text(
                        stringResource(R.string.settings_speaker_max_no_speakers),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                speakers.forEach { speaker ->
                    SpeakerMaximumRow(speaker, commonMaximum) { onChange(speaker, it) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.settings_done)) } },
    )
}

@Composable
private fun SpeakerMaximumRow(speaker: SpeakerMaximum, commonMaximum: Int, onChange: (Int?) -> Unit) {
    val own = speaker.maxLevel != null
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .toggleable(value = own, role = Role.Switch) { on -> onChange(if (on) commonMaximum else null) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(speaker.name, style = MaterialTheme.typography.bodyLarge)
                Text(
                    if (speaker.maxLevel != null) {
                        stringResource(R.string.settings_speaker_max_own, speaker.maxLevel)
                    } else {
                        stringResource(R.string.settings_speaker_max_common, commonMaximum)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = own, onCheckedChange = null)
        }
        if (speaker.maxLevel != null) {
            val range = FivolaSettings.MAX_LEVEL_RANGE
            val description = stringResource(R.string.settings_speaker_max_slider, speaker.name)
            ValueSlider(
                value = speaker.maxLevel.toFloat(),
                onValueChange = { onChange(it.toInt()) },
                valueRange = range.first.toFloat()..range.last.toFloat(),
                modifier = Modifier.semantics { contentDescription = description },
            )
        }
    }
}

/** Choice of one of a few values. A tap applies the choice at once, so there is no save button. */
@Composable
private fun <T> ChoiceDialog(
    title: String,
    choices: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.selectableGroup()) {
                choices.forEach { choice ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(
                                selected = choice == selected,
                                role = Role.RadioButton,
                                onClick = { onSelect(choice) },
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        RadioButton(selected = choice == selected, onClick = null)
                        Text(label(choice), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.settings_cancel)) } },
    )
}

@Composable
private fun RepeatDialog(delayMs: Long, intervalMs: Long, onSave: (Long, Long) -> Unit, onDismiss: () -> Unit) {
    var delay by rememberSaveable { mutableFloatStateOf(delayMs.toFloat()) }
    var interval by rememberSaveable { mutableFloatStateOf(intervalMs.toFloat()) }
    val delayRange = FivolaSettings.REPEAT_DELAY_RANGE_MS
    val intervalRange = FivolaSettings.REPEAT_INTERVAL_RANGE_MS
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_repeat)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val delayLabel = stringResource(R.string.settings_repeat_delay, delay.toInt())
                Text(delayLabel)
                ValueSlider(
                    value = delay,
                    onValueChange = { delay = (it / 50).toInt() * 50f },
                    valueRange = delayRange.first.toFloat()..delayRange.last.toFloat(),
                    modifier = Modifier.semantics { contentDescription = delayLabel },
                )
                val intervalLabel = stringResource(R.string.settings_repeat_interval, interval.toInt())
                Text(intervalLabel)
                ValueSlider(
                    value = interval,
                    onValueChange = { interval = (it / 10).toInt() * 10f },
                    valueRange = intervalRange.first.toFloat()..intervalRange.last.toFloat(),
                    modifier = Modifier.semantics { contentDescription = intervalLabel },
                )
                TextButton(onClick = {
                    delay = DEFAULT_REPEAT_DELAY_MS
                    interval = DEFAULT_REPEAT_INTERVAL_MS
                }) { Text(stringResource(R.string.settings_repeat_reset)) }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(delay.toLong(), interval.toLong()) }) { Text(stringResource(R.string.settings_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.settings_cancel)) } },
    )
}

private const val MAX_SNAPPING_RANGE = 20
private const val DEFAULT_REPEAT_DELAY_MS = 400f
private const val DEFAULT_REPEAT_INTERVAL_MS = 120f

private fun Context.openAppLanguageSettings() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        startSafely(Intent(Settings.ACTION_APP_LOCALE_SETTINGS, "package:$packageName".toUri()))
    }
}

internal fun Context.startSafely(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // No such settings screen on this device.
    }
}

private val previewState = SettingsUiState(
    step = 2,
    maxLevel = 25,
    speakers = listOf(
        SpeakerMaximum(1, "Kitchen", null),
        SpeakerMaximum(2, "Living room", 40),
    ),
    onScreenHint = true,
    hintColors = HintColors.CONTRAST,
    vibration = false,
    screenOffSession = true,
    themeMode = ThemeMode.SYSTEM,
    repeatDelayMs = 400,
    repeatIntervalMs = 120,
    heos = HeosConnectionInfo.Connected("192.168.1.20", "Living room", manual = false, speakers = 4),
    manualHost = null,
    localNetworkRequired = true,
    localNetworkGranted = true,
    notificationAccessGranted = true,
    keyServiceGranted = false,
    developerMode = true,
    versionName = "0.1.0",
)

@Preview(name = "Settings, light", heightDp = 1800)
@Composable
private fun SettingsPreview() = FivolaTheme(darkTheme = false, dynamicColor = false) {
    SettingsScreen(previewState, SettingsActions())
}

@Preview(name = "Settings, dark", heightDp = 1800)
@Composable
private fun SettingsDarkPreview() = FivolaTheme(darkTheme = true, dynamicColor = false) {
    SettingsScreen(previewState, SettingsActions())
}

@Preview(name = "Maximum per speaker, light")
@Composable
private fun SpeakerMaximumsPreview() = FivolaTheme(darkTheme = false, dynamicColor = false) {
    SpeakerMaximumsDialog(previewState.speakers, previewState.maxLevel, onChange = { _, _ -> }, onDismiss = {})
}

@Preview(name = "Maximum per speaker, dark")
@Composable
private fun SpeakerMaximumsDarkPreview() = FivolaTheme(darkTheme = true, dynamicColor = false) {
    SpeakerMaximumsDialog(previewState.speakers, previewState.maxLevel, onChange = { _, _ -> }, onDismiss = {})
}

@Preview(name = "Theme choice, light")
@Composable
private fun ThemeDialogPreview() = FivolaTheme(darkTheme = false, dynamicColor = false) {
    ChoiceDialog("App theme", ThemeMode.entries, ThemeMode.SYSTEM, { themeModeLabel(it) }, onSelect = {}, onDismiss = {})
}

@Preview(name = "Hint colours choice, dark")
@Composable
private fun HintColorsDialogDarkPreview() = FivolaTheme(darkTheme = true, dynamicColor = false) {
    ChoiceDialog("Hint", HintColors.entries, HintColors.DARK, { hintColorsLabel(it) }, onSelect = {}, onDismiss = {})
}
