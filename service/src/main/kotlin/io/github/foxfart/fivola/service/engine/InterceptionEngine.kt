// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.engine

import io.github.foxfart.fivola.core.Decision
import io.github.foxfart.fivola.core.HeosConnectionGovernor
import io.github.foxfart.fivola.core.InterceptionInput
import io.github.foxfart.fivola.core.InterceptionPolicy
import io.github.foxfart.fivola.core.KeyLogEntry
import io.github.foxfart.fivola.core.MaxLevelResolver
import io.github.foxfart.fivola.core.Resolution
import io.github.foxfart.fivola.core.SpeakerMaximums
import io.github.foxfart.fivola.core.SpotifyStatus
import io.github.foxfart.fivola.core.TargetResolver
import io.github.foxfart.fivola.core.VolumeController
import io.github.foxfart.fivola.core.VolumeDirection
import io.github.foxfart.fivola.core.VolumeFeedback
import io.github.foxfart.fivola.core.VolumeKeyHandler
import io.github.foxfart.fivola.core.VolumeSettings
import io.github.foxfart.fivola.core.VolumeTarget
import io.github.foxfart.fivola.heos.DebugLog
import io.github.foxfart.fivola.heos.HeosClient
import io.github.foxfart.fivola.heos.d
import io.github.foxfart.fivola.service.settings.FivolaSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The heart of FIVOLA: decides for every volume key press whether it is intercepted, and if so
 * changes the volume of the HEOS player or group that Spotify Connect plays to.
 *
 * The key entry points ([onVolumeKeyDown], [onVolumeKeyUp], [onRemoteAdjust], [onRemoteSetLevel])
 * are synchronous and never block: they read the current state, ask the pure
 * [InterceptionPolicy] and hand HEOS commands to [scope].
 *
 * The HEOS connection is kept only while it is useful (see [HeosConnectionGovernor]): on a local
 * network, while Spotify plays via Connect or the app is in the foreground, plus a grace period.
 *
 * A speaker that does not take a volume change (an error, no answer, or no confirming volume
 * event) counts as unreachable, and from the next press on the keys for it pass through, so the
 * user is never left with keys that do nothing. While it is unreachable, its own address is
 * checked every [probeIntervalMs] and at once when the HEOS player list changes; the keys are
 * intercepted again as soon as it answers or HEOS connects anew. HEOS may keep reporting a
 * speaker for minutes after it lost power, so the first press after a pause of
 * [probeAfterPauseMs] also checks the speaker, off the key path. *
 * @param settings current user settings.
 * @param manualHost the manually configured HEOS address as stored, without a default value
 *   first, so a configured address is used right away instead of starting a search.
 * @param spotify what Spotify is doing on this phone.
 * @param notificationAccess whether FIVOLA may read the media sessions.
 * @param localNetwork the current Wi-Fi or Ethernet network as an opaque id, null without one.
 * @param screenOn whether the screen is on; a held key repeats only then.
 */
class InterceptionEngine(
    private val scope: CoroutineScope,
    private val heos: HeosLink,
    val settings: StateFlow<FivolaSettings>,
    private val manualHost: Flow<String?>,
    private val spotify: StateFlow<SpotifyStatus>,
    private val notificationAccess: StateFlow<Boolean>,
    localNetwork: StateFlow<String?>,
    initialPermissions: SystemPermissions,
    screenOn: () -> Boolean = { true },
    connectionLingerMs: Long = DEFAULT_CONNECTION_LINGER_MS,
    private val connectionLostAfterMs: Long = DEFAULT_CONNECTION_LOST_AFTER_MS,
    private val probeIntervalMs: Long = DEFAULT_PROBE_INTERVAL_MS,
    private val probeAfterPauseMs: Long = DEFAULT_PROBE_AFTER_PAUSE_MS,
    private val clock: () -> Long = System::currentTimeMillis,
    private val log: DebugLog = DebugLog.NONE,
) : EngineControl {
    private val keyServiceRunning = MutableStateFlow(false)
    private val systemPermissions = MutableStateFlow(initialPermissions)
    private val visibleScreens = MutableStateFlow(0)

    /** True while the governor wants a connection; a planned disconnect is not a lost connection. */
    private val connectionWanted = MutableStateFlow(false)
    private val connectionLost = MutableStateFlow(false)

    /** The speaker or group that did not take the last volume change, while it is not back. */
    private val unreachable = MutableStateFlow<VolumeTarget?>(null)

    /** Asks for an immediate check of the unreachable speaker, e.g. after the player list changed. */
    private val probeNow = Channel<Unit>(Channel.CONFLATED)

    /** Time of the last intercepted key press, to notice the first press after a pause. */
    @Volatile
    private var lastInterceptAt: Long? = null

    private val targetResolver = TargetResolver(clock = clock)
    private val maxLevelResolver = MaxLevelResolver(clock = clock)

    /**
     * Changes when the target resolver may have stopped relying on a remembered speaker, or the
     * volumes of a group have settled.
     */
    private val targetRecheck = MutableStateFlow(0)

    private val volumeController = VolumeController(scope, heos::setVolume)

    private val keyHandler = VolumeKeyHandler(
        scope = scope,
        controller = volumeController,
        decide = ::currentDecision,
        stepSize = { settings.value.volume.step },
        repeatSettings = { settings.value.repeat },
        screenOn = screenOn,
        clock = clock,
    )

    private val localNetworkAllowed: Flow<String?> =
        combine(localNetwork, systemPermissions) { network, p -> if (!p.localNetworkRequired || p.localNetworkAccess) network else null }

    private val governor = HeosConnectionGovernor(
        scope = scope,
        localNetwork = localNetworkAllowed,
        demand = combine(spotify, visibleScreens) { status, screens -> status is SpotifyStatus.Remote || screens > 0 },
        start = {
            log.d { "engine: HEOS connection wanted, starting" }
            connectionWanted.value = true
            heos.connect(manualHost)
        },
        stop = {
            log.d { "engine: HEOS connection no longer wanted, stopping" }
            connectionWanted.value = false
            heos.disconnect()
        },
        lingerMs = connectionLingerMs,
    )

    /** Absolute levels requested from the UI or the remote session; only the latest one counts. */
    private val levelRequests = Channel<Pair<VolumeTarget, Int>>(Channel.CONFLATED)

    private val _lastChange = MutableStateFlow<VolumeFeedback.Changed?>(null)

    private var started = false

    /** Every volume change FIVOLA made or failed to make; drives the on-screen hint and vibration. */
    val feedback: SharedFlow<VolumeFeedback> = volumeController.feedback

    override val keyLog: StateFlow<List<KeyLogEntry>> = keyHandler.log

    /** What a volume key press would get right now. */
    val decision: StateFlow<Decision> =
        combine(
            combine(settings, spotify, heos.system, ::Triple),
            heos.connection,
            unreachable,
            targetRecheck,
        ) { _, _, _, _ -> currentDecision() }
            .stateIn(scope, SharingStarted.Eagerly, currentDecision())

    private val permissions: Flow<EngineState.Permissions> =
        combine(systemPermissions, notificationAccess, keyServiceRunning) { system, notifications, running ->
            EngineState.Permissions(
                localNetworkRequired = system.localNetworkRequired,
                localNetworkAccess = system.localNetworkAccess,
                notificationAccess = notifications,
                keyServiceEnabled = system.keyServiceEnabled,
                keyServiceRunning = running,
                postNotifications = system.postNotifications,
            )
        }

    override val state: StateFlow<EngineState> = combine(
        combine(decision, settings, spotify, ::Triple),
        combine(heos.connection, heos.device, heos.system, ::Triple),
        combine(localNetwork, connectionLost) { network, lost -> (network != null) to lost },
        permissions,
        _lastChange,
    ) { (decision, settings, spotify), (connection, device, system), (onNetwork, lost), permissions, last ->
        EngineState(
            decision = decision,
            settings = settings,
            spotify = spotify,
            heosConnection = connection,
            heosDevice = device,
            heos = system,
            onLocalNetwork = onNetwork,
            connectionLost = lost,
            speakerUnreachable = (decision as? Decision.PassThrough)?.reason == Decision.Reason.TARGET_UNREACHABLE,
            permissions = permissions,
            lastChange = last,
        )
    }.stateIn(
        scope,
        SharingStarted.Eagerly,
        EngineState(
            decision = decision.value,
            settings = settings.value,
            spotify = spotify.value,
            heosConnection = heos.connection.value,
            heosDevice = heos.device.value,
            heos = heos.system.value,
            onLocalNetwork = localNetwork.value != null,
            connectionLost = false,
            speakerUnreachable = false,
            permissions = EngineState.Permissions(
                localNetworkRequired = initialPermissions.localNetworkRequired,
                localNetworkAccess = initialPermissions.localNetworkAccess,
                notificationAccess = notificationAccess.value,
                keyServiceEnabled = initialPermissions.keyServiceEnabled,
                postNotifications = initialPermissions.postNotifications,
            ),
            lastChange = null,
        ),
    )

    init {
        if (log.enabled) {
            scope.launch { decision.collect { log.d { "engine: decision $it" } } }
            scope.launch { localNetwork.collect { log.d { "engine: local network ${it ?: "none"}" } } }
            scope.launch { spotify.collect { log.d { "engine: spotify ${describe(it)}" } } }
        }
        scope.launch {
            feedback.collect { f ->
                when (f) {
                    is VolumeFeedback.Changed -> _lastChange.value = f
                    // A held key stops repeating by itself once the decision is no longer "intercept".
                    is VolumeFeedback.Failed -> markUnreachable(f.target, f.error.message.orEmpty())
                }
            }
        }
        // The resolver relies on a remembered speaker only for a while, and the maximum of a group is
        // calculated anew only once its volumes have settled. When that time is over nothing else
        // changes, so the decision has to be made again.
        scope.launch {
            combine(spotify, heos.system, ::Pair).collectLatest {
                delay(MaxLevelResolver.DEFAULT_SETTLE_MS)
                targetRecheck.update { it + 1 }
                delay(TargetResolver.DEFAULT_GRACE_MS - MaxLevelResolver.DEFAULT_SETTLE_MS)
                targetRecheck.update { it + 1 }
            }
        }
        // A new connection means HEOS answers again.
        scope.launch {
            heos.connection.collect { if (it is HeosClient.ConnectionState.Connected) clearUnreachable("HEOS connected") }
        }
        scope.launch {
            unreachable.collectLatest { target ->
                if (target == null) return@collectLatest
                probeNow.tryReceive() // a request from before this target was marked
                while (true) {
                    withTimeoutOrNull(probeIntervalMs) { probeNow.receive() }
                    when (heos.isReachable(target)) {
                        true -> clearUnreachable("it answers again")
                        // Without an address there is nothing to check: try the speaker again.
                        null -> clearUnreachable("its address is unknown")
                        false -> continue
                    }
                    return@collectLatest
                }
            }
        }
        // A speaker that comes back (or goes away) changes the player list.
        scope.launch {
            heos.system.map { it.players.keys }.distinctUntilChanged().collect {
                if (unreachable.value != null) probeNow.trySend(Unit)
            }
        }
        scope.launch {
            var wasConnected = false
            combine(heos.connection, connectionWanted, ::Pair).collectLatest { (connection, wanted) ->
                when {
                    connection is HeosClient.ConnectionState.Connected -> {
                        wasConnected = true
                        connectionLost.value = false
                    }
                    !wanted -> {
                        wasConnected = false
                        connectionLost.value = false
                    }
                    wasConnected -> {
                        delay(connectionLostAfterMs)
                        connectionLost.value = true
                    }
                }
            }
        }
        scope.launch {
            for ((target, level) in levelRequests) {
                try {
                    heos.setVolume(target, level)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    markUnreachable(target, e.message.orEmpty())
                }
            }
        }
    }

    /** Evaluated synchronously on every key press: only reads current values. */
    fun currentDecision(): Decision {
        val spotifyNow = spotify.value
        val settingsNow = settings.value
        val systemNow = heos.system.value
        val connected = heos.connection.value is HeosClient.ConnectionState.Connected
        val resolution = targetResolver.resolve(spotifyNow, systemNow)
        return InterceptionPolicy.decide(
            InterceptionInput(
                enabled = settingsNow.enabled,
                spotify = spotifyNow,
                heosConnected = connected,
                resolution = resolution,
                unreachableTarget = unreachable.value,
                maxLevel = when (resolution) {
                    is Resolution.Found ->
                        maxLevelResolver.resolve(resolution.target, systemNow, settingsNow.speakerMaximums)
                    is Resolution.NotFound -> settingsNow.volume.maxLevel
                },
            ),
        )
    }

    /**
     * Starts following the HEOS state and lets the governor open the connection when needed.
     * Safe to call more than once.
     */
    @Synchronized
    fun start() {
        if (started) return
        started = true
        heos.startStateSync()
        governor.launch()
        // Be connected again before the first key press: skip the reconnect wait as soon as
        // Spotify starts playing via Connect.
        scope.launch {
            spotify.map { it is SpotifyStatus.Remote }.distinctUntilChanged().collect { remote ->
                if (remote) heos.reconnectNow()
            }
        }
    }

    /** A physical volume key went down. Returns true if the key is consumed. */
    fun onVolumeKeyDown(direction: VolumeDirection, repeatCount: Int): Boolean =
        keyHandler.onKeyDown(direction, repeatCount).also { consumed ->
            if (repeatCount == 0) {
                log.d { "engine: key $direction ${if (consumed) "intercepted" else "passed through"}" }
                if (consumed) checkAfterPause()
            }
        }

    /** A physical volume key went up. Returns true if the key is consumed. */
    fun onVolumeKeyUp(direction: VolumeDirection): Boolean = keyHandler.onKeyUp(direction)

    /** Stops repeating held keys, e.g. when the key service is interrupted. */
    fun releaseKeys() = keyHandler.releaseAll()

    /** One volume step requested through the remote-volume media session (screen off). */
    fun onRemoteAdjust(direction: VolumeDirection) {
        val d = currentDecision() as? Decision.Intercept ?: return
        val volumeSettings = VolumeSettings(settings.value.volume.step, d.maxLevel)
        volumeController.press(direction, d.target, d.currentVolume ?: 0, volumeSettings)
    }

    /** An absolute level requested through the remote-volume media session. */
    fun onRemoteSetLevel(level: Int) = setVolume(level)

    /**
     * Sets an absolute level on the current target, never above the maximum volume. Fast changes
     * are merged.
     */
    override fun setVolume(level: Int) {
        val d = currentDecision() as? Decision.Intercept ?: return
        val capped = level.coerceIn(0, d.maxLevel)
        levelRequests.trySend(d.target to capped)
    }

    override fun searchAgain() {
        if (connectionWanted.value) heos.connect(manualHost) else heos.reconnectNow()
    }

    /** The volume key service was bound (true) or unbound (false) by Android. */
    fun onKeyServiceRunning(running: Boolean) {
        keyServiceRunning.value = running
        if (running) start() else releaseKeys()
    }

    /** Permissions read from the system, e.g. after returning from the system settings. */
    fun onPermissionsChanged(permissions: SystemPermissions) {
        val before = systemPermissions.value
        systemPermissions.value = permissions
        if (permissions.localNetworkAccess && !before.localNetworkAccess) heos.reconnectNow()
    }

    /** The screen turned on: reconnect right away so the first key press already works. */
    fun onScreenOn() = heos.reconnectNow()

    /**
     * The screen turned off: the key service does not get the release of a held key any more, so
     * the key must not go on repeating.
     */
    fun onScreenOff() = keyHandler.stopRepeating()

    /** A screen of the app became visible; it shows live data, so HEOS is connected meanwhile. */
    fun onUiStarted() = visibleScreens.update { it + 1 }

    fun onUiStopped() = visibleScreens.update { (it - 1).coerceAtLeast(0) }

    /** On the first intercepted press after a pause, checks the target in the background. */
    private fun checkAfterPause() {
        val now = clock()
        val last = lastInterceptAt
        lastInterceptAt = now
        if (last != null && now - last < probeAfterPauseMs) return
        val target = (currentDecision() as? Decision.Intercept)?.target ?: return
        log.d { "engine: first press after a pause, checking ${target.name}" }
        scope.launch {
            if (heos.isReachable(target) == false) markUnreachable(target, "no answer to the check")
        }
    }

    private fun markUnreachable(target: VolumeTarget, why: String) {
        log.d { "engine: ${target.name} is unreachable ($why), its keys pass through" }
        unreachable.value = target
    }

    private fun clearUnreachable(why: String) {
        val target = unreachable.value ?: return
        log.d { "engine: ${target.name} is back ($why)" }
        unreachable.compareAndSet(target, null)
    }

    private fun describe(status: SpotifyStatus): String = when (status) {
        SpotifyStatus.Inactive -> "inactive"
        is SpotifyStatus.Local -> "local ${status.playback}"
        is SpotifyStatus.Remote -> "remote ${status.playback}"
    }

    companion object {
        /** How long the connection stays up after the last reason for it went away. */
        const val DEFAULT_CONNECTION_LINGER_MS = 120_000L

        /** A broken connection counts as lost (and is shown) only after this time. */
        const val DEFAULT_CONNECTION_LOST_AFTER_MS = 10_000L

        /** How often an unreachable speaker is checked. */
        const val DEFAULT_PROBE_INTERVAL_MS = 5_000L

        /** A key press after this long a pause checks the speaker first. */
        const val DEFAULT_PROBE_AFTER_PAUSE_MS = 30_000L
    }
}
