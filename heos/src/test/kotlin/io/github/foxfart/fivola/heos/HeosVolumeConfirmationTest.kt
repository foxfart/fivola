// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.heos

import io.github.foxfart.fivola.heos.FakeHeosServer.Companion.event
import io.github.foxfart.fivola.heos.FakeHeosServer.Companion.parse
import io.github.foxfart.fivola.heos.FakeHeosServer.Companion.response
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.net.ServerSocket

class HeosVolumeConfirmationTest {

    private lateinit var server: FakeHeosServer
    private lateinit var scope: CoroutineScope
    private lateinit var client: HeosClient

    /** What the fake device sends after the response to a set_volume command. */
    @Volatile private var echo: (key: String, params: Map<String, String>) -> List<String> = { _, _ -> emptyList() }

    @Before
    fun setUp() {
        server = FakeHeosServer { line ->
            val (key, p) = parse(line)
            val id = if (key.startsWith("group/")) "gid=${p["gid"]}" else "pid=${p["pid"]}"
            listOf(response(key, "$id&level=${p["level"]}")) + echo(key, p)
        }
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        client = HeosClient(scope, HeosClient.Config(port = server.port, requestTimeoutMs = 500, heartbeatIntervalMs = 60_000))
        runBlocking {
            client.start(server.host)
            withTimeout(3_000) { client.connectionState.first { it is HeosClient.ConnectionState.Connected } }
        }
    }

    @After
    fun tearDown() {
        runBlocking { client.stop() }
        scope.cancel()
        server.close()
    }

    @Test
    fun playerVolumeIsConfirmedByTheVolumeEvent() = runBlocking {
        echo = { _, p -> listOf(event("event/player_volume_changed", "pid=${p["pid"]}&level=${p["level"]}&mute=off")) }
        client.setPlayerVolumeConfirmed(pid = -1000000004, level = 12, echoTimeoutMs = 1_000)
    }

    @Test
    fun groupVolumeIsConfirmedByTheGroupVolumeEvent() = runBlocking {
        echo = { _, p -> listOf(event("event/group_volume_changed", "gid=${p["gid"]}&level=${p["level"]}&mute=off")) }
        client.setGroupVolumeConfirmed(gid = 1000000003, level = 30, echoTimeoutMs = 1_000)
    }

    @Test
    fun answerWithoutVolumeEventMeansTheSpeakerDidNotTakeIt() = runBlocking<Unit> {
        try {
            client.setPlayerVolumeConfirmed(pid = 1000000003, level = 12, echoTimeoutMs = 200)
            fail("expected HeosNoEchoException")
        } catch (_: HeosNoEchoException) {
        }
    }

    @Test
    fun eventForAnotherPlayerIsNoConfirmation() = runBlocking<Unit> {
        echo = { _, _ -> listOf(event("event/player_volume_changed", "pid=7&level=12&mute=off")) }
        try {
            client.setPlayerVolumeConfirmed(pid = 1000000003, level = 12, echoTimeoutMs = 200)
            fail("expected HeosNoEchoException")
        } catch (_: HeosNoEchoException) {
        }
    }

    @Test
    fun reachabilityProbeSeesListeningAndMissingDevices() = runBlocking {
        assertTrue(HeosLineConnection.isReachable(server.host, server.port, timeoutMs = 500))
        val closedPort = ServerSocket(0).use { it.localPort }
        assertFalse(HeosLineConnection.isReachable("127.0.0.1", closedPort, timeoutMs = 500))
    }
}
