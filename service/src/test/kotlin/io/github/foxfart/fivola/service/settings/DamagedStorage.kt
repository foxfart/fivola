// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.settings

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.InterProcessCoordinator
import androidx.datastore.core.ReadScope
import androidx.datastore.core.Storage
import androidx.datastore.core.StorageConnection
import androidx.datastore.core.WriteScope
import androidx.datastore.core.createSingleProcessCoordinator
import androidx.datastore.preferences.core.Preferences

/** In-memory storage whose content cannot be parsed until something new is written. */
class DamagedStorage : Storage<Preferences> {
    private var content: Preferences? = null

    private inner class Scope : WriteScope<Preferences> {
        override suspend fun readData(): Preferences = content ?: throw CorruptionException("damaged")

        override suspend fun writeData(value: Preferences) {
            content = value
        }

        override fun close() = Unit
    }

    override fun createConnection() = object : StorageConnection<Preferences> {
        override val coordinator: InterProcessCoordinator = createSingleProcessCoordinator("damaged")

        override suspend fun <R> readScope(block: suspend ReadScope<Preferences>.(locked: Boolean) -> R): R =
            Scope().block(true)

        override suspend fun writeScope(block: suspend WriteScope<Preferences>.() -> Unit) = Scope().block()

        override fun close() = Unit
    }
}
