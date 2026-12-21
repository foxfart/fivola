// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.core

import io.github.foxfart.fivola.core.Scenarios.KITCHEN
import io.github.foxfart.fivola.core.Scenarios.LIVING_ROOM
import io.github.foxfart.fivola.core.Scenarios.OFFICE
import io.github.foxfart.fivola.core.Scenarios.STUDIO
import io.github.foxfart.fivola.core.Scenarios.otherSource
import io.github.foxfart.fivola.core.Scenarios.spotifyOn
import io.github.foxfart.fivola.core.Scenarios.spotifyRemote
import io.github.foxfart.fivola.core.Scenarios.system
import io.github.foxfart.fivola.heos.HeosPlayState
import io.github.foxfart.fivola.heos.HeosSystemState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TargetResolverTest {

    private var now = 0L
    private val resolver = TargetResolver(graceMs = 5_000, clock = { now })

    private val nextSong = TrackMetadata("Next song", "Someone", null)

    private fun resolve(spotify: SpotifyStatus, heos: HeosSystemState) = resolver.resolve(spotify, heos)

    private fun found(r: Resolution) = r as Resolution.Found
    private fun reason(r: Resolution) = (r as Resolution.NotFound).reason

    @Test
    fun singleSpeaker() {
        val r = resolve(spotifyRemote(), system(spotifyOn(LIVING_ROOM), volumes = mapOf(LIVING_ROOM to 12)))
        assertEquals(VolumeTarget.Player(LIVING_ROOM, "Living room"), found(r).target)
        assertEquals(12, found(r).volume)
        assertEquals(Resolution.MatchedBy.METADATA, found(r).matchedBy)
    }

    @Test
    fun groupResolvesToGroupVolume() {
        val heos = system(
            spotifyOn(OFFICE), spotifyOn(KITCHEN),
            groups = mapOf(OFFICE to listOf(OFFICE, KITCHEN)),
            groupVolumes = mapOf(OFFICE to 19),
        )
        val r = found(resolve(spotifyRemote(), heos))
        assertEquals(VolumeTarget.Group(OFFICE, "Office + Kitchen"), r.target)
        assertEquals(19, r.volume)
    }

    @Test
    fun groupMemberStillPausedWhileLeaderPlays() {
        // Seen live: the leader reports "play" before the members.
        val heos = system(
            spotifyOn(OFFICE), spotifyOn(KITCHEN, HeosPlayState.STOP),
            groups = mapOf(OFFICE to listOf(OFFICE, KITCHEN)),
            groupVolumes = mapOf(OFFICE to 13),
        )
        assertEquals(VolumeTarget.Group(OFFICE, "Office + Kitchen"), found(resolve(spotifyRemote(), heos)).target)
    }

    @Test
    fun tidalOnOneSpeakerSpotifyOnAnother() {
        val heos = system(otherSource(KITCHEN, sid = 10), spotifyOn(LIVING_ROOM))
        assertEquals(VolumeTarget.Player(LIVING_ROOM, "Living room"), found(resolve(spotifyRemote(), heos)).target)
    }

    @Test
    fun staleSpotifyDataOnStoppedSpeakerIsIgnored() {
        // Living room still shows the Spotify track after Spotify moved on (state stop).
        val heos = system(spotifyOn(LIVING_ROOM, HeosPlayState.STOP), spotifyOn(OFFICE))
        assertEquals(VolumeTarget.Player(OFFICE, "Office"), found(resolve(spotifyRemote(), heos)).target)
    }

    @Test
    fun metadataPicksTheRightOneOfTwoSpotifyPlayers() {
        // A second Spotify account plays something else on the AVR.
        val heos = system(spotifyOn(LIVING_ROOM), spotifyOn(STUDIO, title = "Another song", artist = "Someone"))
        assertEquals(VolumeTarget.Player(LIVING_ROOM, "Living room"), found(resolve(spotifyRemote(), heos)).target)
    }

    @Test
    fun twoSeparateSpeakersWithSameTrackAreAmbiguous() {
        val heos = system(spotifyOn(LIVING_ROOM), spotifyOn(OFFICE))
        assertEquals(Resolution.Reason.AMBIGUOUS, reason(resolve(spotifyRemote(), heos)))
    }

    @Test
    fun speakerOfAnotherAccountIsNeverTheTarget() {
        // This phone plays to a computer or TV, someone else plays Spotify on the only HEOS speaker.
        val heos = system(spotifyOn(KITCHEN, title = "Another song", artist = "Someone"))
        assertEquals(Resolution.Reason.NO_SPOTIFY_PLAYER, reason(resolve(spotifyRemote(), heos)))
    }

    @Test
    fun pausedPhoneDoesNotTakeOverAnotherAccountsSpeaker() {
        // Even with the same track: while this phone is paused, a playing speaker is someone else's.
        val paused = spotifyRemote(PlaybackStatus.PAUSED)
        val other = spotifyOn(KITCHEN, title = "Another song", artist = "Someone")
        assertEquals(Resolution.Reason.NO_SPOTIFY_PLAYER, reason(resolve(paused, system(other))))
        assertEquals(Resolution.Reason.NO_SPOTIFY_PLAYER, reason(resolve(paused, system(spotifyOn(KITCHEN)))))

        resolve(spotifyRemote(), system(spotifyOn(LIVING_ROOM), other))
        val stopped = system(spotifyOn(LIVING_ROOM, HeosPlayState.STOP), other)
        assertEquals(Resolution.Reason.NO_SPOTIFY_PLAYER, reason(resolve(paused, stopped)))
    }

    @Test
    fun ownSpeakerStaysTheTargetWhilePhoneAlreadyPausedButSpeakerStillPlays() {
        resolve(spotifyRemote(), system(spotifyOn(LIVING_ROOM)))
        val r = found(resolve(spotifyRemote(PlaybackStatus.PAUSED), system(spotifyOn(LIVING_ROOM))))
        assertEquals(VolumeTarget.Player(LIVING_ROOM, "Living room"), r.target)
    }

    @Test
    fun ownSpeakerStaysTheTargetDuringATrackChange() {
        val other = spotifyOn(KITCHEN, title = "Another song", artist = "Someone")
        val heos = system(spotifyOn(LIVING_ROOM), other)
        resolve(spotifyRemote(), heos)

        // The phone shows the next track first; the speaker follows a moment later.
        now += 60_000
        val during = found(resolve(spotifyRemote(metadata = nextSong), heos))
        assertEquals(VolumeTarget.Player(LIVING_ROOM, "Living room"), during.target)
        assertEquals(Resolution.MatchedBy.REMEMBERED, during.matchedBy)

        now += 1_000
        val after = system(spotifyOn(LIVING_ROOM, title = nextSong.title!!, artist = nextSong.artist!!), other)
        assertEquals(Resolution.MatchedBy.METADATA, found(resolve(spotifyRemote(metadata = nextSong), after)).matchedBy)
    }

    @Test
    fun anotherSpeakerThatAlreadyPlaysTheNextTrackDoesNotTakeOver() {
        // Two people listen to the same playlist, the other one is a track ahead.
        val heos = system(spotifyOn(LIVING_ROOM), spotifyOn(KITCHEN, title = nextSong.title!!, artist = nextSong.artist!!))
        resolve(spotifyRemote(), heos)
        val r = found(resolve(spotifyRemote(metadata = nextSong), heos))
        assertEquals(VolumeTarget.Player(LIVING_ROOM, "Living room"), r.target)
    }

    @Test
    fun ownSpeakerIsForgottenWhenItKeepsPlayingSomethingElse() {
        // Someone else took the speaker over while this phone plays elsewhere.
        val heos = system(spotifyOn(LIVING_ROOM))
        resolve(spotifyRemote(), heos)
        val moved = spotifyRemote(metadata = nextSong)
        assertEquals(VolumeTarget.Player(LIVING_ROOM, "Living room"), found(resolve(moved, heos)).target)
        now += 4_999
        assertEquals(VolumeTarget.Player(LIVING_ROOM, "Living room"), found(resolve(moved, heos)).target)
        now += 1
        assertEquals(Resolution.Reason.NO_SPOTIFY_PLAYER, reason(resolve(moved, heos)))
        assertEquals(Resolution.Reason.NO_SPOTIFY_PLAYER, reason(resolve(moved, heos)))
    }

    @Test
    fun targetFollowsToAnotherSpeakerAtOnce() {
        resolve(spotifyRemote(), system(spotifyOn(LIVING_ROOM)))
        val heos = system(spotifyOn(LIVING_ROOM, HeosPlayState.STOP), spotifyOn(OFFICE))
        assertEquals(VolumeTarget.Player(OFFICE, "Office"), found(resolve(spotifyRemote(), heos)).target)
    }

    @Test
    fun sameTrackOnTwoSpeakersForgetsWhichOneWasKnown() {
        resolve(spotifyRemote(), system(spotifyOn(KITCHEN)))
        val both = system(spotifyOn(LIVING_ROOM), spotifyOn(KITCHEN))
        assertEquals(Resolution.Reason.AMBIGUOUS, reason(resolve(spotifyRemote(), both)))
        // The other one moves on: the speaker that still matches is the right one.
        val heos = system(spotifyOn(LIVING_ROOM), spotifyOn(KITCHEN, title = nextSong.title!!, artist = nextSong.artist!!))
        assertEquals(VolumeTarget.Player(LIVING_ROOM, "Living room"), found(resolve(spotifyRemote(), heos)).target)
    }

    @Test
    fun spotifyOnNonHeosDeviceGivesNoTarget() {
        // Spotify plays remotely (e.g. to a TV), HEOS speakers run Tidal or nothing.
        val heos = system(otherSource(KITCHEN, sid = 10))
        assertEquals(Resolution.Reason.NO_SPOTIFY_PLAYER, reason(resolve(spotifyRemote(), heos)))
    }

    @Test
    fun spotifyLocalOrInactiveGivesNoTarget() {
        val heos = system(spotifyOn(LIVING_ROOM))
        assertEquals(
            Resolution.Reason.SPOTIFY_NOT_REMOTE,
            reason(resolve(SpotifyStatus.Local(PlaybackStatus.PLAYING, Scenarios.song), heos)),
        )
        assertEquals(Resolution.Reason.SPOTIFY_NOT_REMOTE, reason(resolve(SpotifyStatus.Inactive, heos)))
    }

    @Test
    fun notSyncedGivesNoTarget() {
        val heos = system(spotifyOn(LIVING_ROOM), synced = false)
        assertEquals(Resolution.Reason.HEOS_NOT_SYNCED, reason(resolve(spotifyRemote(), heos)))
    }

    @Test
    fun pausedSpotifyFindsPausedSpeaker() {
        val heos = system(spotifyOn(OFFICE, HeosPlayState.PAUSE))
        assertEquals(
            VolumeTarget.Player(OFFICE, "Office"),
            found(resolve(spotifyRemote(PlaybackStatus.PAUSED), heos)).target,
        )
        // ...but a playing phone session does not match a paused speaker.
        assertEquals(Resolution.Reason.NO_SPOTIFY_PLAYER, reason(resolve(spotifyRemote(), heos)))
    }

    @Test
    fun metadataMatchingIsTolerant() {
        val heos = Scenarios.spotifyOn(LIVING_ROOM, title = "Café Song (Remastered)", artist = "First Band").third
        assertTrue(TargetResolver.matches(TrackMetadata("Cafe Song", "First Band, Second Band", null), heos))
        assertTrue(TargetResolver.matches(TrackMetadata("café song (remastered)", null, null), heos))
        assertFalse(TargetResolver.matches(TrackMetadata("Cafe Song", "Someone Else", null), heos))
        assertFalse(TargetResolver.matches(TrackMetadata("Other", "First Band", null), heos))
        assertFalse(TargetResolver.matches(null, heos))
    }
}
