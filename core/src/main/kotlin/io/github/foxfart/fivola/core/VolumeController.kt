// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

enum class VolumeDirection { UP, DOWN }

data class VolumeSettings(
    /** Volume change per key press (HEOS scale 0..100). */
    val step: Int = 1,
    /** Upper limit the app never exceeds (hearing protection). */
    val maxLevel: Int = 100,
) {
    init {
        require(step in 1..10) { "step must be 1..10" }
        require(maxLevel in 0..100) { "maxLevel must be 0..100" }
    }
}

/** Emitted for every key press handled and every failure, e.g. for on-screen feedback. */
sealed interface VolumeFeedback {
    /**
     * A key press was handled: the volume is heading from [previousLevel] to [level]. Both are
     * equal when the press changed nothing (already at the maximum, or at 0).
     */
    data class Changed(
        val target: VolumeTarget,
        val level: Int,
        val atLimit: Boolean,
        val previousLevel: Int = level,
        /** The maximum that applied to this press. */
        val maxLevel: Int = 100,
    ) : VolumeFeedback {
        /** True if the press moved the volume; false at the maximum (or above it) and at 0. */
        val moved: Boolean get() = level != previousLevel
    }
    data class Failed(val target: VolumeTarget, val error: Throwable) : VolumeFeedback
}

/**
 * Turns volume key presses into absolute `set_volume` commands.
 *
 * - Keeps the level it is heading for locally, so fast presses build on each other instead of
 *   on a stale value from the device.
 * - Sends at most one command at a time and always the latest wanted level: presses that come
 *   in while a command is under way are merged.
 * - While a burst is active, levels reported by the device are ignored (they are mostly echoes
 *   of our own commands). After [quietPeriodMs] without presses the device's level counts again.
 * - Never goes above [VolumeSettings.maxLevel]; if the level is already higher (set elsewhere),
 *   "up" does nothing and "down" goes straight to the maximum.
 */
class VolumeController(
    private val scope: CoroutineScope,
    private val setVolume: suspend (VolumeTarget, Int) -> Unit,
    private val quietPeriodMs: Long = 1_500,
) {
    private val _feedback = MutableSharedFlow<VolumeFeedback>(extraBufferCapacity = 16)
    val feedback: SharedFlow<VolumeFeedback> = _feedback.asSharedFlow()

    private val lock = Any()
    private var target: VolumeTarget? = null
    private var wanted: Int? = null
    private var sent: Int? = null
    private var sender: Job? = null
    /** True while a send loop owns the sending; changed only under [lock]. */
    private var sending = false
    private var quietTimer: Job? = null

    /**
     * Handles one key press for [target], whose last known level is [knownLevel].
     * Returns the change, with the level the controller is now heading for.
     */
    fun press(
        direction: VolumeDirection,
        target: VolumeTarget,
        knownLevel: Int,
        settings: VolumeSettings,
    ): VolumeFeedback.Changed {
        val level: Int
        val base: Int
        synchronized(lock) {
            if (target != this.target) {
                sender?.cancel()
                sending = false
                this.target = target
                wanted = null
                sent = null
            }
            base = wanted ?: knownLevel
            level = next(base, direction, settings)
            wanted = level
            if (!sending) {
                sending = true
                sender = scope.launch { sendLoop(target) }
            }
            quietTimer?.cancel()
            quietTimer = scope.launch {
                delay(quietPeriodMs)
                synchronized(lock) {
                    if (!sending && this@VolumeController.target == target) {
                        wanted = null
                        sent = null
                    }
                }
            }
        }
        val atLimit = (direction == VolumeDirection.UP && level >= settings.maxLevel) ||
            (direction == VolumeDirection.DOWN && level == 0)
        return VolumeFeedback.Changed(target, level, atLimit, previousLevel = base, maxLevel = settings.maxLevel)
            .also { _feedback.tryEmit(it) }
    }

    /** Forgets the current burst, e.g. when interception stops. */
    fun reset() = synchronized(lock) {
        sender?.cancel()
        sending = false
        quietTimer?.cancel()
        target = null
        wanted = null
        sent = null
    }

    private suspend fun sendLoop(target: VolumeTarget) {
        while (true) {
            val level = synchronized(lock) {
                val w = wanted
                if (this.target != target || w == null || w == sent) {
                    if (this.target == target) sending = false
                    return
                }
                w
            }
            try {
                setVolume(target, level)
                synchronized(lock) { if (this.target == target) sent = level }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                synchronized(lock) {
                    if (this.target == target) {
                        wanted = null
                        sent = null
                        sending = false
                    }
                }
                _feedback.tryEmit(VolumeFeedback.Failed(target, e))
                return
            }
        }
    }

    internal companion object {
        fun next(base: Int, direction: VolumeDirection, s: VolumeSettings): Int = when (direction) {
            VolumeDirection.UP -> if (base >= s.maxLevel) base else (base + s.step).coerceAtMost(s.maxLevel)
            VolumeDirection.DOWN -> (base - s.step).coerceIn(0, s.maxLevel)
        }
    }
}
