// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.feature.status

import io.github.foxfart.fivola.core.Decision
import io.github.foxfart.fivola.core.PlaybackStatus
import io.github.foxfart.fivola.core.SpotifyStatus
import io.github.foxfart.fivola.core.TrackMetadata
import io.github.foxfart.fivola.core.VolumeSettings
import io.github.foxfart.fivola.core.VolumeTarget
import io.github.foxfart.fivola.heos.HeosClient
import io.github.foxfart.fivola.heos.HeosConnector
import io.github.foxfart.fivola.heos.HeosGroup
import io.github.foxfart.fivola.heos.HeosGroupMember
import io.github.foxfart.fivola.heos.HeosGroupRole
import io.github.foxfart.fivola.heos.HeosSystemState
import io.github.foxfart.fivola.service.engine.EngineState
import io.github.foxfart.fivola.service.settings.FivolaSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StatusMapperTest {

    private val remote = SpotifyStatus.Remote(PlaybackStatus.PLAYING, TrackMetadata("Song", "Artist", null), 3, 16)
    private val livingRoom = VolumeTarget.Player(1, "Living room")

    private fun state(
        decision: Decision = Decision.PassThrough(Decision.Reason.SPOTIFY_NOT_REMOTE),
        settings: FivolaSettings = FivolaSettings(),
        spotify: SpotifyStatus = SpotifyStatus.Inactive,
        device: HeosConnector.Status = HeosConnector.Status.Using("192.168.1.20", manual = false),
        heos: HeosSystemState = HeosSystemState(connected = true, synced = true),
        onLocalNetwork: Boolean = true,
        connectionLost: Boolean = false,
        speakerUnreachable: Boolean = false,
        permissions: EngineState.Permissions = allGranted,
    ) = EngineState(
        decision = decision,
        settings = settings,
        spotify = spotify,
        heosConnection = HeosClient.ConnectionState.Connected("192.168.1.20"),
        heosDevice = device,
        heos = heos,
        onLocalNetwork = onLocalNetwork,
        connectionLost = connectionLost,
        speakerUnreachable = speakerUnreachable,
        permissions = permissions,
        lastChange = null,
    )

    private val allGranted = EngineState.Permissions(
        localNetworkRequired = true,
        localNetworkAccess = true,
        notificationAccess = true,
        keyServiceEnabled = true,
        keyServiceRunning = true,
        postNotifications = false,
    )

    private fun card(state: EngineState) = StatusMapper.map(state).card

    @Test
    fun `active on a single speaker`() {
        val card = card(state(Decision.Intercept(livingRoom, 23, maxLevel = 100), spotify = remote)) as StatusCard.Active
        assertEquals("Living room", card.targetName)
        assertNull(card.groupSize)
        assertEquals(23, card.volume)
        assertEquals(100, card.maxVolume)
        assertEquals("Song", card.title)
        assertEquals("Artist", card.artist)
    }

    @Test
    fun `active on a group counts its speakers`() {
        val group = HeosGroup(
            7,
            "Living room + Kitchen",
            listOf(HeosGroupMember(7, "Living room", HeosGroupRole.LEADER), HeosGroupMember(8, "Kitchen", HeosGroupRole.MEMBER)),
        )
        val heos = HeosSystemState(connected = true, synced = true, groups = mapOf(7 to group))
        val card = card(
            state(Decision.Intercept(VolumeTarget.Group(7, "Living room + Kitchen"), 30, maxLevel = 100), spotify = remote, heos = heos),
        ) as StatusCard.Active
        assertEquals(2, card.groupSize)
    }

    @Test
    fun `volume is shown out of the maximum volume of the target`() {
        val settings = FivolaSettings(volume = VolumeSettings(maxLevel = 30))
        fun maxVolume(volume: Int, maxLevel: Int) =
            (card(state(Decision.Intercept(livingRoom, volume, maxLevel), settings, remote)) as StatusCard.Active).maxVolume
        assertEquals(30, maxVolume(volume = 10, maxLevel = 30))
        assertEquals(30, maxVolume(volume = 55, maxLevel = 30))
        assertEquals(40, maxVolume(volume = 10, maxLevel = 40))
    }

    @Test
    fun `paused Spotify Connect is not reported as playing elsewhere`() {
        fun noTarget(playback: PlaybackStatus) =
            card(state(Decision.PassThrough(Decision.Reason.NO_TARGET), spotify = remote.copy(playback = playback)))
        assertEquals(StatusCard.Ready(ReadyReason.PAUSED), noTarget(PlaybackStatus.PAUSED))
        assertEquals(StatusCard.Ready(ReadyReason.PAUSED), noTarget(PlaybackStatus.STOPPED))
        assertEquals(StatusCard.Ready(ReadyReason.PLAYS_ELSEWHERE), noTarget(PlaybackStatus.PLAYING))
    }

    @Test
    fun `ready states follow the reason keys pass through`() {
        fun ready(reason: Decision.Reason) = card(state(Decision.PassThrough(reason), spotify = remote))
        assertEquals(StatusCard.Ready(ReadyReason.WAITING_FOR_SPOTIFY), ready(Decision.Reason.SPOTIFY_NOT_REMOTE))
        assertEquals(StatusCard.Ready(ReadyReason.PLAYS_ELSEWHERE), ready(Decision.Reason.NO_TARGET))
        assertEquals(StatusCard.Ready(ReadyReason.AMBIGUOUS), ready(Decision.Reason.AMBIGUOUS_TARGET))
        assertEquals(StatusCard.Ready(ReadyReason.CONNECTING), ready(Decision.Reason.HEOS_NOT_CONNECTED))
        assertEquals(StatusCard.Ready(ReadyReason.CONNECTING), ready(Decision.Reason.VOLUME_UNKNOWN))
    }

    @Test
    fun `main switch off wins over everything`() {
        val off = state(
            settings = FivolaSettings(enabled = false),
            onLocalNetwork = false,
            permissions = EngineState.Permissions(),
        )
        assertEquals(StatusCard.Ready(ReadyReason.OFF), card(off))
        assertEquals(false, StatusMapper.map(off).enabled)
    }

    @Test
    fun `missing permissions are named`() {
        assertEquals(
            StatusCard.Problem(ProblemKind.SETUP_INCOMPLETE, MissingPermission.LOCAL_NETWORK),
            card(state(permissions = allGranted.copy(localNetworkAccess = false))),
        )
        assertEquals(
            StatusCard.Problem(ProblemKind.SETUP_INCOMPLETE, MissingPermission.NOTIFICATION_ACCESS),
            card(state(permissions = allGranted.copy(notificationAccess = false))),
        )
        assertEquals(
            StatusCard.Problem(ProblemKind.SETUP_INCOMPLETE, MissingPermission.KEY_SERVICE),
            card(state(permissions = allGranted.copy(keyServiceEnabled = false, keyServiceRunning = false))),
        )
    }

    @Test
    fun `local network access does not matter before Android 17`() {
        val old = allGranted.copy(localNetworkRequired = false, localNetworkAccess = false)
        assertEquals(StatusCard.Ready(ReadyReason.WAITING_FOR_SPOTIFY), card(state(permissions = old)))
    }

    @Test
    fun `key service switched on but not running`() {
        assertEquals(
            StatusCard.Problem(ProblemKind.KEY_SERVICE_NOT_RUNNING),
            card(state(permissions = allGranted.copy(keyServiceRunning = false))),
        )
    }

    @Test
    fun `no wifi`() {
        assertEquals(StatusCard.Problem(ProblemKind.NO_WIFI), card(state(onLocalNetwork = false)))
    }

    @Test
    fun `no speakers found`() {
        assertEquals(
            StatusCard.Problem(ProblemKind.NO_SPEAKERS),
            card(state(device = HeosConnector.Status.NoDeviceFound)),
        )
    }

    @Test
    fun `lost connection is shown only while Spotify Connect plays`() {
        assertEquals(
            StatusCard.Problem(ProblemKind.CONNECTION_LOST),
            card(state(Decision.PassThrough(Decision.Reason.HEOS_NOT_CONNECTED), spotify = remote, connectionLost = true)),
        )
        assertEquals(
            StatusCard.Ready(ReadyReason.WAITING_FOR_SPOTIFY),
            card(state(connectionLost = true)),
        )
    }

    @Test
    fun `unreachable speaker`() {
        assertEquals(
            StatusCard.Problem(ProblemKind.SPEAKER_UNREACHABLE),
            card(state(Decision.PassThrough(Decision.Reason.HEOS_NOT_CONNECTED), spotify = remote, speakerUnreachable = true)),
        )
    }

    @Test
    fun `step presets`() {
        assertEquals(2, StatusMapper.map(state(settings = FivolaSettings(volume = VolumeSettings(step = 2)))).selectedPreset)
        assertNull(StatusMapper.map(state(settings = FivolaSettings(volume = VolumeSettings(step = 4)))).selectedPreset)
    }
}
