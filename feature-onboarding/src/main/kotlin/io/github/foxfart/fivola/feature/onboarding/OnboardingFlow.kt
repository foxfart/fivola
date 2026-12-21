// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.feature.onboarding

import io.github.foxfart.fivola.service.engine.EngineState

/** The pages of the setup flow, in order. */
enum class OnboardingStep {
    WELCOME,
    LOCAL_NETWORK,
    NOTIFICATION_ACCESS,
    KEY_SERVICE,
    FIND_SPEAKERS,
    TRY_IT,
    POST_NOTIFICATIONS,
}

/** Why the setup flow is open; decides which pages it has. */
enum class SetupMode {
    /** Setup was never completed: every page, starting with the welcome page. */
    FIRST_RUN,

    /** Setup was completed, but a permission is missing now: only the pages for what is missing. */
    FIX,

    /** Started again from the settings: what is missing, then finding the speakers and trying it out. */
    AGAIN,
}

/** Which pages the setup flow shows, and when a page's permission is granted. */
object OnboardingFlow {

    /** Android 13: apps ask for permission to post notifications. */
    const val POST_NOTIFICATIONS_SDK = 33

    /**
     * The pages for this phone. Permissions that are already granted get no page; local network
     * access exists only on Android 17 and newer, the notification page only on Android 13 and newer.
     * Empty if [mode] is [SetupMode.FIX] and nothing is missing.
     */
    fun steps(permissions: EngineState.Permissions, sdkInt: Int, mode: SetupMode): List<OnboardingStep> = buildList {
        if (mode == SetupMode.FIRST_RUN) add(OnboardingStep.WELCOME)
        if (!permissions.localNetworkOk) add(OnboardingStep.LOCAL_NETWORK)
        if (!permissions.notificationAccess) add(OnboardingStep.NOTIFICATION_ACCESS)
        if (!permissions.keyServiceEnabled) add(OnboardingStep.KEY_SERVICE)
        if (mode == SetupMode.FIX) return@buildList
        add(OnboardingStep.FIND_SPEAKERS)
        add(OnboardingStep.TRY_IT)
        if (sdkInt >= POST_NOTIFICATIONS_SDK && !permissions.postNotifications) add(OnboardingStep.POST_NOTIFICATIONS)
    }

    /** True when the permission a page asks for is granted. Pages without a permission never are. */
    fun isGranted(step: OnboardingStep, permissions: EngineState.Permissions): Boolean = when (step) {
        OnboardingStep.LOCAL_NETWORK -> permissions.localNetworkOk
        OnboardingStep.NOTIFICATION_ACCESS -> permissions.notificationAccess
        OnboardingStep.KEY_SERVICE -> permissions.keyServiceEnabled
        OnboardingStep.POST_NOTIFICATIONS -> permissions.postNotifications
        OnboardingStep.WELCOME, OnboardingStep.FIND_SPEAKERS, OnboardingStep.TRY_IT -> false
    }

    /** Pages that open a system settings screen with a switch Android may grey out. */
    fun hasRestrictedSwitch(step: OnboardingStep): Boolean =
        step == OnboardingStep.NOTIFICATION_ACCESS || step == OnboardingStep.KEY_SERVICE
}
