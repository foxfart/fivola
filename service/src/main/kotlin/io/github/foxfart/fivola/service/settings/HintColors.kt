// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.settings

/** Whether the on-screen volume hint is light or dark. The names are stored, so they must not change. */
enum class HintColors {
    /**
     * The opposite of the device, so the hint stands out from most apps. Material Design does the same
     * for other short messages above the content, such as snackbars.
     */
    CONTRAST,

    /** Follows the dark theme setting of the device, like Android's own volume controls. */
    SYSTEM,
    LIGHT,
    DARK,
    ;

    /** Whether to show the dark hint while the device itself is dark or not ([systemInDarkTheme]). */
    fun isDark(systemInDarkTheme: Boolean): Boolean = when (this) {
        CONTRAST -> !systemInDarkTheme
        SYSTEM -> systemInDarkTheme
        LIGHT -> false
        DARK -> true
    }
}
