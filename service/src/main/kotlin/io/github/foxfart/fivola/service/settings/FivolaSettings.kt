// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.settings

import io.github.foxfart.fivola.core.RepeatSettings
import io.github.foxfart.fivola.core.SpeakerMaximums
import io.github.foxfart.fivola.core.VolumeSettings

/** The user's settings. The defaults are what a fresh installation starts with. */
data class FivolaSettings(
    /** Main switch. When off, the volume keys always work as usual. */
    val enabled: Boolean = true,
    /** Step size per key press, and the maximum volume of speakers without their own maximum. */
    val volume: VolumeSettings = VolumeSettings(),
    /** Speakers with their own maximum volume, by player id. */
    val speakerLimits: Map<Int, SpeakerLimit> = emptyMap(),
    /** How fast the volume changes while a key is held. */
    val repeat: RepeatSettings = RepeatSettings(),
    /** Manually configured HEOS device address; null means automatic discovery. */
    val manualHost: String? = null,
    /** Small on-screen hint with target and level while the volume changes. */
    val onScreenHint: Boolean = true,
    /** Whether that hint is light or dark. */
    val hintColors: HintColors = HintColors.CONTRAST,
    /** Short vibration per step. */
    val vibration: Boolean = false,
    /**
     * Own remote-volume media session, so the keys also reach FIVOLA with the screen off
     * (Android does not pass them to accessibility services then).
     */
    val screenOffSession: Boolean = true,
    /** Light, dark or like the device. Applies to the app's screens, not to the on-screen hint. */
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /** True once the user finished or skipped the setup flow. */
    val onboardingCompleted: Boolean = false,
    /** Shows the developer screen in the settings. */
    val developerMode: Boolean = false,
) {
    val speakerMaximums: SpeakerMaximums
        get() = SpeakerMaximums(volume.maxLevel, speakerLimits.mapValues { it.value.maxLevel })

    companion object {
        val STEP_RANGE = 1..10
        val MAX_LEVEL_RANGE = 0..100
        val REPEAT_INTERVAL_RANGE_MS = 50L..1_000L
        val REPEAT_DELAY_RANGE_MS = 200L..1_000L
    }
}
