// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.core

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VolumeKeyHandlerTest {

    private val livingRoom = VolumeTarget.Player(Scenarios.LIVING_ROOM, "Living room")
    private val intercept = Decision.Intercept(livingRoom, 12)
    private val pass = Decision.PassThrough(Decision.Reason.SPOTIFY_NOT_REMOTE)

    private class Setup(scope: TestScope, var decision: Decision) {
        val sent = mutableListOf<Int>()
        val controller = VolumeController(scope, { _, l -> sent += l }, quietPeriodMs = 10_000)
        val handler = VolumeKeyHandler(
            scope, controller, { decision }, { VolumeSettings(step = 1) },
            { RepeatSettings(initialDelayMs = 400, intervalMs = 100) }, { 0L },
        )
    }

    @Test
    fun passesThroughWholeKeyPress() = runTest {
        val s = Setup(this, pass)
        assertFalse(s.handler.onKeyDown(VolumeDirection.UP, 0))
        assertFalse(s.handler.onKeyDown(VolumeDirection.UP, 1))
        assertFalse(s.handler.onKeyUp(VolumeDirection.UP))
        advanceUntilIdle()
        assertTrue(s.sent.isEmpty())
        assertEquals(pass, s.handler.log.value.single().decision)
    }

    @Test
    fun interceptsShortPressOnce() = runTest {
        val s = Setup(this, intercept)
        assertTrue(s.handler.onKeyDown(VolumeDirection.UP, 0))
        runCurrent()
        advanceTimeBy(100)
        assertTrue(s.handler.onKeyUp(VolumeDirection.UP))
        advanceUntilIdle()
        assertEquals(listOf(13), s.sent)
    }

    @Test
    fun holdingRepeatsUntilRelease() = runTest {
        val s = Setup(this, intercept)
        s.handler.onKeyDown(VolumeDirection.DOWN, 0)
        // system repeat events while held are consumed but do not add steps
        repeat(5) { assertTrue(s.handler.onKeyDown(VolumeDirection.DOWN, it + 1)) }
        advanceTimeBy(400 + 100 * 4 + 1) // first step, then repeats at 400, 500, 600, 700, 800
        assertTrue(s.handler.onKeyUp(VolumeDirection.DOWN))
        advanceUntilIdle()
        assertEquals(6, 12 - s.sent.last())
    }

    @Test
    fun decisionChangeMidPressDoesNotSplitTheKeyPress() = runTest {
        val s = Setup(this, intercept)
        assertTrue(s.handler.onKeyDown(VolumeDirection.UP, 0))
        s.decision = pass // e.g. Spotify paused/stopped while the key is held
        advanceTimeBy(1_000)
        // still consumed up to and including the release, but no more steps
        assertTrue(s.handler.onKeyDown(VolumeDirection.UP, 3))
        assertTrue(s.handler.onKeyUp(VolumeDirection.UP))
        advanceUntilIdle()
        assertEquals(listOf(13), s.sent)
        // the next press is passed through
        assertFalse(s.handler.onKeyDown(VolumeDirection.UP, 0))
        assertFalse(s.handler.onKeyUp(VolumeDirection.UP))
    }

    @Test
    fun keyUpWithoutKnownDownIsPassedThrough() = runTest {
        val s = Setup(this, intercept)
        assertFalse(s.handler.onKeyUp(VolumeDirection.DOWN))
    }
}
