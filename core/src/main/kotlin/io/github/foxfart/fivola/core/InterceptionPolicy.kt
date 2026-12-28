// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.core

/** Everything the decision depends on, as plain values. */
data class InterceptionInput(
    val enabled: Boolean,
    val spotify: SpotifyStatus,
    val heosConnected: Boolean,
    val resolution: Resolution,
    /** A speaker or group that did not answer the last volume command; keys for it pass through. */
    val unreachableTarget: VolumeTarget? = null,
    /** The highest level that may be set on the target, see [MaxLevelResolver]. */
    val maxLevel: Int,
)

sealed interface Decision {
    /** Set the volume of [target], but never above [maxLevel]. */
    data class Intercept(val target: VolumeTarget, val currentVolume: Int?, val maxLevel: Int) : Decision
    data class PassThrough(val reason: Reason) : Decision

    enum class Reason {
        DISABLED,
        SPOTIFY_NOT_REMOTE,
        HEOS_NOT_CONNECTED,
        NO_TARGET,
        AMBIGUOUS_TARGET,
        VOLUME_UNKNOWN,

        /** The target did not answer the last volume command and is not back yet. */
        TARGET_UNREACHABLE,
    }
}

/**
 * Pure decision: intercept a volume key or pass it on unchanged.
 * Passing through is the default whenever anything is unclear.
 */
object InterceptionPolicy {

    fun decide(input: InterceptionInput): Decision {
        if (!input.enabled) return pass(Decision.Reason.DISABLED)
        if (input.spotify !is SpotifyStatus.Remote) return pass(Decision.Reason.SPOTIFY_NOT_REMOTE)
        if (!input.heosConnected) return pass(Decision.Reason.HEOS_NOT_CONNECTED)
        return when (val r = input.resolution) {
            is Resolution.Found -> when {
                r.target == input.unreachableTarget -> pass(Decision.Reason.TARGET_UNREACHABLE)
                r.volume == null -> pass(Decision.Reason.VOLUME_UNKNOWN)
                else -> Decision.Intercept(r.target, r.volume, input.maxLevel)
            }
            is Resolution.NotFound -> when (r.reason) {
                Resolution.Reason.SPOTIFY_NOT_REMOTE -> pass(Decision.Reason.SPOTIFY_NOT_REMOTE)
                Resolution.Reason.HEOS_NOT_SYNCED -> pass(Decision.Reason.HEOS_NOT_CONNECTED)
                Resolution.Reason.NO_SPOTIFY_PLAYER -> pass(Decision.Reason.NO_TARGET)
                Resolution.Reason.AMBIGUOUS -> pass(Decision.Reason.AMBIGUOUS_TARGET)
            }
        }
    }

    private fun pass(reason: Decision.Reason) = Decision.PassThrough(reason)
}
