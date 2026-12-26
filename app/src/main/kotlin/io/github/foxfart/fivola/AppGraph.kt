// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola

import android.content.Context
import io.github.foxfart.fivola.feature.settings.License
import io.github.foxfart.fivola.service.engine.DefaultHeosLink
import io.github.foxfart.fivola.service.engine.EngineState
import io.github.foxfart.fivola.service.engine.ProblemDetector
import io.github.foxfart.fivola.service.feedback.ProblemNotifier
import io.github.foxfart.fivola.service.engine.InterceptionEngine
import io.github.foxfart.fivola.service.engine.ScreenOffSessionCoordinator
import io.github.foxfart.fivola.service.media.RemoteVolumeSession
import io.github.foxfart.fivola.service.media.SpotifySessionMonitor
import io.github.foxfart.fivola.service.settings.FivolaSettings
import io.github.foxfart.fivola.service.settings.SettingsRepository
import io.github.foxfart.fivola.service.system.LogcatDebugLog
import io.github.foxfart.fivola.service.system.NetworkMonitor
import io.github.foxfart.fivola.service.system.isScreenOn
import io.github.foxfart.fivola.service.system.readSystemPermissions
import io.github.foxfart.fivola.service.system.registerScreenListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

/**
 * Manual dependency injection: every long-lived object is created here, once, and passed on
 * through constructors. No service locator, no `application as …` lookups elsewhere.
 *
 * It holds the settings store, the HEOS link, the InterceptionEngine and the Android adapters
 * around it. Everything lives as long as the process.
 */
class AppGraph(private val appContext: Context) {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val settingsRepository = SettingsRepository.create(appContext)

    /** The stored settings, or null until they were read once; the splash screen stays until then. */
    val storedSettings: StateFlow<FivolaSettings?> =
        settingsRepository.settings.stateIn(appScope, SharingStarted.Eagerly, null)

    private val settings: StateFlow<FivolaSettings> =
        storedSettings.map { it ?: FivolaSettings() }.stateIn(appScope, SharingStarted.Eagerly, FivolaSettings())

    val spotifySessionMonitor = SpotifySessionMonitor(appContext)

    private val networkMonitor = NetworkMonitor(appContext)

    /** Developer log in logcat; only the debug build writes it. */
    private val debugLog = LogcatDebugLog.forApp(appContext)

    val engine = InterceptionEngine(
        scope = appScope,
        heos = DefaultHeosLink(appScope, debugLog),
        settings = settings,
        manualHost = settingsRepository.manualHost,
        spotify = spotifySessionMonitor.status,
        notificationAccess = spotifySessionMonitor.hasNotificationAccess,
        localNetwork = networkMonitor.localNetwork,
        initialPermissions = readSystemPermissions(appContext),
        screenOn = { isScreenOn(appContext) },
        log = debugLog,
    )

    private val remoteVolumeSession = RemoteVolumeSession(
        context = appContext,
        onAdjust = engine::onRemoteAdjust,
        onSetLevel = engine::onRemoteSetLevel,
        spotifyControls = { spotifySessionMonitor.spotifyController()?.transportControls },
    )

    private val screenOffCoordinator = ScreenOffSessionCoordinator(
        scope = appScope,
        decision = engine.decision,
        settings = storedSettings.filterNotNull(),
        spotify = spotifySessionMonitor.status,
        permissions = engine.state.map { it.permissions }.distinctUntilChanged(),
        session = remoteVolumeSession,
    )

    private val versionName: String =
        appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName.orEmpty()

    val viewModels = ViewModelFactories(engine, settingsRepository, versionName, ::readLicense)

    private suspend fun readLicense(license: License): String = withContext(Dispatchers.IO) {
        appContext.resources.openRawResource(license.text).bufferedReader().use { it.readText() }
    }

    private val problemNotifier = ProblemNotifier(appContext)

    private var started = false

    /**
     * Starts the engine and the signals it follows. Called when the key service connects or a
     * screen of the app opens; until then FIVOLA does nothing in the background.
     */
    @Synchronized
    fun start() {
        if (started) return
        started = true
        engine.start()
        networkMonitor.start()
        screenOffCoordinator.launch()
        registerScreenListener(appContext, engine::onScreenOn, engine::onScreenOff)
        watchForProblems()
    }

    /** Switches fine volume steps on or off, e.g. from the Quick Settings tile. */
    fun setMainSwitch(enabled: Boolean) {
        appScope.launch { settingsRepository.setEnabled(enabled) }
    }

    /** Posts a one-time notification when FIVOLA stops working, and removes it once all is well again. */
    private fun watchForProblems() {
        appScope.launch {
            var previous: EngineState.Permissions? = null
            engine.state.map { it.permissions }.distinctUntilChanged().collect { permissions ->
                previous?.let { before -> ProblemDetector.detect(before, permissions)?.let(problemNotifier::notify) }
                if (permissions.complete && permissions.keyServiceRunning) problemNotifier.clear()
                previous = permissions
            }
        }
    }

    /** Re-reads permissions that can change outside the app (system settings). */
    fun refreshPermissions() {
        engine.onPermissionsChanged(readSystemPermissions(appContext))
        spotifySessionMonitor.refresh()
    }
}
