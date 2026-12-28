// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.feature.settings

import io.github.foxfart.fivola.core.Decision
import io.github.foxfart.fivola.core.KeyLogEntry
import io.github.foxfart.fivola.core.PlaybackStatus
import io.github.foxfart.fivola.core.SpotifyStatus
import io.github.foxfart.fivola.core.TrackMetadata
import io.github.foxfart.fivola.core.VolumeDirection
import io.github.foxfart.fivola.core.VolumeTarget
import io.github.foxfart.fivola.heos.HeosClient
import io.github.foxfart.fivola.heos.HeosConnector
import io.github.foxfart.fivola.heos.HeosGroup
import io.github.foxfart.fivola.heos.HeosGroupMember
import io.github.foxfart.fivola.heos.HeosGroupRole
import io.github.foxfart.fivola.heos.HeosNowPlaying
import io.github.foxfart.fivola.heos.HeosPlayState
import io.github.foxfart.fivola.heos.HeosPlayer
import io.github.foxfart.fivola.heos.HeosPlayerState
import io.github.foxfart.fivola.heos.HeosSystemState
import io.github.foxfart.fivola.service.settings.FivolaSettings
import io.github.foxfart.fivola.service.settings.SpeakerLimit
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsTest {

    private fun player(pid: Int, name: String, ip: String, gid: Int?, title: String, artist: String?) = HeosPlayerState(
        HeosPlayer(pid, name, gid, "Denon Home 150", ip),
        HeosPlayState.PLAY,
        HeosNowPlaying(pid, "station", title, artist, "Album title", title, "spotify:track:x", 4, gid),
        volume = 20,
    )

    private val group = HeosGroup(
        701,
        "Living room + Kitchen",
        listOf(
            HeosGroupMember(701, "Living room", HeosGroupRole.LEADER),
            HeosGroupMember(-702, "Kitchen", HeosGroupRole.MEMBER),
        ),
    )

    private val state = FakeEngine().state.value.copy(
        settings = FivolaSettings(speakerLimits = mapOf(703 to SpeakerLimit("Office", 40))),
        decision = Decision.Intercept(VolumeTarget.Group(701, group.name), 20, maxLevel = 25),
        spotify = SpotifyStatus.Remote(PlaybackStatus.PLAYING, TrackMetadata("Song title", "Artist", null), 3, 16),
        heosConnection = HeosClient.ConnectionState.Connected("192.168.1.21"),
        heosDevice = HeosConnector.Status.Using("192.168.1.99", manual = true),
        heos = HeosSystemState(
            connected = true,
            synced = true,
            players = mapOf(
                701 to player(701, "Living room", "192.168.1.20", 701, "Song title", "Artist"),
                -702 to player(-702, "Kitchen", "192.168.1.21", 701, "Another song", null),
                703 to player(703, "Office", "10.1.2.3", null, "Song title", "Someone"),
            ),
            groups = mapOf(701 to group),
            groupVolumes = mapOf(701 to 20),
        ),
    )

    private val keyLog = listOf(
        KeyLogEntry(1_700_000_000_000, VolumeDirection.UP, Decision.Intercept(VolumeTarget.Player(703, "Office"), 11, maxLevel = 40), 12),
        KeyLogEntry(1_700_000_002_500, VolumeDirection.DOWN, state.decision, 19),
    )

    private val report = Diagnostics.build(state, keyLog, "1.0.0")

    private fun assertLine(line: String) = assertTrue("missing: $line\n$report", report.lines().any { it.trim() == line })

    @Test
    fun `contains nothing about the home or the music`() {
        val personal = listOf(
            "Living room", "Kitchen", "Office", "192.168.1.", "10.1.", "701", "702", "703",
            "Song title", "Another song", "Artist", "Someone", "Album title", "spotify:track", "1700000",
        )
        personal.forEach { assertFalse("$it is in the report:\n$report", report.contains(it)) }
    }

    @Test
    fun `the same speaker has the same number everywhere`() {
        assertLine("decision: intercept Group 1 at 20, max 25")
        assertLine("own max: Speaker 3 40")
        assertLine("heos connection: connected to Speaker 2 (192.168.x.x)")
        assertLine("heos device: using a device that is not a listed speaker (192.168.x.x), entered by hand")
        assertLine("Group 1 volume=20 leader=Speaker 1 members=[Speaker 1, Speaker 2] level of loudest member: yes")
        assertLine("-2.5 UP intercept Speaker 3 at 11, max 40 -> 12")
        assertLine("-0.0 DOWN intercept Group 1 at 20, max 25 -> 19")
    }

    @Test
    fun `says for each speaker whether the track agrees with the phone`() {
        assertLine("Speaker 1 in Group 1 PLAY volume=20 sid=4 title matches: yes, artist matches: yes")
        assertLine("Speaker 2 in Group 1 PLAY volume=20 sid=4 title matches: no, artist matches: missing")
        assertLine("Speaker 3 PLAY volume=20 sid=4 title matches: yes, artist matches: no")
    }

    @Test
    fun `reports an empty state`() {
        val empty = Diagnostics.build(FakeEngine().state.value, emptyList(), "1.0.0")
        assertTrue(empty.contains("heos connection: disconnected"))
        assertTrue(empty.contains("players (0)"))
    }
}
