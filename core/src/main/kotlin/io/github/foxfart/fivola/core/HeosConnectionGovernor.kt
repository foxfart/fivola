// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Keeps the HEOS connection only while it is useful:
 *
 * - only on a local network (Wi-Fi/Ethernet), never on mobile data,
 * - only while there is demand: Spotify plays remotely, or the app is open,
 * - after the demand ends, the connection lingers for [lingerMs] (a pause in Spotify or switching
 *   tracks should not cost a reconnect), then it is closed,
 * - when the local network changes (other Wi-Fi, reconnect after leaving home), the connection
 *   is started anew so discovery runs again.
 *
 * [start] (re)starts discovery and connection; [stop] ends them.
 */
class HeosConnectionGovernor(
    private val scope: CoroutineScope,
    private val localNetwork: Flow<String?>,
    private val demand: Flow<Boolean>,
    private val start: () -> Unit,
    private val stop: suspend () -> Unit,
    private val lingerMs: Long = 120_000,
) {
    private var job: Job? = null
    /** Network the connection was started on, or null when stopped. */
    private var runningOn: String? = null

    fun launch() {
        if (job != null) return
        job = scope.launch {
            combine(localNetwork, demand) { network, wanted -> network to wanted }
                .distinctUntilChanged()
                .collectLatest { (network, wanted) ->
                    when {
                        network != null && wanted -> if (runningOn != network) {
                            start()
                            runningOn = network
                        }
                        runningOn == null -> Unit
                        network == null -> shutDown()
                        else -> {
                            delay(lingerMs) // cancelled if demand comes back in time
                            shutDown()
                        }
                    }
                }
        }
    }

    private suspend fun shutDown() {
        stop()
        runningOn = null
    }
}
