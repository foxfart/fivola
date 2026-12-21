// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.tile

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.foxfart.fivola.service.EngineProvider
import io.github.foxfart.fivola.service.R

/** Quick Settings tile that switches fine volume steps on and off. */
class MainSwitchTileService : TileService() {

    private val provider get() = application as EngineProvider

    override fun onStartListening() {
        super.onStartListening()
        update(provider.engine.settings.value.enabled)
    }

    override fun onClick() {
        super.onClick()
        val enabled = !provider.engine.settings.value.enabled
        provider.setMainSwitch(enabled)
        // The setting is stored asynchronously; show the new state right away.
        update(enabled)
    }

    private fun update(enabled: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = getString(if (enabled) R.string.tile_on else R.string.tile_off)
        }
        tile.updateTile()
    }
}
