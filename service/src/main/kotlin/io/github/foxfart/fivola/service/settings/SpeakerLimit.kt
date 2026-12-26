// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.settings

/**
 * A speaker's own maximum volume.
 *
 * @param name the speaker's name when the limit was set, to show it while HEOS is not connected.
 */
data class SpeakerLimit(val name: String, val maxLevel: Int) {

    internal companion object {
        /** One `pid:maxLevel:name` entry per speaker. The name comes last because it may contain colons. */
        fun encode(limits: Map<Int, SpeakerLimit>): Set<String> =
            limits.mapTo(mutableSetOf()) { (pid, limit) -> "$pid:${limit.maxLevel}:${limit.name}" }

        /** Leaves out entries that are not valid. */
        fun decode(entries: Set<String>): Map<Int, SpeakerLimit> = entries.mapNotNull { entry ->
            val parts = entry.split(':', limit = 3)
            val pid = parts[0].toIntOrNull() ?: return@mapNotNull null
            val maxLevel = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it in FivolaSettings.MAX_LEVEL_RANGE }
            if (maxLevel == null || parts.size < 3) null else pid to SpeakerLimit(parts[2], maxLevel)
        }.toMap()
    }
}
