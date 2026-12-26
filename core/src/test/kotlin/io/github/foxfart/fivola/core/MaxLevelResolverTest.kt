// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.core

import io.github.foxfart.fivola.core.Scenarios.KITCHEN
import io.github.foxfart.fivola.core.Scenarios.LIVING_ROOM
import io.github.foxfart.fivola.core.Scenarios.OFFICE
import io.github.foxfart.fivola.core.Scenarios.system
import io.github.foxfart.fivola.heos.HeosSystemState
import org.junit.Assert.assertEquals
import org.junit.Test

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
    fun `a group may rise by the room of the speaker closest to its maximum`() {
        assertEquals(35, resolve(grouped(group = 30, livingRoom = 30, kitchen = 20)))
    }

    @Test
    fun `the group level does not have to be the one of the loudest speaker`() {
        assertEquals(30, resolve(grouped(group = 25, livingRoom = 30, kitchen = 20)))
    }

    @Test
    fun `a group comes down by as much as a speaker is above its maximum`() {
        assertEquals(27, resolve(grouped(group = 30, livingRoom = 30, kitchen = 28)))
        assertEquals(0, resolve(grouped(group = 10, livingRoom = 10, kitchen = 90), maximums.copy(default = 5)))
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
        assertEquals(35, resolve(grouped(group = 30, livingRoom = 30, kitchen = 20)))
        now += 5_000
        assertEquals(35, resolve(grouped(group = 34, livingRoom = 30, kitchen = 20)))
        now += 100
        assertEquals(35, resolve(grouped(group = 34, livingRoom = 34, kitchen = 20)))
        now += 100
        assertEquals(35, resolve(grouped(group = 34, livingRoom = 34, kitchen = 24)))
        now += 1_000
        assertEquals(35, resolve(grouped(group = 34, livingRoom = 34, kitchen = 24)))
    }

    @Test
    fun `a change on one speaker counts once the levels have settled`() {
        resolve(grouped(group = 30, livingRoom = 30, kitchen = 20))
        val turnedDown = grouped(group = 30, livingRoom = 30, kitchen = 10)
        now += 5_000
        assertEquals(35, resolve(turnedDown))
        now += 999
        assertEquals(35, resolve(turnedDown))
        now += 1
        assertEquals(40, resolve(turnedDown))
    }

    @Test
    fun `settled levels count even if the next change comes before the next look`() {
        resolve(grouped(group = 30, livingRoom = 30, kitchen = 10))
        now += 5_000
        resolve(grouped(group = 30, livingRoom = 30, kitchen = 22))
        now += 5_000
        assertEquals(33, resolve(grouped(group = 31, livingRoom = 30, kitchen = 22)))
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
