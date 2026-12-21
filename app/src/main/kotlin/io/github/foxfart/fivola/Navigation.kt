// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import io.github.foxfart.fivola.feature.onboarding.OnboardingRoute
import io.github.foxfart.fivola.feature.onboarding.OnboardingViewModel
import io.github.foxfart.fivola.feature.onboarding.SetupMode
import io.github.foxfart.fivola.feature.settings.AboutRoute
import io.github.foxfart.fivola.feature.settings.AboutViewModel
import io.github.foxfart.fivola.feature.settings.DeveloperRoute
import io.github.foxfart.fivola.feature.settings.DeveloperViewModel
import io.github.foxfart.fivola.feature.settings.License
import io.github.foxfart.fivola.feature.settings.LicenseRoute
import io.github.foxfart.fivola.feature.settings.LicenseViewModel
import io.github.foxfart.fivola.feature.settings.SettingsRoute
import io.github.foxfart.fivola.feature.settings.SettingsViewModel
import io.github.foxfart.fivola.feature.status.StatusRoute
import io.github.foxfart.fivola.feature.status.StatusViewModel
import kotlinx.serialization.Serializable

/** Screens of the app. The back stack holds these keys; each maps to one screen below. */
@Serializable
data object StartKey : NavKey

@Serializable
data object SettingsKey : NavKey

@Serializable
data object AboutKey : NavKey

/** The full text of one licence, opened from the about screen. */
@Serializable
data class LicenseKey(val license: License) : NavKey

@Serializable
data object DeveloperKey : NavKey

/** The setup flow: on the first run, for a permission that is missing later, or again from the settings. */
@Serializable
data class OnboardingKey(val mode: SetupMode) : NavKey

/**
 * Where the app opens. Once setup was completed, the start screen is always there: if a permission
 * is missing now, setup opens on top of it with the missing pages only, and back leads to the
 * start screen, which names the problem.
 */
fun firstScreens(onboardingCompleted: Boolean, permissionsComplete: Boolean): List<NavKey> = when {
    !onboardingCompleted -> listOf(OnboardingKey(SetupMode.FIRST_RUN))
    !permissionsComplete -> listOf(StartKey, OnboardingKey(SetupMode.FIX))
    else -> listOf(StartKey)
}

/**
 * The app's navigation. The setup flow is its own flow: when it ends, the back stack is replaced
 * by the start screen.
 *
 * @param firstScreens the back stack the app opens with, see [firstScreens].
 */
@Composable
fun FivolaNavigation(graph: AppGraph, firstScreens: List<NavKey>, onExit: () -> Unit) {
    val backStack: NavBackStack<NavKey> = rememberNavBackStack(*firstScreens.toTypedArray())

    fun showStart() {
        backStack.clear()
        backStack.add(StartKey)
    }

    NavDisplay(
        backStack = backStack,
        onBack = { backStack.removeLastOrNull() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = entryProvider {
            entry<StartKey> {
                StatusRoute(
                    viewModel = viewModel<StatusViewModel>(factory = graph.viewModels.status),
                    onOpenSettings = { backStack.add(SettingsKey) },
                    onContinueSetup = { backStack.add(OnboardingKey(SetupMode.FIX)) },
                )
            }
            entry<SettingsKey> {
                SettingsRoute(
                    viewModel = viewModel<SettingsViewModel>(factory = graph.viewModels.settings),
                    onBack = { backStack.removeLastOrNull() },
                    onOpenAbout = { backStack.add(AboutKey) },
                    onOpenDeveloper = { backStack.add(DeveloperKey) },
                    onRunSetup = { backStack.add(OnboardingKey(SetupMode.AGAIN)) },
                )
            }
            entry<AboutKey> {
                AboutRoute(
                    viewModel = viewModel<AboutViewModel>(factory = graph.viewModels.about),
                    onBack = { backStack.removeLastOrNull() },
                    onOpenLicense = { backStack.add(LicenseKey(it)) },
                )
            }
            entry<LicenseKey> { key ->
                LicenseRoute(
                    viewModel = viewModel<LicenseViewModel>(factory = graph.viewModels.license(key.license)),
                    onBack = { backStack.removeLastOrNull() },
                )
            }
            entry<DeveloperKey> {
                DeveloperRoute(
                    viewModel = viewModel<DeveloperViewModel>(factory = graph.viewModels.developer),
                    onBack = { backStack.removeLastOrNull() },
                )
            }
            entry<OnboardingKey> { key ->
                OnboardingRoute(
                    viewModel = viewModel<OnboardingViewModel>(factory = graph.viewModels.onboarding(key.mode)),
                    onFinished = ::showStart,
                    onExit = { if (backStack.size > 1) backStack.removeLastOrNull() else onExit() },
                )
            }
        },
    )
}
