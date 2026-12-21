// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.heos

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Generic envelope of a line received from the HEOS CLI.
 *
 * Only the outer structure is interpreted here: the `heos` object (command, result,
 * message) and the optional `payload`. Typed models for individual commands (players, groups,
 * now playing, volume) are in HeosModel.kt, checked against the official specification.
 */
data class HeosMessage(
    val command: String,
    val result: String?,
    val message: String?,
    val payload: JsonElement?,
    val raw: String,
) {
    /** Interim answer while the device is still working on a command (spec 3.2). */
    val isUnderProcess: Boolean get() = message?.trim() == "command under process"

    /** True for asynchronous change events, which use the `event/` command group. */
    val isEvent: Boolean get() = command.startsWith("event/")

    /** Parses the `message` field (`key=value&key2=value2`, spec 2.1.2.1) into a map; values are decoded. */
    fun messageParameters(): Map<String, String> =
        message.orEmpty()
            .split('&')
            .filter { it.isNotEmpty() }
            .associate { part ->
                val idx = part.indexOf('=')
                if (idx < 0) part to "" else part.substring(0, idx) to HeosCommand.decode(part.substring(idx + 1))
            }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** Returns null if [line] is not a well-formed HEOS message. */
        fun parse(line: String): HeosMessage? {
            val root = try {
                json.parseToJsonElement(line) as? JsonObject
            } catch (_: Exception) {
                null
            } ?: return null
            val heos = root["heos"] as? JsonObject ?: return null
            val command = heos.string("command") ?: return null
            return HeosMessage(
                command = command,
                result = heos.string("result"),
                message = heos.string("message"),
                payload = root["payload"],
                raw = line,
            )
        }

        private fun JsonObject.string(key: String): String? =
            (this[key] ?: return null).let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
    }
}
