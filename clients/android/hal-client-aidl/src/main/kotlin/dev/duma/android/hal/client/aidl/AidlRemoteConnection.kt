package dev.duma.android.hal.client.aidl

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.os.Build
import android.os.IBinder
import android.os.RemoteException
import android.util.Log
import dev.duma.android.hal.client.contract.HalProtocol
import dev.duma.android.hal.client.contract.IHalService
import dev.duma.android.hal.client.core.BackgroundStartRestrictedException
import dev.duma.android.hal.client.core.ConnectionState
import dev.duma.android.hal.client.core.HalCancelledException
import dev.duma.android.hal.client.core.HalClientConfig
import dev.duma.android.hal.client.core.HalDisposedException
import dev.duma.android.hal.client.core.HalEvent
import dev.duma.android.hal.client.core.HalException
import dev.duma.android.hal.client.core.HalNotInstalledException
import dev.duma.android.hal.client.core.ProtocolMismatchException
import dev.duma.android.hal.client.core.RemoteConnection
import dev.duma.android.hal.client.core.RemoteSession
import dev.duma.android.hal.client.core.ServiceUnavailableException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * [RemoteConnection] over Android bound services: binds HAL Service, performs the protocol handshake, owns
 * the current [AidlRemoteSession] and brings the connection back after it is lost.
 *
 * ## Life cycle
 * ```
 * DISCONNECTED --connect()--> CONNECTING --ok--> CONNECTED
 *                                 |                  |  lost (binder died / unbound / service ended session)
 *                  permanent error|                  v
 *                                 v             RECONNECTING --ok--> CONNECTED
 *                            UNAVAILABLE <-permanent error-+
 *                                 |  connect() / HAL package installed --> CONNECTING
 * any --disconnect()--> DISCONNECTED          any --dispose()--> DISPOSED
 * ```
 * - [connect] is idempotent and shared: concurrent callers (and callers during RECONNECTING) await the same
 *   attempt. A failed *initial* attempt is reported to the callers and leaves the connection UNAVAILABLE; there
 *   is no hidden retry loop (the engine decides when to call [connect] again).
 * - After a **lost** connection the client retries on its own, forever, with the [ReconnectSchedule]
 *   (500 ms, 1 s, 2 s ... capped at [HalClientConfig.maxReconnectDelayMs]). Transient failures (service
 *   crashed, `bindService` false, handshake error/timeout) keep it in RECONNECTING; permanent ones move it to
 *   UNAVAILABLE and stop the loop.
 * - Every successful (re)connect publishes a **new** [RemoteSession] in [sessions]; the old one fails its pending
 *   calls with [ServiceUnavailableException] before the state leaves CONNECTED.
 * - [disconnect] stops reconnecting, closes the session, unbinds and returns to DISCONNECTED until the next
 *   [connect]. [dispose] is final (state DISPOSED, [connect] throws [HalDisposedException]).
 * - While the user wants a connection (between [connect] and [disconnect]) the connection listens for
 *   `ACTION_PACKAGE_ADDED/REMOVED` of the HAL package: removal -> UNAVAILABLE (waiters get
 *   [HalNotInstalledException]); installation -> an immediate new attempt (also revives a mismatch caused by an
 *   outdated HAL). An update (`REMOVED` with `EXTRA_REPLACING`) is ignored; the process kill reconnects normally.
 *
 * ## Error mapping (bind / handshake)
 * | Situation | Exception | Terminal (-> UNAVAILABLE) |
 * |---|---|---|
 * | `queryIntentServices` finds no service | [HalNotInstalledException] | yes |
 * | `getProtocolVersion() != HalProtocol.VERSION`, or the binder is not an `IHalService` (v1 HAL Service) | [ProtocolMismatchException] | yes, no reconnect loop |
 * | `IllegalStateException` from `bindService` (background start not allowed) | [BackgroundStartRestrictedException] | yes |
 * | `SecurityException` from `bindService` (no permission / not exported) | [ServiceUnavailableException] | yes |
 * | `bindService` false, null binding, handshake `RemoteException`, `openSession` null, no connection within the timeout | [ServiceUnavailableException] | no while reconnecting |
 *
 * ## Threading
 * `ServiceConnection` callbacks arrive on the main thread, `DeathRecipient` and `IHalCallback` on binder threads,
 * [connect]/[disconnect]/[dispose] on any thread. All mutable state is guarded by one monitor ([lock]); nothing
 * under it blocks (binder calls made under it are oneway or `unbindService`). The blocking handshake
 * (`getProtocolVersion`, `openSession` are synchronous binder calls) is never run on the main thread: it runs
 * in [scope]. Callbacks of a superseded bind are recognised by a generation number and ignored.
 *
 * @param scope supplies the dispatcher and job parent for the handshake and the timers (default: IO). A child
 *   job is created and cancelled on [dispose]; tests pass a scope with virtual time.
 * @param sessionDispatcher where sessions read streamed payloads.
 */
class AidlRemoteConnection @JvmOverloads constructor(
    context: Context,
    private val config: HalClientConfig,
    private val reconnectSchedule: ReconnectSchedule = ReconnectSchedule.exponential(config.maxReconnectDelayMs),
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val connectTimeoutMs: Long = DEFAULT_CONNECT_TIMEOUT_MS,
    private val sessionDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val stabilityWindowMs: Long = config.maxReconnectDelayMs,
) : RemoteConnection {

    private val context: Context = context.applicationContext ?: context
    private val scope = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]))

    private val _state = MutableStateFlow(ConnectionState.DISCONNECTED)
    override val state: StateFlow<ConnectionState> = _state.asStateFlow()

    private val _sessions = MutableStateFlow<RemoteSession?>(null)
    override val sessions: StateFlow<RemoteSession?> = _sessions.asStateFlow()

    private val _events = MutableSharedFlow<HalEvent>(extraBufferCapacity = 256, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    override val events: Flow<HalEvent> = _events.asSharedFlow()

    private class Live(val session: AidlRemoteSession, val binder: IBinder, val recipient: IBinder.DeathRecipient)

    // ---- all guarded by lock ----
    private val lock = Any()
    private var disposed = false
    private var wantConnected = false // between connect() and disconnect()
    private var generation = 0L // bumped for every bind and every teardown; stale callbacks compare against it
    private var conn: Conn? = null
    private var attemptInFlight = false
    private var reconnectMode = false // failures of the current attempt keep retrying
    private var failures = 0
    private var stableJob: Job? = null
    private var stable = true // the current/last connection outlived the stability window (failures was reset)
    private var cameFromReconnect = false
    private var live: Live? = null
    private var pending: CompletableDeferred<AidlRemoteSession>? = null // what connect() callers await
    private var backoffJob: Job? = null
    private var timeoutJob: Job? = null
    private var receiver: BroadcastReceiver? = null

    // ------------------------------------------------------------------------------------------
    // RemoteConnection
    // ------------------------------------------------------------------------------------------

    override suspend fun connect(): RemoteSession {
        val waiter = synchronized(lock) {
            if (disposed) throw HalDisposedException()
            live?.let { return it.session }
            wantConnected = true
            registerReceiverLocked()
            pending ?: run {
                reconnectMode = false
                failures = 0
                beginAttemptLocked()
            }
        }
        // Cancelling a caller only abandons its wait; the attempt itself is shared and continues.
        return waiter.await()
    }

    override fun disconnect() {
        synchronized(lock) {
            if (disposed) return
            wantConnected = false
            releaseAllLocked(closeSession = true)
            failPendingLocked(HalCancelledException("Disconnected while connecting"))
            unregisterReceiverLocked()
            _state.value = ConnectionState.DISCONNECTED
        }
    }

    override fun dispose() {
        synchronized(lock) {
            if (disposed) return
            disposed = true
            wantConnected = false
            releaseAllLocked(closeSession = true)
            failPendingLocked(HalDisposedException())
            unregisterReceiverLocked()
            _state.value = ConnectionState.DISPOSED
            scope.cancel()
        }
    }

    // ------------------------------------------------------------------------------------------
    // Attempts
    // ------------------------------------------------------------------------------------------

    /** Starts one bind + handshake and returns the deferred its outcome completes. Caller holds [lock]. */
    private fun beginAttemptLocked(): CompletableDeferred<AidlRemoteSession> {
        backoffJob?.cancel()
        val waiter = pending ?: CompletableDeferred<AidlRemoteSession>().also { pending = it }
        if (_state.value != ConnectionState.RECONNECTING) _state.value = ConnectionState.CONNECTING
        val gen = ++generation
        attemptInFlight = true
        val c = Conn(gen)
        conn = c
        timeoutJob?.cancel()
        timeoutJob = scope.launch {
            delay(connectTimeoutMs)
            failAttempt(gen, ServiceUnavailableException("HAL Service did not connect within $connectTimeoutMs ms"), terminal = false)
        }
        try {
            val component = resolveService()
            val intent = Intent(config.serviceAction).setComponent(component)
            val bound = try {
                context.bindService(intent, c, Context.BIND_AUTO_CREATE)
            } catch (e: SecurityException) {
                failAttemptLocked(gen, ServiceUnavailableException("Not allowed to bind HAL Service: ${e.message}", e), terminal = true)
                return waiter
            } catch (e: IllegalStateException) {
                // Android refuses to start services from the background (incl. BackgroundServiceStartNotAllowedException).
                failAttemptLocked(gen, BackgroundStartRestrictedException(cause = e), terminal = true)
                return waiter
            }
            if (!bound) failAttemptLocked(gen, ServiceUnavailableException("bindService returned false for $component"), terminal = false)
        } catch (e: HalNotInstalledException) {
            failAttemptLocked(gen, e, terminal = true)
        }
        return waiter
    }

    private fun resolveService(): ComponentName {
        val query = Intent(config.serviceAction).setPackage(config.servicePackage)
        @Suppress("DEPRECATION")
        val services = context.packageManager.queryIntentServices(query, 0)
        val info = services.firstOrNull { it.serviceInfo?.packageName == config.servicePackage }?.serviceInfo
            ?: throw HalNotInstalledException("HAL Service (${config.servicePackage}) is not installed or not visible")
        return ComponentName(info.packageName, info.name)
    }

    /** Main thread. */
    private fun onBound(gen: Long, binder: IBinder?) {
        val service: IBinder = synchronized(lock) {
            if (disposed || gen != generation || !attemptInFlight) return
            if (binder == null) {
                failAttemptLocked(gen, ServiceUnavailableException("HAL Service returned no binder"), terminal = false)
                return
            }
            binder
        }
        // getProtocolVersion/openSession are blocking binder calls: never on the main thread.
        scope.launch { handshake(gen, service) }
    }

    private fun handshake(gen: Long, binder: IBinder) {
        var session: AidlRemoteSession? = null
        try {
            // A pre-v2 HAL Service answers the same action with another AIDL interface (no getProtocolVersion):
            // calling into it would throw SecurityException from enforceInterface, so compare descriptors first.
            val descriptor = binder.interfaceDescriptor
            if (descriptor != null && descriptor != IHalService.DESCRIPTOR) throw outdatedService()
            val service = IHalService.Stub.asInterface(binder)
                ?: throw ServiceUnavailableException("Bound object is not an IHalService")
            val version = try {
                service.protocolVersion
            } catch (e: SecurityException) {
                // enforceInterface failed: the service is a different (older) interface after all.
                throw outdatedService(e)
            }
            if (version != HalProtocol.VERSION) {
                throw ProtocolMismatchException("HAL Service speaks protocol $version, this client needs ${HalProtocol.VERSION}")
            }
            session = AidlRemoteSession(
                sessionFactory = { cb -> service.openSession(cb) ?: throw ServiceUnavailableException("HAL Service refused to open a session") },
                eventSink = { _events.tryEmit(it) },
                onServiceEnded = { reason -> onLost(gen, "Service ended the session: $reason") },
                ioDispatcher = sessionDispatcher,
            )
            publish(gen, binder, session)
        } catch (e: HalException) {
            session?.close() // the service may already have created it: free it there too
            failAttempt(gen, e, terminal = e is ProtocolMismatchException)
        } catch (e: RemoteException) {
            session?.close() // the service may already have created it: free it there too
            failAttempt(gen, ServiceUnavailableException("HAL Service failed during the handshake: ${e.message}", e), terminal = false)
        } catch (e: RuntimeException) {
            session?.close() // the service may already have created it: free it there too
            failAttempt(gen, ServiceUnavailableException("HAL Service failed during the handshake: ${e.message}", e), terminal = false)
        }
    }

    private fun outdatedService(cause: Throwable? = null) = ProtocolMismatchException(
        "The installed HAL Service is too old (protocol v1) for this client (protocol ${HalProtocol.VERSION}); update the HAL Service",
        cause,
    )

    private fun publish(gen: Long, binder: IBinder, session: AidlRemoteSession) {
        synchronized(lock) {
            if (disposed || gen != generation || !attemptInFlight) {
                session.close() // superseded while openSession ran: the service-side session must be freed, not just abandoned
                return
            }
            val recipient = IBinder.DeathRecipient { onLost(gen, "HAL Service died") }
            try {
                binder.linkToDeath(recipient, 0)
            } catch (e: RemoteException) {
                session.close()
                failAttemptLocked(gen, ServiceUnavailableException("HAL Service died during the handshake", e), terminal = false)
                return
            }
            live = Live(session, binder, recipient)
            attemptInFlight = false
            timeoutJob?.cancel()
            // The backoff is NOT reset here: a service that accepts the handshake and dies at once (crash loop)
            // must keep escalating. It is reset only after the connection stayed up for the stability window.
            cameFromReconnect = reconnectMode
            stable = false
            reconnectMode = false
            stableJob?.cancel()
            stableJob = scope.launch {
                delay(stabilityWindowMs)
                synchronized(lock) {
                    if (gen == generation && live != null) {
                        failures = 0
                        stable = true
                    }
                }
            }
            _sessions.value = session // before the state, like a fresh start: observers of CONNECTED find a session
            _state.value = ConnectionState.CONNECTED
            pending?.complete(session)
            pending = null
        }
    }

    private fun failAttempt(gen: Long, error: HalException, terminal: Boolean) {
        synchronized(lock) { failAttemptLocked(gen, error, terminal) }
    }

    /** Ends the in-flight attempt [gen] with [error]; no-op for superseded ones. */
    private fun failAttemptLocked(gen: Long, error: HalException, terminal: Boolean) {
        if (disposed || gen != generation || !attemptInFlight) return
        attemptInFlight = false
        timeoutJob?.cancel()
        releaseConnLocked()
        generation++ // anything still in flight from this bind is stale
        val waiter = pending
        pending = null
        if (reconnectMode && wantConnected && !terminal) {
            failures++
            waiter?.completeExceptionally(error)
            scheduleReconnectLocked()
        } else {
            reconnectMode = false
            _state.value = ConnectionState.UNAVAILABLE
            waiter?.completeExceptionally(error)
        }
    }

    /** The established (or half-established) connection to the service ended. Any thread. */
    private fun onLost(gen: Long, reason: String) {
        synchronized(lock) {
            if (disposed || gen != generation) return
            if (attemptInFlight) {
                failAttemptLocked(gen, ServiceUnavailableException(reason), terminal = false)
                return
            }
            if (live == null) return
            Log.i(TAG, "Connection lost: $reason")
            releaseAllLocked(closeSession = false, reason = reason)
            if (!wantConnected) return
            // A loss inside the stability window of a connection that itself came from a reconnect escalates.
            if (cameFromReconnect && !stable) failures++
            reconnectMode = true
            scheduleReconnectLocked()
        }
    }

    private fun scheduleReconnectLocked() {
        _state.value = ConnectionState.RECONNECTING
        if (pending == null) pending = CompletableDeferred()
        val delayMs = reconnectSchedule.delayMs(failures)
        backoffJob?.cancel()
        backoffJob = scope.launch {
            delay(delayMs)
            synchronized(lock) {
                if (disposed || !wantConnected || attemptInFlight || _state.value != ConnectionState.RECONNECTING) return@launch
                beginAttemptLocked()
            }
        }
    }

    // ------------------------------------------------------------------------------------------
    // Teardown helpers (caller holds lock)
    // ------------------------------------------------------------------------------------------

    /** Drops the session and the bind; invalidates every in-flight callback. Does not touch state or [pending]. */
    private fun releaseAllLocked(closeSession: Boolean, reason: String = "Disconnected") {
        generation++
        attemptInFlight = false
        reconnectMode = false
        backoffJob?.cancel()
        backoffJob = null
        timeoutJob?.cancel()
        timeoutJob = null
        stableJob?.cancel()
        stableJob = null
        val l = live
        live = null
        _sessions.value = null
        if (l != null) {
            try {
                l.binder.unlinkToDeath(l.recipient, 0)
            } catch (_: NoSuchElementException) {
            }
            if (closeSession) l.session.close() else l.session.markLost(reason)
        }
        releaseConnLocked()
    }

    private fun releaseConnLocked() {
        val c = conn ?: return
        conn = null
        try {
            context.unbindService(c)
        } catch (_: IllegalArgumentException) {
            // not bound (bindService failed or already unbound)
        }
    }

    private fun failPendingLocked(error: HalException) {
        pending?.completeExceptionally(error)
        pending = null
    }

    // ------------------------------------------------------------------------------------------
    // HAL package install / removal
    // ------------------------------------------------------------------------------------------

    private fun registerReceiverLocked() {
        if (receiver != null) return
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.data?.schemeSpecificPart != config.servicePackage) return
                when (intent.action) {
                    Intent.ACTION_PACKAGE_ADDED -> onPackageAdded()
                    Intent.ACTION_PACKAGE_REMOVED ->
                        if (!intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) onPackageRemoved()
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(r, filter, Context.RECEIVER_NOT_EXPORTED)
        else context.registerReceiver(r, filter)
        receiver = r
    }

    private fun unregisterReceiverLocked() {
        val r = receiver ?: return
        receiver = null
        try {
            context.unregisterReceiver(r)
        } catch (_: IllegalArgumentException) {
        }
    }

    /** Main thread. A (re)installed HAL: try at once instead of waiting for the backoff / for the next connect(). */
    private fun onPackageAdded() {
        synchronized(lock) {
            if (disposed || !wantConnected || attemptInFlight || live != null) return
            when (_state.value) {
                ConnectionState.UNAVAILABLE -> {
                    reconnectMode = true
                    failures = 0
                    beginAttemptLocked()
                }
                ConnectionState.RECONNECTING -> beginAttemptLocked()
                else -> Unit
            }
        }
    }

    /** Main thread. HAL uninstalled: nothing to reconnect to until it is installed again. */
    private fun onPackageRemoved() {
        synchronized(lock) {
            if (disposed || !wantConnected || _state.value == ConnectionState.UNAVAILABLE) return
            releaseAllLocked(closeSession = false, reason = "HAL Service was uninstalled")
            failPendingLocked(HalNotInstalledException("HAL Service was uninstalled"))
            _state.value = ConnectionState.UNAVAILABLE
        }
    }

    // ------------------------------------------------------------------------------------------

    private inner class Conn(private val gen: Long) : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) = onBound(gen, service)
        override fun onServiceDisconnected(name: ComponentName?) = onLost(gen, "HAL Service disconnected")
        override fun onBindingDied(name: ComponentName?) = onLost(gen, "HAL Service binding died")
        override fun onNullBinding(name: ComponentName?) = onLost(gen, "HAL Service returned a null binding")
    }

    companion object {
        private const val TAG = "AidlRemoteConnection"
        const val DEFAULT_CONNECT_TIMEOUT_MS: Long = 10_000
    }
}
