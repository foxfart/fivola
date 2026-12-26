// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.core

import io.github.foxfart.fivola.heos.HeosSystemState

/** The maximum volume of every speaker: [default], unless the speaker has its own maximum. */
data class SpeakerMaximums(val default: Int, val byPid: Map<Int, Int> = emptyMap()) {
    fun of(pid: Int): Int = byPid[pid] ?: default
}

/**
 * Finds the highest level that may be set on a target right now.
 *
 * For a single speaker that is its maximum. A group has one level for speakers that may have
 * different maximums and play at different levels: the level of its loudest member. The maximum of
 * a group is the highest level at which no member gets above its own maximum. How HEOS spreads a
 * new group level over the members was measured on real devices (docs/findings.md):
 *
 * - Down: every member keeps its share of the group level, so all reach 0 together.
 * - Up: every member keeps its share of the way to 100, so quieter members rise a little more than
 *   the group. Turning a group down and up again therefore brings its members closer together, and
 *   its maximum can become lower.
 *
 * While a group's volume changes, the new levels of the group and its members arrive one by one,
 * some of them twice. A mix of old and new levels could allow too much, so the maximum can only
 * become lower until the levels have not changed for [settleMs].
 *
 * [resolve] must be called on every change of its inputs, and may be called at any time from any
 * thread; it never waits for anything slow.
 */
class MaxLevelResolver(
    private val settleMs: Long = DEFAULT_SETTLE_MS,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** The level of a group and those of its members, by pid; null if unknown. */
    private data class Levels(val group: Int?, val members: Map<Int, Int?>)

    private data class Known(
        val gid: Int,
        val maximums: SpeakerMaximums,
        val levels: Levels,
        /** When [levels] last changed; null if they have not changed since the group became the target. */
        val changedAt: Long?,
        val maxLevel: Int,
    )

    private var known: Known? = null

    @Synchronized
    fun resolve(target: VolumeTarget, heos: HeosSystemState, maximums: SpeakerMaximums): Int = when (target) {
        is VolumeTarget.Player -> {
            known = null
            maximums.of(target.pid)
        }
        is VolumeTarget.Group -> resolveGroup(target.gid, levelsOf(target.gid, heos), maximums)
    }

    private fun resolveGroup(gid: Int, levels: Levels, maximums: SpeakerMaximums): Int {
        val now = clock()
        val before = known?.takeIf {
            it.gid == gid && it.maximums == maximums && it.levels.members.keys == levels.members.keys
        }
        val next = when {
            before == null -> Known(gid, maximums, levels, changedAt = null, maxLevel = calculate(levels, maximums))
            // The last levels had settled before this change, so they are the ones to calculate with.
            levels != before.levels -> {
                val held = if (before.isSettled(now)) calculate(before.levels, maximums) else before.maxLevel
                before.copy(
                    levels = levels,
                    changedAt = now,
                    maxLevel = if (levels.areComplete()) minOf(held, calculate(levels, maximums)) else held,
                )
            }
            before.isSettled(now) -> before.copy(changedAt = null, maxLevel = calculate(levels, maximums))
            else -> before
        }
        known = next
        return next.maxLevel
    }

    /** False while the group already has its new level and its loudest member does not, or the other way round. */
    private fun Levels.areComplete(): Boolean = group != null && group == members.values.filterNotNull().maxOrNull()

    // A clock that was set back must not extend the wait.
    private fun Known.isSettled(now: Long) = changedAt == null || now - changedAt !in 0 until settleMs

    /** Members that HEOS does not list as players, such as the hidden half of a stereo pair, are left out. */
    private fun levelsOf(gid: Int, heos: HeosSystemState): Levels {
        val members = heos.groups[gid]?.members.orEmpty().mapNotNull { heos.players[it.pid] }
        return Levels(heos.groupVolumes[gid], members.associate { it.player.pid to it.volume })
    }

    private fun calculate(levels: Levels, maximums: SpeakerMaximums): Int {
        val lowest = levels.members.keys.minOfOrNull(maximums::of) ?: return maximums.default
        val group = levels.group ?: return lowest
        // With a level missing, only the lowest maximum is certain not to be too high.
        return levels.members.minOf { (pid, level) -> groupMaximum(group, level ?: return lowest, maximums.of(pid)) }
    }

    /**
     * The highest group level at which a member that is at [level] now gets no higher than [maximum].
     * HEOS rounds to the nearest whole level, so the exact value has to stay below [maximum] + 0.5;
     * both sides are doubled to calculate with whole numbers.
     */
    private fun groupMaximum(group: Int, level: Int, maximum: Int): Int {
        if (level > maximum) return highestBelow((2 * maximum + 1) * group, 2 * level).coerceAtLeast(0)
        if (level == MAX_LEVEL) return MAX_LEVEL
        val room = maximum - level
        val rise = highestBelow((2 * room + 1) * (MAX_LEVEL - group), 2 * (MAX_LEVEL - level))
        return group + rise.coerceIn(0, room)
    }

    /** The highest n for which n * [factor] is less than [bound]. */
    private fun highestBelow(bound: Int, factor: Int): Int = Math.floorDiv(bound - 1, factor)

    companion object {
        /** All levels of a volume change arrive well within this time. */
        const val DEFAULT_SETTLE_MS = 1_000L

        private const val MAX_LEVEL = 100
    }
}
