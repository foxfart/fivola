// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.heos

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class HeosConnectorTest {

    private lateinit var server: FakeHeosServer
    private lateinit var scope: CoroutineScope
    private lateinit var client: HeosClient

    @Before
    fun setUp() {
        server = FakeHeosServer { listOf(FakeHeosServer.response("system/heart_beat")) }
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        client = HeosClient(
            scope,
            HeosClient.Config(port = server.port, requestTimeoutMs = 500, initialBackoffMs = 20, maxBackoffMs = 50),
        )
    }

    @After
    fun tearDown() {
        runBlocking { client.stop() }
        scope.cancel()
        server.close()
    }

    private fun connector(discover: suspend () -> List<String>) =
        HeosConnector(
            client,
            scope,
            HeosConnector.Config(failuresBeforeRediscovery = 2, retryDiscoveryMs = 50),
            discover,
            isAllowedHost = ::isLoopback,
        )

    /** The fake server listens on this computer only, which the app itself never connects to. */
    private fun isLoopback(host: String) = host == "localhost" || host.startsWith("127.")

    private suspend fun awaitConnected(host: String) = withTimeout(5_000) {
        client.connectionState.first { it == HeosClient.ConnectionState.Connected(host) }
    }

    @Test
    fun usesManualHostWithoutDiscovery() = runBlocking<Unit> {
        val discoveries = AtomicInteger()
        val c = connector { discoveries.incrementAndGet(); emptyList() }
        c.start(MutableStateFlow("127.0.0.1"))
        awaitConnected("127.0.0.1")
        assertEquals(HeosConnector.Status.Using("127.0.0.1", manual = true), c.status.value)
        assertEquals(0, discoveries.get())
    }

    @Test
    fun usesDiscoveredHostAndRetriesWhenNothingFound() = runBlocking<Unit> {
        val calls = AtomicInteger()
        val c = connector { if (calls.incrementAndGet() < 3) emptyList() else listOf("127.0.0.1") }
        c.start(MutableStateFlow(null))
        awaitConnected("127.0.0.1")
        assertEquals(HeosConnector.Status.Using("127.0.0.1", manual = false), c.status.value)
        assertTrue(calls.get() >= 3)
    }

    @Test
    fun rediscoversWhenDiscoveredDeviceKeepsFailing() = runBlocking<Unit> {
        // 127.0.0.2 has nothing listening on the port: connection attempts fail.
        val calls = AtomicInteger()
        val c = connector { if (calls.incrementAndGet() == 1) listOf("127.0.0.2") else listOf("127.0.0.1") }
        c.start(MutableStateFlow(null))
        awaitConnected("127.0.0.1")
        assertEquals(2, calls.get())
    }

    @Test
    fun passesOverADeviceThatKeepsHangingUp() = runBlocking<Unit> {
        FakeHeosServer().use { broken ->
            broken.hangsUp = true
            val picky = HeosClient(
                scope,
                HeosClient.Config(initialBackoffMs = 20, maxBackoffMs = 50),
                connectionFactory = { host, _ ->
                    HeosLineConnection("127.0.0.1", if (host == "127.0.0.2") broken.port else server.port)
                },
            )
            val c = HeosConnector(
                picky,
                scope,
                HeosConnector.Config(failuresBeforeRediscovery = 2, retryDiscoveryMs = 50),
                discover = { listOf("127.0.0.2", "127.0.0.1") },
                isAllowedHost = ::isLoopback,
            )
            c.start(MutableStateFlow(null))
            withTimeout(5_000) {
                picky.connectionState.first { it == HeosClient.ConnectionState.Connected("127.0.0.1") }
            }
            c.stop()
        }
    }

    @Test
    fun waitsLongerWhenTheOnlyDeviceKeepsHangingUp() = runBlocking<Unit> {
        server.hangsUp = true
        val searches = AtomicInteger()
        val c = HeosConnector(
            client,
            scope,
            HeosConnector.Config(failuresBeforeRediscovery = 1, retryDiscoveryMs = 60_000, firstDiscoveryRetryMs = 200),
            discover = { searches.incrementAndGet(); listOf("127.0.0.1") },
            isAllowedHost = ::isLoopback,
        )
        c.start(MutableStateFlow(null))
        kotlinx.coroutines.delay(1_200)
        c.stop()
        // Two searches per round, with 200, 400 and 800 ms between the rounds.
        assertTrue("${searches.get()} searches", searches.get() in 2..8)
    }

    @Test
    fun switchesBetweenManualAndDiscovery() = runBlocking<Unit> {
        val manual = MutableStateFlow<String?>(null)
        val c = connector { listOf("127.0.0.1") }
        c.start(manual)
        awaitConnected("127.0.0.1")
        manual.value = "localhost"
        withTimeout(5_000) { c.status.first { it == HeosConnector.Status.Using("localhost", manual = true) } }
        awaitConnected("localhost")
    }

    @Test
    fun reconnectsToTheDeviceFromLastTimeWithoutSearching() = runBlocking<Unit> {
        val discoveries = AtomicInteger()
        val c = connector { discoveries.incrementAndGet(); listOf("127.0.0.1") }
        c.start(MutableStateFlow(null))
        awaitConnected("127.0.0.1")

        c.stop() // e.g. Wi-Fi off
        c.start(MutableStateFlow(null)) // Wi-Fi back
        awaitConnected("127.0.0.1")

        assertEquals(1, discoveries.get())
    }

    @Test
    fun searchesWhenTheManualHostIsNotAllowed() = runBlocking<Unit> {
        val c = connector { listOf("127.0.0.1") }
        c.start(MutableStateFlow("example.com"))
        awaitConnected("127.0.0.1")
        assertEquals(HeosConnector.Status.Using("127.0.0.1", manual = false), c.status.value)
    }

    @Test
    fun allowsOnlyTheLocalNetworkByDefault() = runBlocking<Unit> {
        val hosts = mutableListOf<String>()
        val recording = HeosClient(scope, HeosClient.Config(initialBackoffMs = 60_000), connectionFactory = { host, _ ->
            synchronized(hosts) { hosts += host }
            HeosLineConnection("127.0.0.1", server.port)
        })
        val c = HeosConnector(recording, scope, discover = { listOf("8.8.8.8", "example.com", "127.0.0.1", "192.168.1.20") })
        c.start(MutableStateFlow("1.1.1.1"))
        withTimeout(5_000) { recording.connectionState.first { it is HeosClient.ConnectionState.Connected } }
        c.stop()
        assertEquals(listOf("192.168.1.20"), synchronized(hosts) { hosts.toList() })
    }

    @Test
    fun searchesAgainSoonAfterFindingNothing() = runBlocking<Unit> {
        val calls = AtomicInteger()
        val c = HeosConnector(
            client,
            scope,
            HeosConnector.Config(retryDiscoveryMs = 60_000, firstDiscoveryRetryMs = 50),
            discover = { if (calls.incrementAndGet() < 3) emptyList() else listOf("127.0.0.1") },
            isAllowedHost = ::isLoopback,
        )
        c.start(MutableStateFlow(null))
        // Two empty searches cost 50 + 100 ms, far below the 60 s upper limit.
        awaitConnected("127.0.0.1")
        assertEquals(3, calls.get())
    }
}

