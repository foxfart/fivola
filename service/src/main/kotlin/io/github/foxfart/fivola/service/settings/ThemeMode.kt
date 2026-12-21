// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.settings

/** Whether the app's screens are light or dark. The names are stored, so they must not change. */
enum class ThemeMode {
    LIGHT,
    DARK,

    /** Follows the dark theme setting of the device. */
    SYSTEM,
    ;

    /** Whether to show the dark theme while the device itself is dark or not ([systemInDarkTheme]). */
    fun isDark(systemInDarkTheme: Boolean): Boolean = when (this) {
        LIGHT -> false
        DARK -> true
        SYSTEM -> systemInDarkTheme
    }
}
