// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.feature.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.foxfart.fivola.core.Decision
import io.github.foxfart.fivola.core.VolumeFeedback
import io.github.foxfart.fivola.service.engine.EngineControl
import io.github.foxfart.fivola.service.engine.EngineState
import io.github.foxfart.fivola.service.settings.ManualHost
import io.github.foxfart.fivola.service.settings.SettingsStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Result of the speaker search on the "find speakers" page. */
sealed interface SpeakerSearch {
    /** The phone is not on Wi-Fi (or Ethernet), so nothing is searched. */
    data object NoWifi : SpeakerSearch
    data object Searching : SpeakerSearch
    data class Found(val names: List<String>) : SpeakerSearch

    /** No speaker after a while. FIVOLA keeps looking in the background and shows what it finds. */
    data object NothingFound : SpeakerSearch
}

/** How the local network permission dialog on the setup page was answered. */
enum class PermissionAnswer {
    /** Not asked yet. */
    NONE,

    /** The dialog was closed without a choice, e.g. with Back. */
    DISMISSED,

    /** The user refused. */
    DENIED,
}

/** The live checklist on the "try it" page. */
data class TryItState(
    val speakersFound: Int = 0,
    /** Name of the speaker or group Spotify Connect plays on, once FIVOLA recognises it. */
    val playingOn: String? = null,
    /** The first volume change made on this page. */
    val change: VolumeFeedback.Changed? = null,
) {
    val keyReceived: Boolean get() = change != null
}

data class OnboardingUiState(
    val step: OnboardingStep,
    /** 1-based number of the page, as in "Step 2 of 7". */
    val number: Int,
    val total: Int,
    /** Setup was completed before and only asks for what is missing now. */
    val fixing: Boolean = false,
    /** The page's permission was already granted when it was opened; it only offers to go on. */
    val alreadyGranted: Boolean = false,
    val showRestrictedHelp: Boolean = false,
    /** How the local network permission dialog was answered last. */
    val localNetworkAnswer: PermissionAnswer = PermissionAnswer.NONE,
    val search: SpeakerSearch = SpeakerSearch.Searching,
    val tryIt: TryItState = TryItState(),
    /** The flow is done; the screen leaves to the start screen. */
    val finished: Boolean = false,
)

/**
 * Drives the setup flow. A page is left automatically when its permission is granted while it is
 * shown, also when the user comes back from the system settings. If the user comes back without
 * success, the help for greyed-out switches opens once by itself.
 *
 * Going forward for the first time skips pages whose permission is granted already. Going back
 * always leads to the page right before, and from there forward page by page: a granted page then
 * stays open and says so, instead of sending the user on again.
 */
class OnboardingViewModel(
    private val engine: EngineControl,
    private val settings: SettingsStore,
    sdkInt: Int,
    private val mode: SetupMode,
    private val recheckDelayMs: Long = RECHECK_DELAY_MS,
    private val searchTimeoutMs: Long = SEARCH_TIMEOUT_MS,
) : ViewModel() {

    private val steps = OnboardingFlow.steps(engine.state.value.permissions, sdkInt, mode)

    private data class Local(
        val index: Int = 0,
        /** The furthest page reached so far; up to there, going forward skips nothing. */
        val furthest: Int = 0,
        /** The page was opened without its permission, so it is left once that is granted. */
        val leaveWhenGranted: Boolean = true,
        val showHelp: Boolean = false,
        val autoHelpShown: Set<OnboardingStep> = emptySet(),
        val awaitingReturn: OnboardingStep? = null,
        val localNetworkAnswer: PermissionAnswer = PermissionAnswer.NONE,
        /** Counts the searches the user started; each one is shown as running again. */
        val searchRound: Int = 0,
        /** The current search has been shown as running for long enough. */
        val searchTimedOut: Boolean = false,
        /** The last volume change before the "try it" page opened; only newer ones count. */
        val changeBeforeTryIt: VolumeFeedback.Changed? = null,
        val tryItChange: VolumeFeedback.Changed? = null,
        val finished: Boolean = false,
    )

    // Nothing to fix (any more), e.g. the screen was restored after the permission was granted: leave at once.
    private val local = MutableStateFlow(Local(finished = steps.isEmpty()))

    val uiState: StateFlow<OnboardingUiState> = combine(local, engine.state) { l, s -> toUiState(l, s) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, toUiState(local.value, engine.state.value))

    init {
        viewModelScope.launch {
            engine.state.collect { state ->
                val l = local.value
                if (l.finished) return@collect
                val step = steps[l.index]
                if (l.leaveWhenGranted && OnboardingFlow.isGranted(step, state.permissions)) next()
                if (step == OnboardingStep.TRY_IT && l.tryItChange == null) {
                    val change = state.lastChange
                    if (change != null && change !== l.changeBeforeTryIt) local.update { it.copy(tryItChange = change) }
                }
            }
        }
    }

    init {
        // The search itself never ends, so that speakers switched on later are found too. What is
        // shown does end: after a while without a result the user gets other options.
        viewModelScope.launch {
            combine(local, engine.state) { l, s ->
                val searching = steps.getOrNull(l.index) == OnboardingStep.FIND_SPEAKERS && s.onLocalNetwork
                if (searching) l.searchRound else null
            }.distinctUntilChanged().collectLatest { round ->
                local.update { it.copy(searchTimedOut = false) }
                if (round == null) return@collectLatest
                delay(searchTimeoutMs)
                local.update { it.copy(searchTimedOut = true) }
            }
        }
    }

    /** Primary button of pages that need no permission or have it already, and the "Skip" buttons. */
    fun onNext() = next()

    /** Goes to the page before this one. Returns false on the first page. */
    fun onBack(): Boolean {
        if (local.value.index == 0) return false
        local.update { it.at(it.index - 1) }
        return true
    }

    /** The user is sent to a system settings screen for the current page's permission. */
    fun onOpenedSystemSettings() = local.update { it.copy(awaitingReturn = steps[it.index]) }

    /** The app is in front again, e.g. back from the system settings. */
    fun onResumed() {
        val waitingFor = local.value.awaitingReturn ?: return
        viewModelScope.launch {
            // Permissions are re-read when the app resumes; give that a moment.
            delay(recheckDelayMs)
            val l = local.value
            if (l.awaitingReturn != waitingFor || steps[l.index] != waitingFor) return@launch
            val granted = OnboardingFlow.isGranted(waitingFor, engine.state.value.permissions)
            local.update {
                val showHelp = !granted && OnboardingFlow.hasRestrictedSwitch(waitingFor) && waitingFor !in it.autoHelpShown
                it.copy(
                    awaitingReturn = null,
                    showHelp = it.showHelp || showHelp,
                    autoHelpShown = if (showHelp) it.autoHelpShown + waitingFor else it.autoHelpShown,
                )
            }
        }
    }

    fun onShowRestrictedHelp() = local.update { it.copy(showHelp = true) }

    fun onDismissRestrictedHelp() = local.update { it.copy(showHelp = false) }

    /**
     * The local network permission dialog was answered. Android tells a closed dialog from a
     * refusal only through "should show request permission rationale": it turns true after a
     * refusal and back to false once Android stops asking, but does not change when the dialog
     * is closed without a choice.
     *
     * @param rationaleBefore the rationale flag right before the dialog was shown.
     * @param rationaleAfter the rationale flag right after the answer.
     */
    fun onLocalNetworkResult(granted: Boolean, rationaleBefore: Boolean, rationaleAfter: Boolean) {
        val answer = when {
            granted -> PermissionAnswer.NONE
            rationaleBefore || rationaleAfter -> PermissionAnswer.DENIED
            else -> PermissionAnswer.DISMISSED
        }
        local.update { it.copy(localNetworkAnswer = answer) }
    }

    /** The notification permission dialog was answered; either way the flow ends. */
    fun onPostNotificationsResult() = next()

    fun onSearchAgain() {
        local.update { it.copy(searchRound = it.searchRound + 1) }
        engine.searchAgain()
    }

    fun isValidHost(text: String): Boolean = ManualHost.isValid(text)

    fun onManualHostEntered(host: String) {
        if (!isValidHost(host)) return
        local.update { it.copy(searchRound = it.searchRound + 1) }
        viewModelScope.launch { settings.setManualHost(host) }
    }

    private fun next() {
        val l = local.value
        if (l.finished) return
        var index = l.index + 1
        while (index in l.furthest + 1..steps.lastIndex && isGranted(index)) index++
        if (index >= steps.size) {
            viewModelScope.launch {
                // Stored before the screen closes, which cancels this scope.
                settings.setOnboardingCompleted(true)
                local.update { it.copy(finished = true, showHelp = false) }
            }
            return
        }
        local.update {
            it.at(index).copy(
                changeBeforeTryIt = if (steps[index] == OnboardingStep.TRY_IT) engine.state.value.lastChange else it.changeBeforeTryIt,
                tryItChange = if (steps[index] == OnboardingStep.TRY_IT) null else it.tryItChange,
            )
        }
    }

    private fun isGranted(index: Int) = OnboardingFlow.isGranted(steps[index], engine.state.value.permissions)

    private fun Local.at(index: Int) = copy(
        index = index,
        furthest = maxOf(furthest, index),
        leaveWhenGranted = !isGranted(index),
        showHelp = false,
        awaitingReturn = null,
    )

    private fun toUiState(l: Local, s: EngineState): OnboardingUiState {
        val names = s.heos.players.values.map { it.player.name.trim() }.sorted()
        val search = when {
            !s.onLocalNetwork -> SpeakerSearch.NoWifi
            names.isNotEmpty() -> SpeakerSearch.Found(names)
            l.searchTimedOut -> SpeakerSearch.NothingFound
            else -> SpeakerSearch.Searching
        }
        val playingOn = (s.decision as? Decision.Intercept)?.target?.name?.trim()
        val step = steps.getOrElse(l.index) { OnboardingStep.FIND_SPEAKERS }
        return OnboardingUiState(
            step = step,
            number = l.index + 1,
            total = steps.size,
            fixing = mode == SetupMode.FIX,
            alreadyGranted = !l.leaveWhenGranted && OnboardingFlow.isGranted(step, s.permissions),
            showRestrictedHelp = l.showHelp,
            localNetworkAnswer = l.localNetworkAnswer,
            search = search,
            tryIt = TryItState(speakersFound = names.size, playingOn = playingOn, change = l.tryItChange),
            finished = l.finished,
        )
    }

    private companion object {
        const val RECHECK_DELAY_MS = 600L

        /** One search takes 3 seconds; this leaves room for a few and for connecting. */
        const val SEARCH_TIMEOUT_MS = 10_000L
    }
}
