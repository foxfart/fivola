// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HintColorsTest {

    @Test
    fun `contrast is the opposite of the device`() {
        assertFalse(HintColors.CONTRAST.isDark(systemInDarkTheme = true))
        assertTrue(HintColors.CONTRAST.isDark(systemInDarkTheme = false))
    }

    @Test
    fun `system follows the device`() {
        assertTrue(HintColors.SYSTEM.isDark(systemInDarkTheme = true))
        assertFalse(HintColors.SYSTEM.isDark(systemInDarkTheme = false))
    }

    @Test
    fun `light and dark ignore the device`() {
        assertFalse(HintColors.LIGHT.isDark(systemInDarkTheme = true))
        assertFalse(HintColors.LIGHT.isDark(systemInDarkTheme = false))
        assertTrue(HintColors.DARK.isDark(systemInDarkTheme = true))
        assertTrue(HintColors.DARK.isDark(systemInDarkTheme = false))
    }
}
