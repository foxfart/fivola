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
 * A key-up can get lost: when the screen turns off while a key is held, Android delivers the
 * release elsewhere. A held key therefore repeats only while [screenOn], stops as soon as a step
 * changes nothing (maximum or 0), and a new key-down replaces a press that was never released.
 *
 * Everything here must be fast and non-blocking: it runs on the thread that delivers key events.
 *
 * @param screenOn whether key-ups still arrive; checked before every repeated step.
 */
class VolumeKeyHandler(
    private val scope: CoroutineScope,
    private val controller: VolumeController,
    private val decide: () -> Decision,
    private val stepSize: () -> Int,
    private val repeatSettings: () -> RepeatSettings = { RepeatSettings() },
    private val screenOn: () -> Boolean = { true },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** Intercepted keys that were not released yet, with their repeat (null if there is none). */
    private val held = mutableMapOf<VolumeDirection, Job?>()

    private val _log = MutableStateFlow<List<KeyLogEntry>>(emptyList())
    val log: StateFlow<List<KeyLogEntry>> = _log.asStateFlow()

    /** Returns true if the event is consumed (not passed to the system). */
    fun onKeyDown(direction: VolumeDirection, repeatCount: Int): Boolean {
        if (repeatCount > 0) return direction in held
        // A first key-down for a key that still counts as held: its key-up got lost.
        held.remove(direction)?.cancel()
        val decision = decide()
        if (decision !is Decision.Intercept) {
            record(direction, decision, null)
            return false
        }
        val change = step(direction, decision)
        record(direction, decision, change.level)
        held[direction] = if (change.moved) scope.launch { repeatWhileHeld(direction) } else null
        return true
    }

    fun onKeyUp(direction: VolumeDirection): Boolean {
        if (direction !in held) return false
        held.remove(direction)?.cancel()
        return true
    }

    /**
     * Stops repeating without forgetting the held keys, e.g. when the screen turns off. If a
     * key-up still arrives, it is consumed like the key-down before it.
     */
    fun stopRepeating() = held.values.forEach { it?.cancel() }

    /** Cancels running repeats, e.g. when the service is shut down. */
    fun releaseAll() {
        stopRepeating()
        held.clear()
    }

    private suspend fun repeatWhileHeld(direction: VolumeDirection) {
        val repeat = repeatSettings()
        delay(repeat.initialDelayMs)
        while (true) {
            if (!screenOn()) return
            val decision = decide()
            if (decision !is Decision.Intercept) return // e.g. connection lost: stop, keep consuming until release
            if (!step(direction, decision).moved) return
            delay(repeat.intervalMs)
        }
    }

    private fun step(direction: VolumeDirection, decision: Decision.Intercept): VolumeFeedback.Changed =
        controller.press(
            direction,
            decision.target,
            decision.currentVolume ?: 0,
            VolumeSettings(stepSize(), decision.maxLevel),
        )

    private fun record(direction: VolumeDirection, decision: Decision, level: Int?) {
        _log.update { (it + KeyLogEntry(clock(), direction, decision, level)).takeLast(MAX_LOG) }
    }

    private companion object {
        const val MAX_LOG = 50
    }
}
