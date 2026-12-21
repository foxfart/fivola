// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola

import android.app.Application
import io.github.foxfart.fivola.service.EngineProvider
import io.github.foxfart.fivola.service.engine.InterceptionEngine
import io.github.foxfart.fivola.service.media.SpotifySessionMonitor

class FivolaApplication : Application(), EngineProvider {

    /** The app's dependency graph. Created once, handed to services and ViewModels. */
    lateinit var graph: AppGraph
        private set

    override val engine: InterceptionEngine get() = graph.engine

    override val spotifySessionMonitor: SpotifySessionMonitor get() = graph.spotifySessionMonitor

    override fun startEngine() = graph.start()

    override fun refreshPermissions() = graph.refreshPermissions()

    override fun setMainSwitch(enabled: Boolean) = graph.setMainSwitch(enabled)

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        graph.refreshPermissions()
    }
}
