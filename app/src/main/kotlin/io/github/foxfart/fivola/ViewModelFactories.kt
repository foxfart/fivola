// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import android.os.Build
import io.github.foxfart.fivola.feature.onboarding.OnboardingViewModel
import io.github.foxfart.fivola.feature.onboarding.SetupMode
import io.github.foxfart.fivola.feature.settings.AboutViewModel
import io.github.foxfart.fivola.feature.settings.DeveloperViewModel
import io.github.foxfart.fivola.feature.settings.License
import io.github.foxfart.fivola.feature.settings.LicenseViewModel
import io.github.foxfart.fivola.feature.settings.SettingsViewModel
import io.github.foxfart.fivola.feature.status.StatusViewModel
import io.github.foxfart.fivola.service.engine.EngineControl
import io.github.foxfart.fivola.service.settings.SettingsStore

/** One factory per screen; every ViewModel gets its dependencies from [AppGraph] through these. */
class ViewModelFactories(
    private val engine: EngineControl,
    private val settingsStore: SettingsStore,
    versionName: String,
    private val loadLicense: suspend (License) -> String,
) {

    val status: ViewModelProvider.Factory = viewModelFactory {
        initializer { StatusViewModel(engine, settingsStore) }
    }

    fun onboarding(mode: SetupMode): ViewModelProvider.Factory = viewModelFactory {
        initializer { OnboardingViewModel(engine, settingsStore, Build.VERSION.SDK_INT, mode) }
    }

    val settings: ViewModelProvider.Factory = viewModelFactory {
        initializer { SettingsViewModel(engine, settingsStore, versionName) }
    }

    val about: ViewModelProvider.Factory = viewModelFactory {
        initializer { AboutViewModel(settingsStore, versionName) }
    }

    fun license(license: License): ViewModelProvider.Factory = viewModelFactory {
        initializer { LicenseViewModel(license, loadLicense) }
    }

    val developer: ViewModelProvider.Factory = viewModelFactory {
        initializer { DeveloperViewModel(engine, settingsStore, versionName) }
    }
}
