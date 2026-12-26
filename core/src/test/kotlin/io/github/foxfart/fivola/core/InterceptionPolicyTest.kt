// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.core

import io.github.foxfart.fivola.core.Scenarios.LIVING_ROOM
import io.github.foxfart.fivola.core.Scenarios.spotifyOn
import io.github.foxfart.fivola.core.Scenarios.spotifyRemote
import io.github.foxfart.fivola.core.Scenarios.system
import org.junit.Assert.assertEquals
import org.junit.Test

class InterceptionPolicyTest {

    private val heos = system(spotifyOn(LIVING_ROOM), volumes = mapOf(LIVING_ROOM to 12))

    private fun decide(
        enabled: Boolean = true,
        spotify: SpotifyStatus = spotifyRemote(),
        connected: Boolean = true,
        state: io.github.foxfart.fivola.heos.HeosSystemState = heos,
        unreachable: VolumeTarget? = null,
    ) = InterceptionPolicy.decide(
        InterceptionInput(enabled, spotify, connected, TargetResolver().resolve(spotify, state), unreachable, maxLevel = 40),
    )

    @Test
    fun interceptsSpotifyConnectOnHeos() {
        assertEquals(Decision.Intercept(VolumeTarget.Player(LIVING_ROOM, "Living room"), 12, maxLevel = 40), decide())
    }

    @Test
    fun passesThroughWhenDisabled() {
        assertEquals(Decision.PassThrough(Decision.Reason.DISABLED), decide(enabled = false))
    }

    @Test
    fun passesThroughForLocalPlayback() {
        assertEquals(
            Decision.PassThrough(Decision.Reason.SPOTIFY_NOT_REMOTE),
            decide(spotify = SpotifyStatus.Local(PlaybackStatus.PLAYING, Scenarios.song)),
        )
        assertEquals(Decision.PassThrough(Decision.Reason.SPOTIFY_NOT_REMOTE), decide(spotify = SpotifyStatus.Inactive))
    }

    @Test
    fun passesThroughWithoutHeosConnection() {
        assertEquals(Decision.PassThrough(Decision.Reason.HEOS_NOT_CONNECTED), decide(connected = false))
        assertEquals(
            Decision.PassThrough(Decision.Reason.HEOS_NOT_CONNECTED),
            decide(state = system(spotifyOn(LIVING_ROOM), synced = false)),
        )
    }

    @Test
    fun passesThroughWithoutTarget() {
        assertEquals(Decision.PassThrough(Decision.Reason.NO_TARGET), decide(state = system()))
    }

    @Test
    fun passesThroughWhileTheTargetIsUnreachable() {
        assertEquals(
            Decision.PassThrough(Decision.Reason.TARGET_UNREACHABLE),
            decide(unreachable = VolumeTarget.Player(LIVING_ROOM, "Living room")),
        )
    }

    @Test
    fun anotherUnreachableSpeakerDoesNotMatter() {
        assertEquals(
            Decision.Intercept(VolumeTarget.Player(LIVING_ROOM, "Living room"), 12, maxLevel = 40),
            decide(unreachable = VolumeTarget.Player(Scenarios.OFFICE, "Office")),
        )
    }

    @Test
    fun passesThroughWhenAmbiguous() {
        assertEquals(
            Decision.PassThrough(Decision.Reason.AMBIGUOUS_TARGET),
            decide(state = system(spotifyOn(LIVING_ROOM), spotifyOn(Scenarios.OFFICE))),
        )
    }
}
