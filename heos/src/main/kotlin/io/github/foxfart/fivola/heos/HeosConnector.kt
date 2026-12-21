// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.heos

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Decides which device the [client] talks to: the manually configured address if there is one,
 * otherwise a device found by SSDP discovery.
 *
 * - Speakers may be switched off at any time (e.g. by smart plugs), so with a discovered address
 *   the connector runs discovery again after [Config.failuresBeforeRediscovery] failed connection
 *   attempts in a row. A connection that broke soon after it was made counts as failed, too.
 * - A device that kept failing is passed over while the search finds others. If it finds none but
 *   failing ones, the connector waits as if it had found nothing.
 * - When it starts again (e.g. Wi-Fi is back), it first tries the device it found last time:
 *   that costs one connection attempt instead of a search. If the attempt fails, it searches.
 * - When a search finds nothing, it searches again after [Config.firstDiscoveryRetryMs], then
 *   at growing intervals up to [Config.retryDiscoveryMs]: right after joining a network the first
 *   search can come too early.
 * - It only ever uses addresses that pass [isAllowedHost]. Others are left out of the search
 *   results, and a manual address that does not pass counts as not set.
 */
class HeosConnector(
    private val client: HeosClient,
    private val scope: CoroutineScope,
    private val config: Config = Config(),
    private val discover: suspend () -> List<String> = { HeosDiscovery.discover() },
    private val isAllowedHost: (String) -> Boolean = LocalAddress::isPrivateIpv4,
    private val log: DebugLog = DebugLog.NONE,
) {
    data class Config(
        val failuresBeforeRediscovery: Int = 3,
        val retryDiscoveryMs: Long = 15_000,
        val firstDiscoveryRetryMs: Long = 1_000,
    )

    sealed interface Status {
        data object Idle : Status
        data object Discovering : Status
        data object NoDeviceFound : Status
        data class Using(val host: String, val manual: Boolean) : Status
    }

    private val _status = MutableStateFlow<Status>(Status.Idle)
    val status: StateFlow<Status> = _status.asStateFlow()

    private var job: Job? = null

    /** The device discovery found last, while it has not failed since. */
    @Volatile
    private var lastHost: String? = null

    /** Follows [manualHost]: an allowed address is used as is, anything else means discovery. */
    fun start(manualHost: Flow<String?>) {
        job?.cancel()
        job = scope.launch {
            manualHost.distinctUntilChanged().collectLatest { manual ->
                val host = manual?.trim()?.takeIf(isAllowedHost)
                if (host != null) {
                    log.d { "connector: using manual address $host" }
                    _status.value = Status.Using(host, manual = true)
                    client.start(host)
                } else {
                    lastHost?.let { tryLastHost(it) }
                    discoveryLoop()
                }
            }
        }
    }

    suspend fun stop() {
        job?.cancel()
        job = null
        client.stop()
        _status.value = Status.Idle
    }

    /** Uses [host] while it works; returns when the first attempt or later ones keep failing. */
    private suspend fun tryLastHost(host: String) {
        log.d { "connector: trying $host from last time" }
        _status.value = Status.Using(host, manual = false)
        client.start(host)
        val first = client.connectionState.first {
            it == HeosClient.ConnectionState.Connected(host) ||
                (it is HeosClient.ConnectionState.Connecting && it.host == host && it.attempt > 1)
        }
        if (first is HeosClient.ConnectionState.Connected) {
            useUntilFailing(host)
        } else {
            log.d { "connector: $host from last time does not answer, searching" }
            lastHost = null
            client.stop()
        }
    }

    private suspend fun discoveryLoop() {
        val firstRetryMs = minOf(config.firstDiscoveryRetryMs, config.retryDiscoveryMs)
        var retryMs = firstRetryMs
        val failing = mutableSetOf<String>()
        while (true) {
            _status.value = Status.Discovering
            log.d { "connector: discovery started" }
            val hosts = try {
                discover()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.d { "connector: discovery failed: ${e.javaClass.simpleName} ${e.message.orEmpty()}" }
                emptyList()
            }
            log.d { "connector: discovery found ${hosts.ifEmpty { listOf("nothing") }.joinToString()}" }
            val host = hosts.firstOrNull { isAllowedHost(it) && it !in failing }
            if (host == null) {
                _status.value = Status.NoDeviceFound
                failing.clear() // give them another chance after the wait
                delay(retryMs)
                retryMs = (retryMs * 2).coerceAtMost(config.retryDiscoveryMs)
                continue
            }
            lastHost = host
            _status.value = Status.Using(host, manual = false)
            client.start(host)
            useUntilFailing(host)
            if (client.wasHealthy) {
                failing.clear()
                retryMs = firstRetryMs
            } else {
                failing += host
            }
        }
    }

    /** Waits until [host] keeps failing, then stops the client so another device can be searched. */
    private suspend fun useUntilFailing(host: String) {
        client.connectionState.first {
            it is HeosClient.ConnectionState.Connecting && it.attempt > config.failuresBeforeRediscovery
        }
        log.d { "connector: $host keeps failing, searching again" }
        lastHost = null
        client.stop()
    }
}