// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.feature.onboarding

import io.github.foxfart.fivola.feature.onboarding.OnboardingStep.FIND_SPEAKERS
import io.github.foxfart.fivola.feature.onboarding.OnboardingStep.KEY_SERVICE
import io.github.foxfart.fivola.feature.onboarding.OnboardingStep.LOCAL_NETWORK
import io.github.foxfart.fivola.feature.onboarding.OnboardingStep.NOTIFICATION_ACCESS
import io.github.foxfart.fivola.feature.onboarding.OnboardingStep.POST_NOTIFICATIONS
import io.github.foxfart.fivola.feature.onboarding.OnboardingStep.TRY_IT
import io.github.foxfart.fivola.feature.onboarding.OnboardingStep.WELCOME
import io.github.foxfart.fivola.service.engine.EngineState
import org.junit.Assert.assertEquals
import org.junit.Test

class OnboardingFlowTest {

    private val nothing = EngineState.Permissions(localNetworkRequired = true, localNetworkAccess = false)

    @Test
    fun `Android 17 with nothing granted shows every page`() {
        assertEquals(
            listOf(WELCOME, LOCAL_NETWORK, NOTIFICATION_ACCESS, KEY_SERVICE, FIND_SPEAKERS, TRY_IT, POST_NOTIFICATIONS),
            OnboardingFlow.steps(nothing, sdkInt = 37, SetupMode.FIRST_RUN),
        )
    }

    @Test
    fun `before Android 17 there is no local network page`() {
        val old = EngineState.Permissions(localNetworkRequired = false, localNetworkAccess = false)
        assertEquals(
            listOf(WELCOME, NOTIFICATION_ACCESS, KEY_SERVICE, FIND_SPEAKERS, TRY_IT, POST_NOTIFICATIONS),
            OnboardingFlow.steps(old, sdkInt = 35, SetupMode.FIRST_RUN),
        )
    }

    @Test
    fun `before Android 13 there is no notification permission page`() {
        val old = EngineState.Permissions(localNetworkRequired = false)
        assertEquals(
            listOf(WELCOME, NOTIFICATION_ACCESS, KEY_SERVICE, FIND_SPEAKERS, TRY_IT),
            OnboardingFlow.steps(old, sdkInt = 31, SetupMode.FIRST_RUN),
        )
    }

    @Test
    fun `granted permissions get no page`() {
        val granted = EngineState.Permissions(
            localNetworkRequired = true,
            localNetworkAccess = true,
            notificationAccess = true,
            keyServiceEnabled = true,
            postNotifications = true,
        )
        assertEquals(listOf(WELCOME, FIND_SPEAKERS, TRY_IT), OnboardingFlow.steps(granted, sdkInt = 37, SetupMode.FIRST_RUN))
    }

    @Test
    fun `fixing setup shows only what is missing`() {
        val working = EngineState.Permissions(
            localNetworkRequired = true,
            localNetworkAccess = true,
            notificationAccess = true,
            keyServiceEnabled = true,
        )
        fun fix(permissions: EngineState.Permissions) = OnboardingFlow.steps(permissions, sdkInt = 37, SetupMode.FIX)

        assertEquals(listOf(KEY_SERVICE), fix(working.copy(keyServiceEnabled = false)))
        assertEquals(listOf(LOCAL_NETWORK), fix(working.copy(localNetworkAccess = false)))
        assertEquals(listOf(LOCAL_NETWORK, NOTIFICATION_ACCESS, KEY_SERVICE), fix(nothing))
        assertEquals(emptyList<OnboardingStep>(), fix(working))
    }

    @Test
    fun `running setup again has no welcome page`() {
        assertEquals(
            listOf(LOCAL_NETWORK, NOTIFICATION_ACCESS, KEY_SERVICE, FIND_SPEAKERS, TRY_IT, POST_NOTIFICATIONS),
            OnboardingFlow.steps(nothing, sdkInt = 37, SetupMode.AGAIN),
        )
    }
}
