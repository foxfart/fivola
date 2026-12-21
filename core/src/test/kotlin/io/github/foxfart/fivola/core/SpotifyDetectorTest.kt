// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.core

import org.junit.Assert.assertEquals
import org.junit.Test

class SpotifyDetectorTest {

    private val track = TrackMetadata("Song title", "Artist", "Album title")

    private fun session(pkg: String, remote: Boolean, playback: PlaybackStatus = PlaybackStatus.PLAYING) =
        MediaSessionSnapshot(pkg, remote, playback, track, remoteVolume = if (remote) 3 else null, remoteMaxVolume = if (remote) 16 else null)

    @Test
    fun noSessionsMeansInactive() {
        assertEquals(SpotifyStatus.Inactive, SpotifyDetector.evaluate(emptyList()))
    }

    @Test
    fun otherAppsAreIgnored() {
        val sessions = listOf(session("com.aspiro.tidal", remote = true), session("com.google.android.youtube", remote = false))
        assertEquals(SpotifyStatus.Inactive, SpotifyDetector.evaluate(sessions))
    }

    @Test
    fun knowsSpotifyByItsPackageName() {
        assertEquals(true, SpotifyDetector.isSpotify("com.spotify.music"))
        assertEquals(false, SpotifyDetector.isSpotify("com.spotify.music.fake"))
        assertEquals(false, SpotifyDetector.isSpotify("org.mozilla.firefox"))
    }

    @Test
    fun localSpotify() {
        val status = SpotifyDetector.evaluate(listOf(session("com.spotify.music", remote = false, PlaybackStatus.PAUSED)))
        assertEquals(SpotifyStatus.Local(PlaybackStatus.PAUSED, track), status)
    }

    @Test
    fun remoteSpotifyWithVolumeInfo() {
        val status = SpotifyDetector.evaluate(listOf(session("com.aspiro.tidal", remote = false), session("com.spotify.music", remote = true)))
        assertEquals(SpotifyStatus.Remote(PlaybackStatus.PLAYING, track, 3, 16), status)
    }

    @Test
    fun remoteSessionWinsOverLocalOne() {
        val status = SpotifyDetector.evaluate(listOf(session("com.spotify.music", remote = false), session("com.spotify.music", remote = true)))
        assertEquals(true, status is SpotifyStatus.Remote)
    }
}
