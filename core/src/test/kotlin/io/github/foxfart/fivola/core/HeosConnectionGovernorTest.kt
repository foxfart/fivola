// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.core

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HeosConnectionGovernorTest {

    private class Setup(scope: TestScope) {
        val network = MutableStateFlow<String?>("home-wifi")
        val demand = MutableStateFlow(false)
        val calls = mutableListOf<String>()
        val governor = HeosConnectionGovernor(
            scope.backgroundScope, network, demand,
            start = { calls += "start" }, stop = { calls += "stop" }, lingerMs = 1_000,
        ).also { it.launch() }
    }

    @Test
    fun connectsOnlyWithDemandOnLocalNetwork() = runTest {
        val s = Setup(this)
        runCurrent()
        assertEquals(emptyList<String>(), s.calls)
        s.demand.value = true
        runCurrent()
        assertEquals(listOf("start"), s.calls)
    }

    @Test
    fun lingersAfterDemandEndsThenStops() = runTest {
        val s = Setup(this)
        s.demand.value = true
        runCurrent()
        s.demand.value = false
        advanceTimeBy(500)
        s.demand.value = true // e.g. next track: demand back within the linger time
        runCurrent()
        assertEquals(listOf("start"), s.calls)
        s.demand.value = false
        advanceTimeBy(1_001)
        runCurrent()
        assertEquals(listOf("start", "stop"), s.calls)
    }

    @Test
    fun stopsAtOnceWhenLeavingTheNetwork() = runTest {
        val s = Setup(this)
        s.demand.value = true
        runCurrent()
        s.network.value = null // mobile data only
        runCurrent()
        assertEquals(listOf("start", "stop"), s.calls)
        s.network.value = "home-wifi"
        runCurrent()
        assertEquals(listOf("start", "stop", "start"), s.calls)
    }

    @Test
    fun restartsWhenTheNetworkChanges() = runTest {
        val s = Setup(this)
        s.demand.value = true
        runCurrent()
        s.network.value = "other-wifi"
        runCurrent()
        assertEquals(listOf("start", "start"), s.calls)
    }

    @Test
    fun noDemandNoConnectionEvenOnWifi() = runTest {
        val s = Setup(this)
        s.network.value = "other-wifi"
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(emptyList<String>(), s.calls)
    }
}
