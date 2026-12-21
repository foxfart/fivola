// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola

import androidx.navigation3.runtime.NavKey
import io.github.foxfart.fivola.feature.onboarding.SetupMode
import org.junit.Assert.assertEquals
import org.junit.Test

class FirstScreensTest {

    @Test
    fun `opens the full setup until it was completed`() {
        val setup = listOf<NavKey>(OnboardingKey(SetupMode.FIRST_RUN))
        assertEquals(setup, firstScreens(onboardingCompleted = false, permissionsComplete = false))
        assertEquals(setup, firstScreens(onboardingCompleted = false, permissionsComplete = true))
    }

    @Test
    fun `opens the missing pages on top of the start screen once setup was completed`() {
        assertEquals(
            listOf(StartKey, OnboardingKey(SetupMode.FIX)),
            firstScreens(onboardingCompleted = true, permissionsComplete = false),
        )
    }

    @Test
    fun `opens the start screen when nothing is missing`() {
        assertEquals(listOf<NavKey>(StartKey), firstScreens(onboardingCompleted = true, permissionsComplete = true))
    }
}
