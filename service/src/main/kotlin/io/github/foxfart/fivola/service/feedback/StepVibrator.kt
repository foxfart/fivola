// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.feedback

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/** Haptic feedback for volume steps. */
class StepVibrator(private val context: Context) {

    /** Short tick for one step. */
    fun tick() = vibrate(heavy = false)

    /** A distinct, stronger tick: the press changed nothing because the maximum is reached. */
    fun limit() = vibrate(heavy = true)

    private fun vibrate(heavy: Boolean) {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION") // VibratorManager exists only from Android 12 on.
            context.getSystemService(Vibrator::class.java)
        } ?: return
        val effect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            VibrationEffect.createPredefined(if (heavy) VibrationEffect.EFFECT_DOUBLE_CLICK else VibrationEffect.EFFECT_CLICK)
        } else {
            VibrationEffect.createOneShot(if (heavy) FALLBACK_LIMIT_MS else FALLBACK_TICK_MS, VibrationEffect.DEFAULT_AMPLITUDE)
        }
        // Android drops vibrations from apps that are not in the foreground unless they carry an
        // allowed usage. The volume keys are handled by the accessibility service, so it uses the
        // accessibility usage (without it, nothing vibrated on a Pixel 8a).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ACCESSIBILITY))
        } else {
            @Suppress("DEPRECATION") // Replaced by VibrationAttributes on Android 13.
            vibrator.vibrate(
                effect,
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY).build(),
            )
        }
    }

    private companion object {
        const val FALLBACK_TICK_MS = 20L
        const val FALLBACK_LIMIT_MS = 60L
    }
}
