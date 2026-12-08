package com.ultron.assistant.domain.health

import com.ultron.assistant.core.common.ApplicationScope
import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.core.common.UltronLog
import com.ultron.assistant.core.network.ConnectivityMonitor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single source of truth for "is the server usable", shared by the banner, the
 * model picker and Settings.
 *
 * Three behaviours that matter:
 *  - probes are serialised by a mutex, so three screens appearing at once cause
 *    one probe, not three,
 *  - results are cached for [CACHE_MS]; a screen rotation does not re-probe,
 *  - regaining network triggers an immediate re-probe, because that is exactly
 *    the moment the answer changes and the user is watching the banner.
 */
@Singleton
class ConnectionStateHolder @Inject constructor(
    private val probe: ServerProbe,
    connectivity: ConnectivityMonitor,
    private val clock: UltronClock,
    @ApplicationScope private val scope: CoroutineScope
) {

    private val _status = MutableStateFlow<ServerStatus>(ServerStatus.Unknown)
    val status: StateFlow<ServerStatus> = _status.asStateFlow()

    private val mutex = Mutex()
    private var lastProbeAt = 0L
    private var probing = false

    init {
        scope.launch {
            try {
                connectivity.online.drop(1).collect { online ->
                    if (online) refresh(force = true)
                    else _status.value = ServerStatus.DeviceOffline
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                UltronLog.w(TAG, t) { "connectivity observer failed" }
            }
        }
    }

    /** Probes unless a fresh result already exists. Safe to call from any screen. */
    suspend fun refresh(force: Boolean = false) {
        mutex.withLock {
            val now = clock.nowMillis()
            if (!force && now - lastProbeAt < CACHE_MS && _status.value != ServerStatus.Unknown) return
            if (probing) return
            probing = true
        }
        try {
            val result = probe.probe()
            _status.value = result
            lastProbeAt = clock.nowMillis()
            UltronLog.i(TAG) { "server status: ${result::class.simpleName}" }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            UltronLog.w(TAG, t) { "server probe failed unexpectedly" }
        } finally {
            mutex.withLock { probing = false }
        }
    }

    fun refreshAsync(force: Boolean = false) {
        scope.launch { refresh(force) }
    }

    /** Called after Settings changes the address, so the next probe is honest. */
    fun invalidate() {
        lastProbeAt = 0
        _status.value = ServerStatus.Unknown
    }

    companion object {
        const val TAG = "ConnectionState"
        const val CACHE_MS = 30_000L
    }
}
