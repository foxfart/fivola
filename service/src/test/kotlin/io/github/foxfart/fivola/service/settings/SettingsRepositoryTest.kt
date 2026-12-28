// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.settings

import androidx.datastore.core.DataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsRepositoryTest {

    private fun repository() = SettingsRepository(InMemoryPreferencesDataStore())

    @Test
    fun `fresh installation has the default settings`() = runTest {
        val settings = repository().settings.first()

        assertEquals(FivolaSettings(), settings)
        assertTrue(settings.enabled)
        assertEquals(1, settings.volume.step)
        assertEquals(100, settings.volume.maxLevel)
        assertEquals(120L, settings.repeat.intervalMs)
        assertEquals(400L, settings.repeat.initialDelayMs)
        assertFalse(settings.onboardingCompleted)
        assertFalse(settings.developerMode)
        assertTrue(settings.onScreenHint)
        assertEquals(HintColors.CONTRAST, settings.hintColors)
        assertFalse(settings.vibration)
        assertTrue(settings.screenOffSession)
        assertEquals(ThemeMode.SYSTEM, settings.themeMode)
        assertNull(settings.manualHost)
    }

    @Test
    fun `stores every setting`() = runTest {
        val repo = repository()
        repo.setEnabled(false)
        repo.setStep(3)
        repo.setMaxLevel(60)
        repo.setRepeat(initialDelayMs = 500, intervalMs = 200)
        repo.setManualHost(" 192.168.1.20 ")
        repo.setOnScreenHint(false)
        repo.setHintColors(HintColors.DARK)
        repo.setVibration(true)
        repo.setScreenOffSession(false)
        repo.setThemeMode(ThemeMode.DARK)
        repo.setOnboardingCompleted(true)
        repo.setDeveloperMode(true)

        val s = repo.settings.first()
        assertFalse(s.enabled)
        assertEquals(3, s.volume.step)
        assertEquals(60, s.volume.maxLevel)
        assertEquals(500L, s.repeat.initialDelayMs)
        assertEquals(200L, s.repeat.intervalMs)
        assertEquals("192.168.1.20", s.manualHost)
        assertFalse(s.onScreenHint)
        assertEquals(HintColors.DARK, s.hintColors)
        assertTrue(s.vibration)
        assertFalse(s.screenOffSession)
        assertEquals(ThemeMode.DARK, s.themeMode)
        assertTrue(s.onboardingCompleted)
        assertTrue(s.developerMode)
    }

    @Test
    fun `clamps values to their valid ranges`() = runTest {
        val repo = repository()
        repo.setStep(50)
        repo.setMaxLevel(-5)
        repo.setRepeat(initialDelayMs = 5_000, intervalMs = 5)

        val s = repo.settings.first()
        assertEquals(10, s.volume.step)
        assertEquals(0, s.volume.maxLevel)
        assertEquals(50L, s.repeat.intervalMs)
        assertEquals(1_000L, s.repeat.initialDelayMs)
    }

    @Test
    fun `stores, changes and removes the maximum of single speakers`() = runTest {
        val repo = repository()
        repo.setSpeakerLimit(1, SpeakerLimit("Living room", 40))
        repo.setSpeakerLimit(-2, SpeakerLimit("Kitchen: left", 300))
        repo.setSpeakerLimit(1, SpeakerLimit("Living room", 45))
        assertEquals(
            mapOf(1 to SpeakerLimit("Living room", 45), -2 to SpeakerLimit("Kitchen: left", 100)),
            repo.settings.first().speakerLimits,
        )

        repo.removeSpeakerLimit(-2)
        assertEquals(mapOf(1 to SpeakerLimit("Living room", 45)), repo.settings.first().speakerLimits)
    }

    @Test
    fun `stored speaker limits that are not valid are left out`() = runTest {
        val store = InMemoryPreferencesDataStore()
        store.edit {
            it[stringSetPreferencesKey("speaker_limits")] =
                setOf("", "1", "2:30", "x:30:Office", "3:101:Office", "4:-1:Office", "5:35:Kitchen")
        }

        assertEquals(mapOf(5 to SpeakerLimit("Kitchen", 35)), SettingsRepository(store).settings.first().speakerLimits)
    }

    @Test
    fun `stored address outside the local network counts as not set`() = runTest {
        val repo = repository()
        repo.setManualHost("8.8.8.8")
        assertNull(repo.manualHost.first())
        assertNull(repo.settings.first().manualHost)

        repo.setManualHost("example.com")
        assertNull(repo.manualHost.first())
    }

    @Test
    fun `unknown stored theme mode counts as the default`() = runTest {
        val store = InMemoryPreferencesDataStore()
        store.edit { it[stringPreferencesKey("theme_mode")] = "SEPIA" }

        assertEquals(ThemeMode.SYSTEM, SettingsRepository(store).settings.first().themeMode)
    }

    @Test
    fun `unknown stored hint colours count as the default`() = runTest {
        val store = InMemoryPreferencesDataStore()
        store.edit { it[stringPreferencesKey("hint_colors")] = "RAINBOW" }

        assertEquals(HintColors.CONTRAST, SettingsRepository(store).settings.first().hintColors)
    }

    @Test
    fun `damaged settings fall back to the defaults and can be changed again`() = runTest {
        val store = DataStoreFactory.create(DamagedStorage(), SettingsRepository.resetWhenDamaged, scope = backgroundScope)
        val repo = SettingsRepository(store)

        assertEquals(FivolaSettings(), repo.settings.first())
        repo.setStep(4)
        assertEquals(4, repo.settings.first().volume.step)
    }

    @Test
    fun `blank manual host means automatic discovery`() = runTest {
        val repo = repository()
        repo.setManualHost("10.0.0.5")
        repo.setManualHost("   ")

        assertNull(repo.manualHost.first())
    }
}
