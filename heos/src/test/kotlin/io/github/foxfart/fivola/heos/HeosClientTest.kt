// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.heos

import io.github.foxfart.fivola.heos.FakeHeosServer.Companion.event
import io.github.foxfart.fivola.heos.FakeHeosServer.Companion.parse
import io.github.foxfart.fivola.heos.FakeHeosServer.Companion.response
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

class HeosClientTest {

    private lateinit var server: FakeHeosServer
    private lateinit var scope: CoroutineScope
    private lateinit var client: HeosClient

    @Before
    fun setUp() {
        server = FakeHeosServer()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        client = HeosClient(
            scope,
            HeosClient.Config(
                port = server.port,
                requestTimeoutMs = 500,
                heartbeatIntervalMs = 60_000,
                initialBackoffMs = 50,
                maxBackoffMs = 200,
            ),
        )
    }

    @After
    fun tearDown() {
        runBlocking { client.stop() }
        scope.cancel()
        server.close()
    }

    private fun connect() = runBlocking {
        client.start(server.host)
        awaitConnected()
    }

    private suspend fun awaitConnected() = withTimeout(3_000) {
        client.connectionState.first { it is HeosClient.ConnectionState.Connected }
    }

    @Test
    fun requestFailsImmediatelyWithoutConnection() = runBlocking<Unit> {
        try {
            client.getPlayers()
            fail("expected exception")
        } catch (_: HeosNotConnectedException) {
        }
    }

    @Test
    fun parsesPlayersWithNumericAndNegativeIds() = runBlocking<Unit> {
        server.handler = {
            listOf(
                response(
                    "player/get_players",
                    payload = """[{"name":"Café ","pid":-1000000002,"gid":1000000003,"model":"Denon Home 150","ip":"192.168.1.21"},""" +
                        """{"name":"Office","pid":"1000000003","model":"Denon Home 150"}]""",
                ),
            )
        }
        connect()
        val players = client.getPlayers()
        assertEquals(2, players.size)
        assertEquals(HeosPlayer(-1000000002, "Café ", 1000000003, "Denon Home 150", "192.168.1.21"), players[0])
        assertEquals(1000000003, players[1].pid)
        assertNull(players[1].gid)
        assertEquals("heos://player/get_players", server.nextReceived())
    }

    @Test
    fun waitsForFinalResponseAfterCommandUnderProcess() = runBlocking<Unit> {
        server.handler = { cmd ->
            listOf(
                response("group/get_groups", message = "command under process"),
                response(
                    "group/get_groups",
                    payload = """[{"name":"Office + Café ","gid":1000000003,"players":[""" +
                        """{"name":"Café ","pid":-1000000002,"role":"member"},""" +
                        """{"name":"Office","pid":1000000003,"role":"leader"}]}]""",
                ),
            ).also { assertEquals("heos://group/get_groups", cmd) }
        }
        connect()
        val groups = client.getGroups()
        assertEquals(1, groups.size)
        assertEquals(1000000003, groups[0].leaderPid)
        assertEquals(2, groups[0].members.size)
    }

    @Test
    fun matchesResponsesByPidEvenWhenOutOfOrder() = runBlocking<Unit> {
        // Answer only when the second request arrives, in reverse order.
        val seen = mutableListOf<String>()
        server.handler = { cmd ->
            seen += cmd
            if (seen.size < 2) emptyList()
            else seen.reversed().map {
                val pid = parse(it).second.getValue("pid")
                response("player/get_volume", message = "pid=$pid&level=${pid.toInt() * 10}")
            }
        }
        connect()
        val a = async { client.getPlayerVolume(1) }
        val b = async { client.getPlayerVolume(2) }
        assertEquals(10, a.await())
        assertEquals(20, b.await())
    }

    @Test
    fun failResultBecomesCommandException() = runBlocking<Unit> {
        server.handler = {
            listOf(response("player/set_volume", result = "fail", message = "eid=9&text=Out of range&pid=1&level=120"))
        }
        connect()
        try {
            client.request(HeosCommand("player", "set_volume", listOf("pid" to "1", "level" to "120")))
            fail("expected exception")
        } catch (e: HeosCommandException) {
            assertEquals(9, e.errorId)
            assertEquals("Out of range", e.errorText)
        }
    }

    @Test
    fun setVolumeSendsSpecFormatAndRejectsOutOfRange() = runBlocking<Unit> {
        server.handler = { cmd ->
            val (key, p) = parse(cmd)
            listOf(response(key, message = "gid=${p["gid"]}&level=${p["level"]}"))
        }
        connect()
        client.setGroupVolume(1000000003, 17)
        assertEquals("heos://group/set_volume?gid=1000000003&level=17", server.nextReceived())
        try {
            HeosCommand.setPlayerVolume(1, 101)
            fail("expected exception")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test
    fun timesOutWhenDeviceDoesNotAnswer() = runBlocking<Unit> {
        connect()
        try {
            client.heartBeat()
            fail("expected timeout")
        } catch (_: HeosTimeoutException) {
        }
    }

    @Test
    fun publishesTypedEvents() = runBlocking<Unit> {
        connect()
        val events = async {
            withTimeout(3_000) {
                val list = mutableListOf<HeosEvent>()
                client.events.first { list += it; list.size == 4 }
                list
            }
        }
        // give the collector a moment to subscribe
        kotlinx.coroutines.delay(100)
        server.push(event("event/player_volume_changed", "pid=-1000000002&level=13&mute=off"))
        server.push(event("event/group_volume_changed", "gid=1000000003&level=19&mute=off"))
        server.push(event("event/groups_changed"))
        server.push(event("event/player_now_playing_progress", "pid=1&cur_pos=1000&duration=2000"))
        val list = events.await()
        assertEquals(HeosEvent.PlayerVolumeChanged(-1000000002, HeosVolume(13, false)), list[0])
        assertEquals(HeosEvent.GroupVolumeChanged(1000000003, HeosVolume(19, false)), list[1])
        assertEquals(HeosEvent.GroupsChanged, list[2])
        assertTrue(list[3] is HeosEvent.Other)
    }

    @Test
    fun reconnectsAfterConnectionLoss() = runBlocking<Unit> {
        server.handler = { listOf(response("system/heart_beat")) }
        connect()
        client.heartBeat()
        server.dropClients()
        withTimeout(3_000) {
            client.connectionState.first { it !is HeosClient.ConnectionState.Connected }
        }
        awaitConnected()
        client.heartBeat()
        assertTrue(server.acceptedConnections >= 2)
    }

    @Test
    fun reconnectNowSkipsTheBackoff() = runBlocking<Unit> {
        val slow = HeosClient(
            scope,
            HeosClient.Config(port = server.port, requestTimeoutMs = 500, initialBackoffMs = 30_000, maxBackoffMs = 30_000),
        )
        // Answering a request proves that the server knows the connection and can drop it.
        server.handler = { listOf(response("system/heart_beat")) }
        slow.start(server.host)
        withTimeout(3_000) { slow.connectionState.first { it is HeosClient.ConnectionState.Connected } }
        slow.heartBeat()
        server.dropClients()
        withTimeout(3_000) { slow.connectionState.first { it is HeosClient.ConnectionState.Disconnected } }
        slow.reconnectNow()
        withTimeout(3_000) { slow.connectionState.first { it is HeosClient.ConnectionState.Connected } }
        slow.stop()
    }

    @Test
    fun waitsLongerEachTimeTheDeviceHangsUpAtOnce() = runBlocking<Unit> {
        server.hangsUp = true
        val c = HeosClient(scope, HeosClient.Config(port = server.port, initialBackoffMs = 50, maxBackoffMs = 60_000))
        c.start(server.host)
        kotlinx.coroutines.delay(1_000)
        c.stop()
        // Tries after 0, 50, 150, 350 and 750 ms; without a growing wait it would be about 20.
        assertTrue("${server.acceptedConnections} connections", server.acceptedConnections in 2..6)
    }

    /** The attempt number of the first reconnect after the first connection met [until] and then broke. */
    private suspend fun attemptAfterLoss(healthyAfterMs: Long, until: (HeosClient) -> Boolean): Int {
        val attempts = Channel<Int>(Channel.UNLIMITED)
        lateinit var c: HeosClient
        c = HeosClient(
            scope,
            HeosClient.Config(port = server.port, initialBackoffMs = 20, healthyAfterMs = healthyAfterMs),
            connectionFactory = { host, port ->
                attempts.trySend((c.connectionState.value as HeosClient.ConnectionState.Connecting).attempt)
                HeosLineConnection(host, port)
            },
        )
        // Answering a request proves that the server knows the connection and can drop it.
        server.handler = { listOf(response("system/heart_beat")) }
        c.start(server.host)
        return withTimeout(5_000) {
            c.connectionState.first { it is HeosClient.ConnectionState.Connected }
            c.heartBeat()
            while (!until(c)) kotlinx.coroutines.delay(5)
            assertEquals(1, attempts.receive())
            server.dropClients()
            attempts.receive().also { c.stop() }
        }
    }

    @Test
    fun healthyConnectionStartsCountingAnew() = runBlocking<Unit> {
        assertEquals(1, attemptAfterLoss(healthyAfterMs = 50) { it.wasHealthy })
    }

    @Test
    fun shortConnectionCountsAsFailedAttempt() = runBlocking<Unit> {
        assertEquals(2, attemptAfterLoss(healthyAfterMs = 60_000) { true })
    }

    @Test
    fun stopsAlsoInTheMomentOfConnecting() = runBlocking<Unit> {
        repeat(300) {
            client.start(server.host)
            awaitConnected()
            withTimeout(3_000) { client.stop() }
        }
    }

    @Test
    fun pendingRequestFailsWhenConnectionDrops() = runBlocking<Unit> {
        server.handler = { server.dropClients(); emptyList() }
        connect()
        try {
            client.getPlayers()
            fail("expected exception")
        } catch (e: HeosException) {
            assertTrue(e is HeosNotConnectedException || e is HeosTimeoutException)
        }
    }

    @Test
    fun endlessLineEndsTheConnectionInsteadOfFillingTheMemory() = runBlocking<Unit> {
        ServerSocket(0, 50, InetAddress.getLoopbackAddress()).use { flooding ->
            val sent = AtomicLong()
            thread(isDaemon = true) {
                flooding.accept().use { socket ->
                    val chunk = ByteArray(64 * 1024) { 'a'.code.toByte() }
                    try {
                        while (sent.get() < 200_000_000) {
                            socket.getOutputStream().write(chunk)
                            sent.addAndGet(chunk.size.toLong())
                        }
                    } catch (_: IOException) {
                        // The client hung up, as it should.
                    }
                }
            }
            val flooded = HeosClient(scope, HeosClient.Config(port = flooding.localPort, initialBackoffMs = 30_000))
            flooded.start("127.0.0.1")
            withTimeout(10_000) {
                flooded.connectionState.first { it is HeosClient.ConnectionState.Connected }
                flooded.connectionState.first { it is HeosClient.ConnectionState.Disconnected }
            }
            flooded.stop()
            assertTrue("sent ${sent.get()} bytes", sent.get() < 50_000_000)
        }
    }

    @Test
    fun reportedVolumeIsLimitedToTheHeosRange() = runBlocking<Unit> {
        server.handler = { cmd ->
            val pid = parse(cmd).second.getValue("pid")
            listOf(response("player/get_volume", message = "pid=$pid&level=${if (pid == "1") 5_000 else -7}"))
        }
        connect()
        assertEquals(100, client.getPlayerVolume(1))
        assertEquals(0, client.getPlayerVolume(2))
    }

    @Test
    fun encodesSpecialCharactersInValues() {
        val cmd = HeosCommand("browse", "search", listOf("search" to "A&B=C%"))
        assertEquals("heos://browse/search?search=A%26B%3DC%25", cmd.toLine())
        assertEquals("A&B=C%", HeosCommand.decode("A%26B%3DC%25"))
    }
}
