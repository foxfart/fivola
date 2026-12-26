// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VolumeControllerTest {

    private val livingRoom = VolumeTarget.Player(Scenarios.LIVING_ROOM, "Living room")
    private val group = VolumeTarget.Group(Scenarios.OFFICE, "Office + Kitchen")
    private val fine = VolumeSettings(step = 1, maxLevel = 100)

    @Test
    fun singlePressSetsAbsoluteLevel() = runTest {
        val sent = mutableListOf<Pair<VolumeTarget, Int>>()
        val c = VolumeController(this, { t, l -> sent += t to l })
        assertEquals(13, c.press(VolumeDirection.UP, livingRoom, knownLevel = 12, settings = fine).level)
        advanceUntilIdle()
        assertEquals(listOf(livingRoom to 13), sent)
    }

    @Test
    fun fastPressesBuildOnEachOtherAndAreMerged() = runTest {
        val sent = mutableListOf<Int>()
        val gate = CompletableDeferred<Unit>()
        val c = VolumeController(this, { _, l -> sent += l; if (sent.size == 1) gate.await() })
        c.press(VolumeDirection.UP, livingRoom, 12, fine) // sends 13, blocks
        runCurrent()
        // The device still reports 12 while we are busy; presses continue from 13.
        repeat(4) { c.press(VolumeDirection.UP, livingRoom, 12, fine) }
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf(13, 17), sent)
    }

    @Test
    fun deviceLevelCountsAgainAfterQuietPeriod() = runTest {
        val sent = mutableListOf<Int>()
        val c = VolumeController(this, { _, l -> sent += l }, quietPeriodMs = 1_000)
        c.press(VolumeDirection.UP, livingRoom, 12, fine)
        advanceTimeBy(500)
        // Within the burst, a stale known level is ignored.
        assertEquals(14, c.press(VolumeDirection.UP, livingRoom, 12, fine).level)
        advanceTimeBy(2_000)
        // Someone turned the knob on the speaker meanwhile: 30 is the new base.
        assertEquals(29, c.press(VolumeDirection.DOWN, livingRoom, 30, fine).level)
        advanceUntilIdle()
        assertEquals(listOf(13, 14, 29), sent)
    }

    @Test
    fun respectsMaximumAndZero() = runTest {
        val c = VolumeController(this, { _, _ -> })
        val capped = VolumeSettings(step = 5, maxLevel = 40)
        assertEquals(40, c.press(VolumeDirection.UP, livingRoom, 38, capped).level)
        assertEquals(40, c.press(VolumeDirection.UP, livingRoom, 38, capped).level)
        c.reset()
        // Already above the maximum (set in the HEOS app): up keeps it, down goes to the maximum.
        assertEquals(55, c.press(VolumeDirection.UP, livingRoom, 55, capped).level)
        assertEquals(40, c.press(VolumeDirection.DOWN, livingRoom, 55, capped).level)
        assertEquals(35, c.press(VolumeDirection.DOWN, livingRoom, 55, capped).level)
        c.reset()
        assertEquals(0, c.press(VolumeDirection.DOWN, livingRoom, 3, capped).level)
        assertEquals(0, c.press(VolumeDirection.DOWN, livingRoom, 3, capped).level)
    }

    @Test
    fun switchingTargetStartsFresh() = runTest {
        val sent = mutableListOf<Pair<VolumeTarget, Int>>()
        val c = VolumeController(this, { t, l -> sent += t to l })
        c.press(VolumeDirection.UP, livingRoom, 12, fine)
        c.press(VolumeDirection.UP, group, 19, fine)
        advanceUntilIdle()
        assertEquals(group to 20, sent.last())
    }

    @Test
    fun failureIsReportedAndNextPressStartsFromDeviceLevel() = runTest {
        var fail = true
        val sent = mutableListOf<Int>()
        val c = VolumeController(this, { _, l -> if (fail) error("offline") else sent += l })
        val feedback = mutableListOf<VolumeFeedback>()
        val collector = launchCollect(c, feedback)
        c.press(VolumeDirection.UP, livingRoom, 12, fine)
        advanceUntilIdle()
        assertTrue(feedback.any { it is VolumeFeedback.Failed })
        fail = false
        assertEquals(13, c.press(VolumeDirection.UP, livingRoom, 12, fine).level)
        advanceUntilIdle()
        assertEquals(listOf(13), sent)
        collector.cancel()
    }

    @Test
    fun feedbackReportsLimits() = runTest {
        val c = VolumeController(this, { _, _ -> })
        val feedback = mutableListOf<VolumeFeedback>()
        val collector = launchCollect(c, feedback)
        runCurrent()
        c.press(VolumeDirection.UP, livingRoom, 99, fine)
        c.press(VolumeDirection.UP, livingRoom, 99, fine)
        runCurrent()
        assertEquals(
            listOf(
                VolumeFeedback.Changed(livingRoom, 100, atLimit = true, previousLevel = 99),
                VolumeFeedback.Changed(livingRoom, 100, atLimit = true, previousLevel = 100),
            ),
            feedback,
        )
        collector.cancel()
    }

    private fun kotlinx.coroutines.CoroutineScope.launchCollect(c: VolumeController, into: MutableList<VolumeFeedback>) =
        launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { c.feedback.collect { into += it } }
}
