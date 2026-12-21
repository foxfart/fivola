// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola

import android.content.res.Resources
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.foxfart.fivola.designsystem.FivolaTheme
import io.github.foxfart.fivola.service.settings.ThemeMode

class MainActivity : ComponentActivity() {

    private val graph get() = (application as FivolaApplication).graph

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        splash.setKeepOnScreenCondition { graph.storedSettings.value == null }
        enableEdgeToEdge()
        setContent {
            val stored by graph.storedSettings.collectAsStateWithLifecycle()
            val settings = stored ?: return@setContent
            val darkTheme = settings.themeMode.isDark(isSystemInDarkTheme())
            LaunchedEffect(darkTheme) { applySystemBarStyle(darkTheme) }
            LaunchedEffect(settings.themeMode) { applySplashScreenTheme(settings.themeMode) }
            FivolaTheme(darkTheme = darkTheme) {
                // Covers the window background, which follows the device and would otherwise show
                // through while screens fade into each other.
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    // Decided once per launch.
                    val firstScreens = remember {
                        firstScreens(settings.onboardingCompleted, graph.engine.state.value.permissions.complete)
                    }
                    FivolaNavigation(graph, firstScreens, onExit = ::finish)
                }
            }
        }
    }

    /** Keeps the status and navigation bar icons readable when the app's theme differs from the device's. */
    private fun applySystemBarStyle(darkTheme: Boolean) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { darkTheme },
            navigationBarStyle = SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { darkTheme },
        )
    }

    /**
     * Sets the splash screen for the next starts. Android shows it before the app runs and remembers
     * the choice itself. Before Android 12 this is not possible; the splash screen follows the device there.
     */
    private fun applySplashScreenTheme(mode: ThemeMode) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        splashScreen.setSplashScreenTheme(
            when (mode) {
                ThemeMode.LIGHT -> R.style.Theme_Fivola_Starting_Light
                ThemeMode.DARK -> R.style.Theme_Fivola_Starting_Dark
                ThemeMode.SYSTEM -> Resources.ID_NULL
            },
        )
    }

    override fun onStart() {
        super.onStart()
        // The app shows live data while visible, so the engine runs and HEOS stays connected.
        graph.start()
        graph.engine.onUiStarted()
    }

    override fun onResume() {
        super.onResume()
        // Back from the system settings or a permission dialog: permissions may have changed.
        graph.refreshPermissions()
    }

    override fun onStop() {
        graph.engine.onUiStopped()
        super.onStop()
    }

    private companion object {
        // The defaults of enableEdgeToEdge: behind the navigation buttons where Android draws no scrim itself.
        val LIGHT_SCRIM = Color.argb(0xe6, 0xff, 0xff, 0xff)
        val DARK_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)
    }
}
