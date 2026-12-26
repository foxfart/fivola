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
 * different maximums and play at different levels, and the HEOS CLI specification does not say how
 * a new group level is spread over the members. The maximum of a group therefore comes from the
 * member with the least room left: the group may rise by as much as that speaker may still rise.
 * If a member is above its own maximum, the maximum of the group is lower than its current level
 * by the same amount.
 *
 * While a group's volume changes, the new levels of the group and its members arrive one by one.
 * Calculating with a mix of old and new levels could allow too much, so the maximum stays as it
 * is until the levels have not changed for [settleMs].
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
            levels != before.levels -> before.copy(
                levels = levels,
                changedAt = now,
                maxLevel = if (before.isSettled(now)) calculate(before.levels, maximums) else before.maxLevel,
            )
            before.isSettled(now) -> before.copy(changedAt = null, maxLevel = calculate(levels, maximums))
            else -> before
        }
        known = next
        return next.maxLevel
    }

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
        val room = levels.members.minOf { (pid, level) -> maximums.of(pid) - (level ?: return lowest) }
        return (group + room).coerceIn(0, MAX_LEVEL)
    }

    companion object {
        /** All levels of a volume change arrive well within this time. */
        const val DEFAULT_SETTLE_MS = 1_000L

        private const val MAX_LEVEL = 100
    }
}
