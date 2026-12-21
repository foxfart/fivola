// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.keys

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.PowerManager
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import io.github.foxfart.fivola.core.VolumeDirection
import io.github.foxfart.fivola.core.VolumeFeedback
import io.github.foxfart.fivola.service.EngineProvider
import io.github.foxfart.fivola.service.feedback.StepVibrator
import io.github.foxfart.fivola.service.feedback.VolumeHintOverlay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Accessibility service that only filters key events (see res/xml/volume_key_service.xml:
 * no window content, no accessibility events). Volume keys go to the
 * [io.github.foxfart.fivola.service.engine.InterceptionEngine]; everything else passes untouched.
 */
class VolumeKeyService : AccessibilityService() {

    private val provider get() = application as EngineProvider
    private var scope: CoroutineScope? = null
    private var overlay: VolumeHintOverlay? = null

    override fun onServiceConnected() {
        val provider = provider
        val engine = provider.engine
        provider.startEngine()
        engine.onKeyServiceRunning(true)
        provider.refreshPermissions()

        val hint = VolumeHintOverlay(this).also { overlay = it }
        val power = getSystemService(PowerManager::class.java)
        val vibrator = StepVibrator(this)
        scope?.cancel()
        scope = MainScope().also { s ->
            s.launch {
                engine.feedback.collect { f ->
                    val settings = engine.settings.value
                    // With the screen off there is nobody to see the hint.
                    val screenOn = power?.isInteractive != false
                    when (f) {
                        is VolumeFeedback.Changed -> {
                            if (screenOn && settings.onScreenHint) {
                                hint.show(
                                    targetName = f.target.name.trim(),
                                    level = f.level,
                                    maxLevel = settings.volume.maxLevel,
                                    atLimit = f.atLimit,
                                    colors = settings.hintColors,
                                )
                            }
                            val blocked = f.atLimit && f.level == f.previousLevel && f.level > 0
                            when {
                                blocked -> vibrator.limit()
                                settings.vibration -> vibrator.tick()
                            }
                        }
                        is VolumeFeedback.Failed -> if (screenOn) hint.showUnreachable(settings.hintColors)
                    }
                }
            }
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val direction = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> VolumeDirection.UP
            KeyEvent.KEYCODE_VOLUME_DOWN -> VolumeDirection.DOWN
            else -> return false
        }
        val engine = provider.engine
        return when (event.action) {
            KeyEvent.ACTION_DOWN -> engine.onVolumeKeyDown(direction, event.repeatCount)
            KeyEvent.ACTION_UP -> engine.onVolumeKeyUp(direction)
            else -> false
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = provider.engine.releaseKeys()

    override fun onUnbind(intent: Intent?): Boolean {
        // Read the settings first, so a service switched off by the user is not taken for a crash.
        provider.refreshPermissions()
        provider.engine.onKeyServiceRunning(false)
        stopFeedback()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        stopFeedback()
        super.onDestroy()
    }

    private fun stopFeedback() {
        scope?.cancel()
        scope = null
        overlay?.remove()
        overlay = null
    }
}
