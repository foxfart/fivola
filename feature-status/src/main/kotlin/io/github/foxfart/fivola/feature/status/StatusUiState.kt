// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.feature.status

import io.github.foxfart.fivola.core.Decision
import io.github.foxfart.fivola.core.PlaybackStatus
import io.github.foxfart.fivola.core.SpotifyStatus
import io.github.foxfart.fivola.core.VolumeTarget
import io.github.foxfart.fivola.heos.HeosConnector
import io.github.foxfart.fivola.service.engine.EngineState

/** Everything the start screen shows. */
data class StatusUiState(
    val card: StatusCard,
    val enabled: Boolean,
    val step: Int,
) {
    /** The selected step button, or null when the step was set to another value in the settings. */
    val selectedPreset: Int? get() = step.takeIf { it in STEP_PRESETS }

    companion object {
        /** Step sizes offered directly on the start screen. */
        val STEP_PRESETS = listOf(1, 2, 3, 5)
    }
}

/** The large status card at the top of the start screen. */
sealed interface StatusCard {

    /** The volume keys currently control a speaker or group. */
    data class Active(
        val targetName: String,
        /** Number of speakers in the group, or null for a single speaker. */
        val groupSize: Int?,
        val volume: Int,
        /**
         * The maximum volume from the settings, also the upper end of the slider. A speaker turned
         * up elsewhere can be louder.
         */
        val maxVolume: Int,
        val title: String?,
        val artist: String?,
    ) : StatusCard

    /** Everything works, but there is nothing to control right now. */
    data class Ready(val reason: ReadyReason) : StatusCard

    /** Something keeps FIVOLA from working. */
    data class Problem(val kind: ProblemKind, val missing: MissingPermission? = null) : StatusCard
}

enum class ReadyReason {
    /** Spotify is not active or plays on the phone itself. */
    WAITING_FOR_SPOTIFY,

    /** Spotify Connect plays on a device that is not part of HEOS. */
    PLAYS_ELSEWHERE,

    /** Spotify Connect is in use, but nothing plays right now. */
    PAUSED,

    /** Several speakers play the same track. */
    AMBIGUOUS,

    /** The main switch is off. */
    OFF,

    /** Spotify Connect plays, the connection to HEOS is being set up. */
    CONNECTING,
}

enum class ProblemKind {
    NO_WIFI,
    NO_SPEAKERS,
    SETUP_INCOMPLETE,
    KEY_SERVICE_NOT_RUNNING,
    CONNECTION_LOST,
    SPEAKER_UNREACHABLE,
}

enum class MissingPermission { LOCAL_NETWORK, NOTIFICATION_ACCESS, KEY_SERVICE }

/** Turns the engine state into what the start screen shows. The order of the checks is the priority. */
object StatusMapper {

    fun map(state: EngineState): StatusUiState = StatusUiState(
        card = card(state),
        enabled = state.settings.enabled,
        step = state.settings.volume.step,
    )

    private fun card(state: EngineState): StatusCard {
        val p = state.permissions
        val decision = state.decision
        return when {
            !state.settings.enabled -> StatusCard.Ready(ReadyReason.OFF)
            !p.localNetworkOk -> StatusCard.Problem(ProblemKind.SETUP_INCOMPLETE, MissingPermission.LOCAL_NETWORK)
            !p.notificationAccess ->
                StatusCard.Problem(ProblemKind.SETUP_INCOMPLETE, MissingPermission.NOTIFICATION_ACCESS)
            !p.keyServiceEnabled -> StatusCard.Problem(ProblemKind.SETUP_INCOMPLETE, MissingPermission.KEY_SERVICE)
            !p.keyServiceRunning -> StatusCard.Problem(ProblemKind.KEY_SERVICE_NOT_RUNNING)
            !state.onLocalNetwork -> StatusCard.Problem(ProblemKind.NO_WIFI)
            state.heosDevice is HeosConnector.Status.NoDeviceFound -> StatusCard.Problem(ProblemKind.NO_SPEAKERS)
            state.speakerUnreachable -> StatusCard.Problem(ProblemKind.SPEAKER_UNREACHABLE)
            state.connectionLost && state.spotify is SpotifyStatus.Remote ->
                StatusCard.Problem(ProblemKind.CONNECTION_LOST)
            decision is Decision.Intercept -> active(state, decision)
            decision is Decision.PassThrough -> StatusCard.Ready(
                when (decision.reason) {
                    Decision.Reason.DISABLED -> ReadyReason.OFF
                    Decision.Reason.SPOTIFY_NOT_REMOTE -> ReadyReason.WAITING_FOR_SPOTIFY
                    Decision.Reason.NO_TARGET -> noTarget(state.spotify)
                    Decision.Reason.AMBIGUOUS_TARGET -> ReadyReason.AMBIGUOUS
                    Decision.Reason.HEOS_NOT_CONNECTED, Decision.Reason.VOLUME_UNKNOWN -> ReadyReason.CONNECTING
                    // Shown as a problem above; here only for completeness.
                    Decision.Reason.TARGET_UNREACHABLE -> ReadyReason.CONNECTING
                },
            )
            else -> StatusCard.Ready(ReadyReason.WAITING_FOR_SPOTIFY)
        }
    }

    /**
     * No HEOS speaker plays Spotify. That means another device only while Spotify really plays:
     * a speaker whose playback is paused does not count as playing either.
     */
    private fun noTarget(spotify: SpotifyStatus): ReadyReason =
        when ((spotify as? SpotifyStatus.Remote)?.playback) {
            PlaybackStatus.PAUSED, PlaybackStatus.STOPPED -> ReadyReason.PAUSED
            else -> ReadyReason.PLAYS_ELSEWHERE
        }

    private fun active(state: EngineState, decision: Decision.Intercept): StatusCard.Active {
        val target = decision.target
        val volume = decision.currentVolume ?: 0
        val groupSize = (target as? VolumeTarget.Group)?.let { g -> state.heos.groups[g.gid]?.members?.size ?: 2 }
        val metadata = (state.spotify as? SpotifyStatus.Remote)?.metadata
        return StatusCard.Active(
            targetName = target.name.trim(),
            groupSize = groupSize,
            volume = volume,
            maxVolume = state.settings.volume.maxLevel,
            title = metadata?.title,
            artist = metadata?.artist,
        )
    }
}
