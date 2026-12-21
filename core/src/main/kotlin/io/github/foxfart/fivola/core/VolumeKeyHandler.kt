// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RepeatSettings(
    /** Delay before holding a key starts repeating. */
    val initialDelayMs: Long = 400,
    /** Interval between repeated steps while the key is held. */
    val intervalMs: Long = 120,
)

/** One handled key press, for the developer screen's key log. */
data class KeyLogEntry(val timeMs: Long, val direction: VolumeDirection, val decision: Decision, val level: Int?)

/**
 * Decides per volume key press whether to consume it and drives the [VolumeController].
 *
 * The decision is made once, on the first key-down. A key that was passed through stays passed
 * through until it is released, and a key that was intercepted stays intercepted (its key-up and
 * the system's own repeat events are consumed too), so the system never sees half a key press.
 *
 * Everything here must be fast and non-blocking: it runs on the thread that delivers key events.
 */
class VolumeKeyHandler(
    private val scope: CoroutineScope,
    private val controller: VolumeController,
    private val decide: () -> Decision,
    private val volumeSettings: () -> VolumeSettings,
    private val repeatSettings: () -> RepeatSettings = { RepeatSettings() },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val held = mutableMapOf<VolumeDirection, Job>()

    private val _log = MutableStateFlow<List<KeyLogEntry>>(emptyList())
    val log: StateFlow<List<KeyLogEntry>> = _log.asStateFlow()

    /** Returns true if the event is consumed (not passed to the system). */
    fun onKeyDown(direction: VolumeDirection, repeatCount: Int): Boolean {
        if (repeatCount > 0 || direction in held) return direction in held
        val decision = decide()
        if (decision !is Decision.Intercept) {
            record(direction, decision, null)
            return false
        }
        val level = step(direction, decision)
        record(direction, decision, level)
        held[direction] = scope.launch { repeatWhileHeld(direction) }
        return true
    }

    fun onKeyUp(direction: VolumeDirection): Boolean {
        val job = held.remove(direction) ?: return false
        job.cancel()
        return true
    }

    /** Cancels running repeats, e.g. when the service is shut down. */
    fun releaseAll() {
        held.values.forEach { it.cancel() }
        held.clear()
    }

    private suspend fun repeatWhileHeld(direction: VolumeDirection) {
        val repeat = repeatSettings()
        delay(repeat.initialDelayMs)
        while (true) {
            val decision = decide()
            if (decision !is Decision.Intercept) return // e.g. connection lost: stop, keep consuming until release
            step(direction, decision)
            delay(repeat.intervalMs)
        }
    }

    private fun step(direction: VolumeDirection, decision: Decision.Intercept): Int =
        controller.press(direction, decision.target, decision.currentVolume ?: 0, volumeSettings())

    private fun record(direction: VolumeDirection, decision: Decision, level: Int?) {
        _log.update { (it + KeyLogEntry(clock(), direction, decision, level)).takeLast(MAX_LOG) }
    }

    private companion object {
        const val MAX_LOG = 50
    }
}
