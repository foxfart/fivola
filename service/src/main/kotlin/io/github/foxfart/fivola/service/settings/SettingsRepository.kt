// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Reads and changes the user's settings. ViewModels depend on this, not on the storage. */
interface SettingsStore {
    val settings: Flow<FivolaSettings>

    suspend fun setEnabled(enabled: Boolean)
    suspend fun setStep(step: Int)
    suspend fun setMaxLevel(level: Int)

    /** Gives the speaker with the player id [pid] its own maximum volume. */
    suspend fun setSpeakerLimit(pid: Int, limit: SpeakerLimit)

    /** The common maximum volume applies to this speaker again. */
    suspend fun removeSpeakerLimit(pid: Int)
    suspend fun setRepeat(initialDelayMs: Long, intervalMs: Long)
    suspend fun setManualHost(host: String?)
    suspend fun setOnScreenHint(on: Boolean)
    suspend fun setHintColors(colors: HintColors)
    suspend fun setVibration(on: Boolean)
    suspend fun setScreenOffSession(on: Boolean)
    suspend fun setThemeMode(mode: ThemeMode)
    suspend fun setOnboardingCompleted(completed: Boolean)
    suspend fun setDeveloperMode(on: Boolean)
}

/**
 * Persistent user settings in a Preferences DataStore. Values are checked when read (numbers are
 * also clamped when written), so the file can never produce an invalid setting. A stored HEOS
 * address that is not valid counts as not set, an unknown theme mode or hint colour as the default,
 * and a speaker limit that is not valid is left out.
 */
class SettingsRepository(private val dataStore: DataStore<Preferences>) : SettingsStore {

    override val settings: Flow<FivolaSettings> = dataStore.data.map { it.toSettings() }.distinctUntilChanged()

    /** The manual HEOS address only; emits again only when it changes. */
    val manualHost: Flow<String?> = settings.map { it.manualHost }.distinctUntilChanged()

    override suspend fun setEnabled(enabled: Boolean) = edit { it[ENABLED] = enabled }

    override suspend fun setStep(step: Int) = edit { it[STEP] = step.coerceIn(FivolaSettings.STEP_RANGE) }

    override suspend fun setMaxLevel(level: Int) = edit { it[MAX_LEVEL] = level.coerceIn(FivolaSettings.MAX_LEVEL_RANGE) }

    override suspend fun setSpeakerLimit(pid: Int, limit: SpeakerLimit) = edit { prefs ->
        val value = limit.copy(maxLevel = limit.maxLevel.coerceIn(FivolaSettings.MAX_LEVEL_RANGE))
        val limits = SpeakerLimit.decode(prefs[SPEAKER_LIMITS].orEmpty())
        prefs[SPEAKER_LIMITS] = SpeakerLimit.encode(limits + (pid to value))
    }

    override suspend fun removeSpeakerLimit(pid: Int) = edit { prefs ->
        val limits = SpeakerLimit.decode(prefs[SPEAKER_LIMITS].orEmpty())
        prefs[SPEAKER_LIMITS] = SpeakerLimit.encode(limits - pid)
    }

    override suspend fun setRepeat(initialDelayMs: Long, intervalMs: Long) = edit {
        it[REPEAT_DELAY] = initialDelayMs.coerceIn(FivolaSettings.REPEAT_DELAY_RANGE_MS)
        it[REPEAT_INTERVAL] = intervalMs.coerceIn(FivolaSettings.REPEAT_INTERVAL_RANGE_MS)
    }

    override suspend fun setManualHost(host: String?) = edit { prefs ->
        val value = host?.trim().orEmpty()
        if (value.isEmpty()) prefs.remove(MANUAL_HOST) else prefs[MANUAL_HOST] = value
    }

    override suspend fun setOnScreenHint(on: Boolean) = edit { it[ON_SCREEN_HINT] = on }

    override suspend fun setHintColors(colors: HintColors) = edit { it[HINT_COLORS] = colors.name }

    override suspend fun setVibration(on: Boolean) = edit { it[VIBRATION] = on }

    override suspend fun setScreenOffSession(on: Boolean) = edit { it[SCREEN_OFF_SESSION] = on }

    override suspend fun setThemeMode(mode: ThemeMode) = edit { it[THEME_MODE] = mode.name }

    override suspend fun setOnboardingCompleted(completed: Boolean) = edit { it[ONBOARDING_COMPLETED] = completed }

    override suspend fun setDeveloperMode(on: Boolean) = edit { it[DEVELOPER_MODE] = on }

    private suspend fun edit(block: (MutablePreferences) -> Unit) {
        dataStore.edit { block(it) }
    }

    private fun Preferences.toSettings(): FivolaSettings {
        val defaults = FivolaSettings()
        return FivolaSettings(
            enabled = this[ENABLED] ?: defaults.enabled,
            volume = defaults.volume.copy(
                step = (this[STEP] ?: defaults.volume.step).coerceIn(FivolaSettings.STEP_RANGE),
                maxLevel = (this[MAX_LEVEL] ?: defaults.volume.maxLevel).coerceIn(FivolaSettings.MAX_LEVEL_RANGE),
            ),
            speakerLimits = SpeakerLimit.decode(this[SPEAKER_LIMITS].orEmpty()),
            repeat = defaults.repeat.copy(
                initialDelayMs = (this[REPEAT_DELAY] ?: defaults.repeat.initialDelayMs)
                    .coerceIn(FivolaSettings.REPEAT_DELAY_RANGE_MS),
                intervalMs = (this[REPEAT_INTERVAL] ?: defaults.repeat.intervalMs)
                    .coerceIn(FivolaSettings.REPEAT_INTERVAL_RANGE_MS),
            ),
            manualHost = this[MANUAL_HOST]?.takeIf(ManualHost::isValid),
            onScreenHint = this[ON_SCREEN_HINT] ?: defaults.onScreenHint,
            hintColors = HintColors.entries.find { it.name == this[HINT_COLORS] } ?: defaults.hintColors,
            vibration = this[VIBRATION] ?: defaults.vibration,
            screenOffSession = this[SCREEN_OFF_SESSION] ?: defaults.screenOffSession,
            themeMode = ThemeMode.entries.find { it.name == this[THEME_MODE] } ?: defaults.themeMode,
            onboardingCompleted = this[ONBOARDING_COMPLETED] ?: defaults.onboardingCompleted,
            developerMode = this[DEVELOPER_MODE] ?: defaults.developerMode,
        )
    }

    companion object {
        /** Creates the repository on the app's settings file. Call once per process. */
        fun create(context: Context): SettingsRepository = SettingsRepository(
            PreferenceDataStoreFactory.create(corruptionHandler = resetWhenDamaged) {
                context.preferencesDataStoreFile("settings")
            },
        )

        /** Replaces a file that cannot be read any more by an empty one, i.e. the default settings. */
        internal val resetWhenDamaged = ReplaceFileCorruptionHandler { emptyPreferences() }

        private val ENABLED = booleanPreferencesKey("enabled")
        private val STEP = intPreferencesKey("step")
        private val MAX_LEVEL = intPreferencesKey("max_level")
        private val SPEAKER_LIMITS = stringSetPreferencesKey("speaker_limits")
        private val REPEAT_DELAY = longPreferencesKey("repeat_delay_ms")
        private val REPEAT_INTERVAL = longPreferencesKey("repeat_interval_ms")
        private val MANUAL_HOST = stringPreferencesKey("manual_host")
        private val ON_SCREEN_HINT = booleanPreferencesKey("on_screen_hint")
        private val HINT_COLORS = stringPreferencesKey("hint_colors")
        private val VIBRATION = booleanPreferencesKey("vibration")
        private val SCREEN_OFF_SESSION = booleanPreferencesKey("screen_off_session")
        private val THEME_MODE = stringPreferencesKey("theme_mode")
        private val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        private val DEVELOPER_MODE = booleanPreferencesKey("developer_mode")
    }
}
