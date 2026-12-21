// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.feature.onboarding

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.foxfart.fivola.core.VolumeTarget
import io.github.foxfart.fivola.core.VolumeFeedback
import io.github.foxfart.fivola.designsystem.CheckLine
import io.github.foxfart.fivola.designsystem.FivolaIcon
import io.github.foxfart.fivola.designsystem.FivolaTheme
import io.github.foxfart.fivola.designsystem.FivolaWordmark
import io.github.foxfart.fivola.designsystem.IconBadge
import io.github.foxfart.fivola.designsystem.ManualHostDialog
import io.github.foxfart.fivola.designsystem.NeverLine
import io.github.foxfart.fivola.service.keys.VolumeKeyService
import io.github.foxfart.fivola.service.media.MediaSessionListenerService
import io.github.foxfart.fivola.service.system.LOCAL_NETWORK_PERMISSION
import io.github.foxfart.fivola.designsystem.R as DesignR

/** The setup flow, connected to its ViewModel. */
@Composable
fun OnboardingRoute(viewModel: OnboardingViewModel, onFinished: () -> Unit, onExit: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(state.finished) { if (state.finished) onFinished() }
    LifecycleResumeEffect(Unit) {
        viewModel.onResumed()
        onPauseOrDispose { }
    }
    BackHandler { if (!viewModel.onBack()) onExit() }

    val activity = LocalActivity.current
    fun rationale() = activity?.shouldShowRequestPermissionRationale(LOCAL_NETWORK_PERMISSION) == true
    var rationaleBefore by remember { mutableStateOf(false) }
    val localNetworkLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        viewModel.onLocalNetworkResult(granted, rationaleBefore, rationale())
    }
    val notificationsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.onPostNotificationsResult()
    }

    fun openSettings(intent: Intent, fallback: Intent? = null) {
        viewModel.onOpenedSystemSettings()
        context.startSafely(intent, fallback)
    }

    OnboardingScreen(
        state = state,
        actions = OnboardingActions(
            onBack = { if (!viewModel.onBack()) onExit() },
            onNext = viewModel::onNext,
            onRequestLocalNetwork = {
                rationaleBefore = rationale()
                localNetworkLauncher.launch(LOCAL_NETWORK_PERMISSION)
            },
            onOpenAppSettings = { openSettings(context.appDetailsIntent()) },
            onOpenNotificationAccess = { openSettings(context.notificationAccessIntent(), Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
            onOpenAccessibility = { openSettings(context.accessibilityIntent()) },
            onShowRestrictedHelp = viewModel::onShowRestrictedHelp,
            onDismissRestrictedHelp = viewModel::onDismissRestrictedHelp,
            onOpenAppInfo = { context.startSafely(context.appDetailsIntent()) },
            onOpenWifiSettings = { context.startSafely(wifiIntent()) },
            onSearchAgain = viewModel::onSearchAgain,
            isValidHost = viewModel::isValidHost,
            onManualHostEntered = viewModel::onManualHostEntered,
            onRequestPostNotifications = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    viewModel.onNext()
                }
            },
        ),
    )
}

/** Callbacks of the setup flow. */
data class OnboardingActions(
    val onBack: () -> Unit = {},
    val onNext: () -> Unit = {},
    val onRequestLocalNetwork: () -> Unit = {},
    val onOpenAppSettings: () -> Unit = {},
    val onOpenNotificationAccess: () -> Unit = {},
    val onOpenAccessibility: () -> Unit = {},
    val onShowRestrictedHelp: () -> Unit = {},
    val onDismissRestrictedHelp: () -> Unit = {},
    val onOpenAppInfo: () -> Unit = {},
    val onOpenWifiSettings: () -> Unit = {},
    val onSearchAgain: () -> Unit = {},
    val isValidHost: (String) -> Boolean = { true },
    val onManualHostEntered: (String) -> Unit = {},
    val onRequestPostNotifications: () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingScreen(state: OnboardingUiState, actions: OnboardingActions) {
    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(title(state)) },
                    navigationIcon = {
                        IconButton(onClick = actions.onBack) {
                            FivolaIcon(DesignR.drawable.ic_arrow_back, stringResource(DesignR.string.back))
                        }
                    },
                )
                if (state.total > 1) StepProgress(state.number, state.total)
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (state.step) {
                OnboardingStep.WELCOME -> WelcomePage(actions)
                OnboardingStep.LOCAL_NETWORK -> LocalNetworkPage(state, actions)
                OnboardingStep.NOTIFICATION_ACCESS -> PermissionPage(
                    granted = state.alreadyGranted,
                    icon = DesignR.drawable.ic_notifications,
                    headline = R.string.onboarding_notifications_title,
                    text = R.string.onboarding_notifications_text,
                    never = listOf(
                        R.string.onboarding_notifications_never_read,
                        R.string.onboarding_notifications_never_other_apps,
                        R.string.onboarding_never_outside,
                    ),
                    button = R.string.onboarding_notifications_button,
                    onButton = actions.onOpenNotificationAccess,
                    onGreyedOut = actions.onShowRestrictedHelp,
                    onContinue = actions.onNext,
                )
                OnboardingStep.KEY_SERVICE -> PermissionPage(
                    granted = state.alreadyGranted,
                    icon = DesignR.drawable.ic_accessibility,
                    headline = R.string.onboarding_keys_title,
                    text = R.string.onboarding_keys_text,
                    never = listOf(R.string.onboarding_keys_never_screen, R.string.onboarding_keys_never_elsewhere),
                    button = R.string.onboarding_keys_button,
                    onButton = actions.onOpenAccessibility,
                    onGreyedOut = actions.onShowRestrictedHelp,
                    onContinue = actions.onNext,
                )
                OnboardingStep.FIND_SPEAKERS -> FindSpeakersPage(state.search, actions)
                OnboardingStep.TRY_IT -> TryItPage(state.tryIt, actions)
                OnboardingStep.POST_NOTIFICATIONS -> PostNotificationsPage(actions)
            }
        }
    }
    if (state.showRestrictedHelp) RestrictedSettingsSheet(actions)
}

@Composable
private fun title(state: OnboardingUiState): String = when {
    !state.fixing -> stringResource(R.string.onboarding_step_of, state.number, state.total)
    state.total > 1 -> stringResource(R.string.onboarding_fix_step_of, state.number, state.total)
    else -> stringResource(R.string.onboarding_fix)
}

@Composable
private fun StepProgress(number: Int, total: Int) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        repeat(total) { i ->
            Box(
                Modifier
                    .weight(1f)
                    .height(4.dp)
                    .background(
                        if (i < number) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                        RoundedCornerShape(2.dp),
                    ),
            )
        }
    }
}

@Composable
private fun PageHeader(@DrawableRes icon: Int, headline: String, text: String) {
    IconBadge(icon, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer, size = 56)
    PageText(headline, text)
}

@Composable
private fun PageText(headline: String, text: String) {
    Text(headline, style = MaterialTheme.typography.headlineSmall)
    Text(text, style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun NeverList(items: List<Int>) {
    Column {
        Text(stringResource(R.string.onboarding_never_title), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.size(4.dp))
        items.forEach { NeverLine(stringResource(it)) }
    }
}

@Composable
private fun PrimaryButton(@StringRes text: Int, onClick: () -> Unit, enabled: Boolean = true) {
    Button(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text(stringResource(text)) }
}

/** Shown instead of the permission button when the user comes back to a page that is done. */
@Composable
private fun AlreadyGranted(onContinue: () -> Unit) {
    CheckLine(stringResource(R.string.onboarding_already_granted))
    PrimaryButton(R.string.onboarding_continue, onContinue)
}

@Composable
private fun WelcomePage(actions: OnboardingActions) {
    FivolaWordmark(Modifier.padding(vertical = 16.dp), height = 46.dp)
    PageText(stringResource(R.string.onboarding_welcome_title), stringResource(R.string.onboarding_welcome_text))
    Text(stringResource(R.string.onboarding_welcome_note), style = MaterialTheme.typography.bodyMedium)
    PrimaryButton(R.string.onboarding_get_started, actions.onNext)
}

@Composable
private fun LocalNetworkPage(state: OnboardingUiState, actions: OnboardingActions) {
    PageHeader(
        DesignR.drawable.ic_wifi,
        stringResource(R.string.onboarding_network_title),
        stringResource(R.string.onboarding_network_text),
    )
    // Android shows this permission as "Nearby devices", which does not mention the home network.
    Text(stringResource(R.string.onboarding_network_nearby), style = MaterialTheme.typography.bodyMedium)
    NeverList(listOf(R.string.onboarding_network_never))
    if (state.alreadyGranted) {
        AlreadyGranted(actions.onNext)
        return
    }
    when (state.localNetworkAnswer) {
        PermissionAnswer.NONE -> PrimaryButton(R.string.onboarding_network_button, actions.onRequestLocalNetwork)
        PermissionAnswer.DISMISSED -> {
            Text(stringResource(R.string.onboarding_network_dismissed), style = MaterialTheme.typography.bodyMedium)
            PrimaryButton(R.string.onboarding_network_button, actions.onRequestLocalNetwork)
            TextButton(onClick = actions.onOpenAppSettings) { Text(stringResource(R.string.onboarding_open_app_settings)) }
        }
        PermissionAnswer.DENIED -> {
            Text(stringResource(R.string.onboarding_network_denied), style = MaterialTheme.typography.bodyMedium)
            PrimaryButton(R.string.onboarding_ask_again, actions.onRequestLocalNetwork)
            TextButton(onClick = actions.onOpenAppSettings) { Text(stringResource(R.string.onboarding_open_app_settings)) }
        }
    }
}

@Composable
private fun PermissionPage(
    granted: Boolean,
    @DrawableRes icon: Int,
    @StringRes headline: Int,
    @StringRes text: Int,
    never: List<Int>,
    @StringRes button: Int,
    onButton: () -> Unit,
    onGreyedOut: () -> Unit,
    onContinue: () -> Unit,
) {
    PageHeader(icon, stringResource(headline), stringResource(text))
    NeverList(never)
    if (granted) {
        AlreadyGranted(onContinue)
        return
    }
    PrimaryButton(button, onButton)
    TextButton(onClick = onGreyedOut) { Text(stringResource(R.string.onboarding_greyed_out)) }
}

@Composable
private fun FindSpeakersPage(search: SpeakerSearch, actions: OnboardingActions) {
    var showHostDialog by rememberSaveable { mutableStateOf(false) }
    PageHeader(
        DesignR.drawable.ic_search,
        stringResource(R.string.onboarding_find_title),
        stringResource(R.string.onboarding_find_text),
    )
    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        when (search) {
            SpeakerSearch.NoWifi -> {
                Text(stringResource(R.string.onboarding_find_no_wifi), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.onboarding_find_no_wifi_text), style = MaterialTheme.typography.bodyMedium)
            }
            SpeakerSearch.Searching -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(24.dp))
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.onboarding_find_searching))
            }
            is SpeakerSearch.Found -> {
                Text(
                    pluralStringResource(R.plurals.onboarding_speakers_found, search.names.size, search.names.size),
                    style = MaterialTheme.typography.titleMedium,
                )
                search.names.forEach { CheckLine(it) }
            }
            SpeakerSearch.NothingFound -> {
                Text(stringResource(R.string.onboarding_find_nothing), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.onboarding_find_same_wifi), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    when (search) {
        is SpeakerSearch.Found -> PrimaryButton(R.string.onboarding_next, actions.onNext)
        SpeakerSearch.NoWifi -> {
            PrimaryButton(R.string.onboarding_wifi_settings, actions.onOpenWifiSettings)
            TextButton(onClick = actions.onNext) { Text(stringResource(R.string.onboarding_skip)) }
        }
        SpeakerSearch.Searching, SpeakerSearch.NothingFound -> {
            if (search == SpeakerSearch.NothingFound) PrimaryButton(R.string.onboarding_search_again, actions.onSearchAgain)
            Row {
                TextButton(onClick = { showHostDialog = true }) { Text(stringResource(R.string.onboarding_enter_ip)) }
                TextButton(onClick = actions.onNext) { Text(stringResource(R.string.onboarding_skip)) }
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
private fun TryItPage(state: TryItState, actions: OnboardingActions) {
    PageHeader(
        DesignR.drawable.ic_speaker,
        stringResource(R.string.onboarding_try_title),
        stringResource(R.string.onboarding_try_text),
    )
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        ChecklistItem(
            done = state.speakersFound > 0,
            title = pluralStringResource(R.plurals.onboarding_speakers_found, state.speakersFound, state.speakersFound),
            subtitle = null,
        )
        if (state.playingOn != null) {
            ChecklistItem(true, stringResource(R.string.onboarding_try_playing_on, state.playingOn), stringResource(R.string.onboarding_try_via_connect))
        } else {
            ChecklistItem(false, stringResource(R.string.onboarding_try_waiting), stringResource(R.string.onboarding_try_start_playback))
        }
        if (state.keyReceived) {
            ChecklistItem(true, stringResource(R.string.onboarding_try_key_received), stringResource(R.string.onboarding_try_key_received_text))
        } else {
            ChecklistItem(false, stringResource(R.string.onboarding_try_press_key), stringResource(R.string.onboarding_try_press_key_text))
        }
    }
    state.change?.let { SuccessCard(it) }
    PrimaryButton(R.string.onboarding_finish, actions.onNext, enabled = state.keyReceived)
    TextButton(onClick = actions.onNext) { Text(stringResource(R.string.onboarding_skip_try_later)) }
}

@Composable
private fun ChecklistItem(done: Boolean, title: String, subtitle: String?) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(
            painter = painterResource(if (done) DesignR.drawable.ic_check_circle else DesignR.drawable.ic_circle_outline),
            contentDescription = stringResource(if (done) R.string.onboarding_done else R.string.onboarding_pending),
            tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SuccessCard(change: VolumeFeedback.Changed) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.onboarding_it_works), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.onboarding_it_works_level, change.target.name.trim(), change.level))
            val delta = change.level - change.previousLevel
            if (delta != 0) {
                val text = if (delta > 0) R.string.onboarding_volume_up_by else R.string.onboarding_volume_down_by
                Text(stringResource(text, kotlin.math.abs(delta), change.previousLevel, change.level))
            }
        }
    }
}

@Composable
private fun PostNotificationsPage(actions: OnboardingActions) {
    PageHeader(
        DesignR.drawable.ic_notifications,
        stringResource(R.string.onboarding_post_title),
        stringResource(R.string.onboarding_post_text),
    )
    PrimaryButton(R.string.onboarding_post_button, actions.onRequestPostNotifications)
    TextButton(onClick = actions.onNext) { Text(stringResource(R.string.onboarding_not_now)) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RestrictedSettingsSheet(actions: OnboardingActions) {
    ModalBottomSheet(onDismissRequest = actions.onDismissRestrictedHelp) {
        Column(
            Modifier
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.restricted_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.restricted_text), style = MaterialTheme.typography.bodyMedium)
            listOf(R.string.restricted_step_1, R.string.restricted_step_2, R.string.restricted_step_3, R.string.restricted_step_4)
                .forEachIndexed { i, step ->
                    Text(stringResource(R.string.restricted_numbered, i + 1, stringResource(step)), style = MaterialTheme.typography.bodyMedium)
                }
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = actions.onDismissRestrictedHelp) { Text(stringResource(R.string.restricted_close)) }
                Spacer(Modifier.width(8.dp))
                Button(onClick = actions.onOpenAppInfo) { Text(stringResource(R.string.restricted_open_app_info)) }
            }
        }
    }
}

private fun Context.appDetailsIntent() =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri())

private fun Context.notificationAccessIntent(): Intent =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
            Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
            ComponentName(this, MediaSessionListenerService::class.java).flattenToString(),
        )
    } else {
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    }

private fun wifiIntent(): Intent =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        Intent(Settings.Panel.ACTION_WIFI)
    } else {
        Intent(Settings.ACTION_WIFI_SETTINGS)
    }

private fun Context.accessibilityIntent(): Intent {
    // Android offers no public way to open one service's page. These extras make the Settings app
    // scroll to and highlight FIVOLA's entry where supported; elsewhere they are ignored.
    val component = ComponentName(this, VolumeKeyService::class.java).flattenToString()
    return Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        .putExtra(SETTINGS_FRAGMENT_ARGS_KEY, component)
        .putExtra(SETTINGS_SHOW_FRAGMENT_ARGS, Bundle().apply { putString(SETTINGS_FRAGMENT_ARGS_KEY, component) })
}

private const val SETTINGS_FRAGMENT_ARGS_KEY = ":settings:fragment_args_key"
private const val SETTINGS_SHOW_FRAGMENT_ARGS = ":settings:show_fragment_args"

private fun Context.startSafely(intent: Intent, fallback: Intent? = null) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        if (fallback != null) {
            try {
                startActivity(fallback)
            } catch (_: ActivityNotFoundException) {
                // No settings screen to offer on this device.
            }
        }
    }
}

private fun preview(step: OnboardingStep, tryIt: TryItState = TryItState()) =
    OnboardingUiState(step = step, number = 3, total = 6, tryIt = tryIt)

@Preview(name = "Welcome, light")
@Composable
private fun WelcomePreview() = FivolaTheme(darkTheme = false, dynamicColor = false) {
    OnboardingScreen(preview(OnboardingStep.WELCOME), OnboardingActions())
}

@Preview(name = "Welcome, dark")
@Composable
private fun WelcomeDarkPreview() = FivolaTheme(darkTheme = true, dynamicColor = false) {
    OnboardingScreen(preview(OnboardingStep.WELCOME), OnboardingActions())
}

@Preview(name = "Local network, dismissed, light")
@Composable
private fun LocalNetworkDismissedPreview() = FivolaTheme(darkTheme = false, dynamicColor = false) {
    OnboardingScreen(preview(OnboardingStep.LOCAL_NETWORK).copy(localNetworkAnswer = PermissionAnswer.DISMISSED), OnboardingActions())
}

@Preview(name = "Notification access, dark")
@Composable
private fun NotificationsDarkPreview() = FivolaTheme(darkTheme = true, dynamicColor = false) {
    OnboardingScreen(preview(OnboardingStep.NOTIFICATION_ACCESS), OnboardingActions())
}

@Preview(name = "Notification access, already granted, light")
@Composable
private fun NotificationsGrantedPreview() = FivolaTheme(darkTheme = false, dynamicColor = false) {
    OnboardingScreen(preview(OnboardingStep.NOTIFICATION_ACCESS).copy(alreadyGranted = true), OnboardingActions())
}

@Preview(name = "Key service missing, light")
@Composable
private fun FixKeyServicePreview() = FivolaTheme(darkTheme = false, dynamicColor = false) {
    OnboardingScreen(OnboardingUiState(OnboardingStep.KEY_SERVICE, number = 1, total = 1, fixing = true), OnboardingActions())
}

@Preview(name = "Find speakers, no Wi-Fi, light")
@Composable
private fun NoWifiPreview() = FivolaTheme(darkTheme = false, dynamicColor = false) {
    OnboardingScreen(preview(OnboardingStep.FIND_SPEAKERS).copy(search = SpeakerSearch.NoWifi), OnboardingActions())
}

@Preview(name = "Find speakers, nothing found, dark")
@Composable
private fun NothingFoundPreview() = FivolaTheme(darkTheme = true, dynamicColor = false) {
    OnboardingScreen(preview(OnboardingStep.FIND_SPEAKERS).copy(search = SpeakerSearch.NothingFound), OnboardingActions())
}

@Preview(name = "Try it, light")
@Composable
private fun TryItPreview() = FivolaTheme(darkTheme = false, dynamicColor = false) {
    val change = VolumeFeedback.Changed(VolumeTarget.Player(1, "Living room"), 24, atLimit = false, previousLevel = 23)
    OnboardingScreen(preview(OnboardingStep.TRY_IT, TryItState(4, "Living room", change)), OnboardingActions())
}

@Preview(name = "Try it, dark")
@Composable
private fun TryItDarkPreview() = FivolaTheme(darkTheme = true, dynamicColor = false) {
    OnboardingScreen(preview(OnboardingStep.TRY_IT, TryItState(4)), OnboardingActions())
}
