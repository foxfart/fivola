// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.designsystem

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/**
 * FIVOLA's Material 3 theme.
 *
 * @param dynamicColor use the wallpaper colours on Android 12+ (Dynamic Color). Falls back to
 *   the Petrol palette on older versions or when switched off.
 */
@Composable
fun FivolaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> FivolaDarkColors
        else -> FivolaLightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = FivolaTypography,
        content = content,
    )
}
