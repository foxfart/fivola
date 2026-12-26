// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.core

import io.github.foxfart.fivola.core.Scenarios.KITCHEN
import io.github.foxfart.fivola.core.Scenarios.LIVING_ROOM
import io.github.foxfart.fivola.core.Scenarios.OFFICE
import io.github.foxfart.fivola.core.Scenarios.system
import io.github.foxfart.fivola.heos.HeosSystemState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt
import kotlin.random.Random

class MaxLevelResolverTest {

    private var now = 0L
    private val resolver = MaxLevelResolver(settleMs = 1_000, clock = { now })
    private val maximums = SpeakerMaximums(default = 25, byPid = mapOf(LIVING_ROOM to 40))
    private val group = VolumeTarget.Group(LIVING_ROOM, "Living room + Kitchen")

    private fun grouped(group: Int?, livingRoom: Int, kitchen: Int): HeosSystemState = system(
        groups = mapOf(LIVING_ROOM to listOf(LIVING_ROOM, KITCHEN)),
        volumes = mapOf(LIVING_ROOM to livingRoom, KITCHEN to kitchen),
        groupVolumes = group?.let { mapOf(LIVING_ROOM to it) }.orEmpty(),
    )

    private fun resolve(heos: HeosSystemState, maximums: SpeakerMaximums = this.maximums) =
        resolver.resolve(group, heos, maximums)

    @Test
    fun `a single speaker has its own maximum or the common one`() {
        assertEquals(40, resolver.resolve(VolumeTarget.Player(LIVING_ROOM, "Living room"), system(), maximums))
        assertEquals(25, resolver.resolve(VolumeTarget.Player(OFFICE, "Office"), system(), maximums))
    }

    @Test
    fun `a group rises until the first speaker reaches its maximum`() {
        // At 34, the kitchen gets to 20 + 80 * 4 / 70 = 24.6, which HEOS rounds to 25.
        assertEquals(34, resolve(grouped(group = 30, livingRoom = 30, kitchen = 20)))
        assertEquals(40, resolve(grouped(group = 30, livingRoom = 30, kitchen = 5), SpeakerMaximums(40)))
        assertEquals(35, resolve(grouped(group = 34, livingRoom = 34, kitchen = 24)))
    }

    @Test
    fun `a group does not rise when one speaker is at its maximum`() {
        assertEquals(30, resolve(grouped(group = 30, livingRoom = 30, kitchen = 25)))
        assertEquals(100, resolve(grouped(group = 100, livingRoom = 100, kitchen = 100), SpeakerMaximums(100)))
    }

    @Test
    fun `a group comes down until a speaker above its maximum is at it`() {
        assertEquals(27, resolve(grouped(group = 30, livingRoom = 30, kitchen = 28)))
        assertEquals(5, resolve(grouped(group = 90, livingRoom = 10, kitchen = 90), maximums.copy(default = 5)))
    }

    @Test
    fun `without own maximums the loudest speaker stops at the common one`() {
        assertEquals(25, resolve(grouped(group = 20, livingRoom = 20, kitchen = 12), SpeakerMaximums(25)))
    }

    @Test
    fun `the lowest maximum applies while the group level is unknown`() {
        assertEquals(25, resolve(grouped(group = null, livingRoom = 30, kitchen = 20)))
    }

    @Test
    fun `the common maximum applies to a group without known members`() {
        assertEquals(25, resolve(system()))
    }

    @Test
    fun `levels that arrive one by one do not raise the maximum`() {
        assertEquals(34, resolve(grouped(group = 30, livingRoom = 30, kitchen = 20)))
        now += 5_000
        assertEquals(34, resolve(grouped(group = 33, livingRoom = 30, kitchen = 20)))
        now += 5
        assertEquals(34, resolve(grouped(group = 33, livingRoom = 33, kitchen = 20)))
        now += 5
        assertEquals(34, resolve(grouped(group = 33, livingRoom = 33, kitchen = 23)))
    }

    @Test
    fun `a group level that arrives before the members does not lower the maximum`() {
        resolve(grouped(group = 30, livingRoom = 30, kitchen = 20))
        now += 5_000
        assertEquals(34, resolve(grouped(group = 5, livingRoom = 30, kitchen = 20)))
    }

    @Test
    fun `down and up again in one go does not take a quiet speaker above its maximum`() {
        assertEquals(34, resolve(grouped(group = 30, livingRoom = 30, kitchen = 20)))
        now += 5_000
        // Now the speakers are only 3 apart, so the kitchen reaches 25 earlier.
        assertEquals(27, resolve(grouped(group = 9, livingRoom = 9, kitchen = 6)))
        now += 100
        assertEquals(27, resolve(grouped(group = 27, livingRoom = 27, kitchen = 25)))
    }

    @Test
    fun `no speaker gets above its maximum, whatever the volume does`() {
        val random = Random(1)
        repeat(2_000) {
            val maximums = SpeakerMaximums(random.nextInt(5, 60), mapOf(LIVING_ROOM to random.nextInt(5, 101)))
            var livingRoom = random.nextInt(0, maximums.of(LIVING_ROOM) + 1)
            var kitchen = random.nextInt(0, maximums.of(KITCHEN) + 1)
            repeat(30) {
                val group = maxOf(livingRoom, kitchen)
                val maxLevel = resolve(grouped(group, livingRoom, kitchen), maximums)
                val wanted = random.nextInt(0, 101).coerceAtMost(maxLevel)
                livingRoom = heosLevel(livingRoom, group, wanted)
                kitchen = heosLevel(kitchen, group, wanted)
                assertTrue("living room $livingRoom, $maximums", livingRoom <= maximums.of(LIVING_ROOM))
                assertTrue("kitchen $kitchen, $maximums", kitchen <= maximums.of(KITCHEN))
                now += if (random.nextBoolean()) 100 else 5_000
            }
        }
    }

    /** What HEOS makes of a member at [level] when its group goes from [from] to [to] (docs/findings.md). */
    private fun heosLevel(level: Int, from: Int, to: Int): Int = when {
        to < from -> (level.toDouble() * to / from).roundToInt()
        to > from -> (level + (100.0 - level) * (to - from) / (100 - from)).roundToInt()
        else -> level
    }

    @Test
    fun `the lowest maximum applies while the group does not have the level of its loudest speaker`() {
        assertEquals(25, resolve(grouped(group = 25, livingRoom = 30, kitchen = 20)))
        assertEquals(25, resolve(grouped(group = 34, livingRoom = 30, kitchen = 20)))
        assertFalse(MaxLevelResolver.followsLoudestMember(LIVING_ROOM, grouped(25, livingRoom = 30, kitchen = 20)))
        assertTrue(MaxLevelResolver.followsLoudestMember(LIVING_ROOM, grouped(30, livingRoom = 30, kitchen = 20)))
    }

    @Test
    fun `a group whose speakers do not report new levels cannot creep up`() {
        var group = 30
        repeat(20) {
            val maxLevel = resolve(grouped(group, livingRoom = 30, kitchen = 20))
            group = maxOf(group, maxLevel) // "up" as far as it goes; nothing happens above the maximum
            now += 5_000
        }
        assertEquals(34, group)
        assertEquals(25, resolve(grouped(group, livingRoom = 30, kitchen = 20)))
    }

    @Test
    fun `a group that reports the average of its speakers stays below the lowest maximum`() {
        val random = Random(2)
        repeat(500) {
            val maximums = SpeakerMaximums(random.nextInt(5, 60), mapOf(LIVING_ROOM to random.nextInt(60, 101)))
            var livingRoom = random.nextInt(0, maximums.default)
            var kitchen = random.nextInt(0, maximums.default)
            repeat(30) {
                val group = (livingRoom + kitchen) / 2
                val wanted = random.nextInt(0, 101).coerceAtMost(resolve(grouped(group, livingRoom, kitchen), maximums))
                assertTrue("$wanted, $maximums", wanted <= maximums.default)
                livingRoom = (livingRoom + wanted - group).coerceIn(0, 100)
                kitchen = (kitchen + wanted - group).coerceIn(0, 100)
                now += if (random.nextBoolean()) 100 else 5_000
            }
        }
    }

    @Test
    fun `a group never gets a maximum above the highest one of its speakers, whatever is reported`() {
        val random = Random(3)
        repeat(50_000) {
            val levels = grouped(random.nextInt(0, 101), random.nextInt(0, 101), random.nextInt(0, 101))
            assertTrue(resolve(levels) in 0..40)
            now += random.nextLong(0, 2_000)
        }
    }

    @Test
    fun `the simulated group behaves like the measured one`() {
        assertEquals(listOf(14, 12, 13), listOf(heosLevel(1, 8, 20), heosLevel(1, 10, 20), heosLevel(2, 9, 19)))
        assertEquals(listOf(14, 12, 3), listOf(heosLevel(15, 20, 19), heosLevel(14, 19, 16), heosLevel(10, 15, 5)))
    }

    @Test
    fun `a change on one speaker counts once the levels have settled`() {
        resolve(grouped(group = 30, livingRoom = 30, kitchen = 20))
        val turnedDown = grouped(group = 30, livingRoom = 30, kitchen = 5)
        now += 5_000
        assertEquals(34, resolve(turnedDown))
        now += 999
        assertEquals(34, resolve(turnedDown))
        now += 1
        assertEquals(40, resolve(turnedDown))
    }

    @Test
    fun `settled levels count even if the next change comes before the next look`() {
        resolve(grouped(group = 30, livingRoom = 30, kitchen = 20))
        now += 5_000
        assertEquals(34, resolve(grouped(group = 30, livingRoom = 30, kitchen = 5)))
        now += 5_000
        assertEquals(40, resolve(grouped(group = 31, livingRoom = 30, kitchen = 5)))
    }

    @Test
    fun `new maximums and new members count at once`() {
        resolve(grouped(group = 30, livingRoom = 30, kitchen = 20))
        assertEquals(31, resolve(grouped(group = 30, livingRoom = 30, kitchen = 20), maximums.copy(default = 21)))
        val otherMembers = system(
            groups = mapOf(LIVING_ROOM to listOf(LIVING_ROOM, OFFICE)),
            volumes = mapOf(LIVING_ROOM to 30, OFFICE to 24),
            groupVolumes = mapOf(LIVING_ROOM to 30),
        )
        assertEquals(31, resolve(otherMembers))
    }
}
