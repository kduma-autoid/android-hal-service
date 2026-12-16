package dev.duma.android.hal.transport.aidl

import android.os.IBinder
import android.os.RemoteException
import android.util.Log
import dev.duma.android.hal.client.contract.HalProtocol
import dev.duma.android.hal.client.contract.IHalCallback
import dev.duma.android.hal.client.contract.IHalService
import dev.duma.android.hal.client.contract.IHalSession
import dev.duma.android.hal.transport.core.BindableTransport
import dev.duma.android.hal.transport.core.CommandHandler
import dev.duma.android.hal.transport.core.CommandTransport
import dev.duma.android.hal.transport.core.EventTransport
import dev.duma.android.hal.transport.core.InvalidatedTokens
import dev.duma.android.hal.transport.core.TransportConfig
import java.util.concurrent.ConcurrentHashMap

/**
 * AIDL transport (protocol v2, see `docs/spec/protocol-aidl.md`) implementing both command and event
 * channels for native Android clients.
 *
 * [binder] is the bound entry point ([IHalService]); every `openSession` creates an independent
 * [AidlSession] with its own identity, token, subscriptions and in-flight requests. The transport only
 * keeps the registry of live sessions, fans events out to them and invalidates them when the service
 * stops or a token is revoked.
 */
class AidlTransport internal constructor(private val env: AidlEnvironment) :
    CommandTransport, EventTransport, BindableTransport {

    /** Instantiated by class name from `TransportBootstrap`. */
    constructor() : this(AidlEnvironment())

    override val transportId = "aidl"
    override val displayName = "AIDL"
    override val isToggleable = false
    override var isEnabled = true
    override val isRunning: Boolean get() = running

    @Volatile private var running = false
    @Volatile private var handler: CommandHandler? = null
    @Volatile private var config: TransportConfig? = null
    private var invalidationSubscription: AutoCloseable? = null

    private val sessions: MutableSet<AidlSession> = ConcurrentHashMap.newKeySet()

    /** See [InvalidatedTokens]: closes the race between `validateToken` and storing the token. */
    private val invalidatedTokens = InvalidatedTokens()

    /** Makes "running + per-uid count + add" atomic against [stop] and concurrent `openSession`. */
    private val sessionsLock = Any()

    override val binder: IBinder = object : IHalService.Stub() {
        override fun getProtocolVersion(): Int = HalProtocol.VERSION

        override fun openSession(callback: IHalCallback?): IHalSession {
            // Unlike v1, a null callback or a stopped service is an error visible to the client.
            if (callback == null) throw IllegalArgumentException("callback is required")
            val uid = env.callingUid()
            val caller = env.identify(config?.context, uid)
            synchronized(sessionsLock) {
                if (!running || handler == null) throw IllegalStateException("HAL service is not running")
                if (sessions.count { it.caller.callingUid == uid } >= env.maxSessionsPerUid) {
                    throw IllegalStateException("Too many open sessions for uid $uid")
                }
                val session = AidlSession(
                    ownerUid = uid,
                    caller = caller,
                    callback = callback,
                    env = env,
                    handlerProvider = { handler },
                    invalidated = invalidatedTokens,
                    onClosed = { sessions.remove(it) }
                )
                val recipient = IBinder.DeathRecipient { session.onClientDied() }
                session.deathRecipient = recipient
                // Register before linking: a death can be delivered the moment linkToDeath has returned
                // (on another binder thread, which does not take sessionsLock), and its shutdown removes the
                // session from the set. Added afterwards, a session that died in that window would be put
                // into the set closed and then counted against the per-uid limit forever.
                sessions.add(session)
                try {
                    callback.asBinder().linkToDeath(recipient, 0)
                } catch (e: RemoteException) {
                    session.shutdown(reason = null) // also removes it from the set
                    throw IllegalStateException("Callback is already dead")
                } catch (t: Throwable) {
                    // Never leave a session nobody holds a handle to: its scope would run, its slot stay used.
                    session.shutdown(reason = null)
                    throw t
                }
                if (session.isClosed) {
                    // Died right after linking. Not the invariant (the set already cleans up after a death),
                    // just no point in handing a dead session to the client.
                    sessions.remove(session)
                    throw IllegalStateException("Callback is already dead")
                }
                Log.i(TAG, "Session opened for uid $uid (${caller.packageName})")
                return session
            }
        }
    }

    override fun start(handler: CommandHandler, config: TransportConfig) {
        this.handler = handler
        this.config = config
        invalidationSubscription?.close()
        invalidationSubscription = handler.addTokenInvalidationListener { token, reason ->
            invalidatedTokens.add(token) // before clearing: an authenticate in flight re-checks it
            sessions.forEach { it.onTokenInvalidated(token, reason) }
        }
        synchronized(sessionsLock) { running = true }
    }

    override fun start(config: TransportConfig) {
        // Event transport start — already handled by command start
    }

    /** Idempotent: `TransportRegistry.stopAll` stops this object once as command and once as event transport. */
    override fun stop() {
        val toClose = synchronized(sessionsLock) {
            running = false
            sessions.toList().also { sessions.clear() }
        }
        invalidationSubscription?.close()
        invalidationSubscription = null
        toClose.forEach { it.shutdown(HalProtocol.INVALIDATED_SERVICE_STOPPING) }
        // Only now, with every session closed (and no new one possible: running is false). Clearing it
        // first let a queued control op that had not started yet find no handler and answer
        // "unavailable" before shutdown could answer it session_closed.
        synchronized(sessionsLock) { handler = null }
    }

    /** Called on the main thread by the event bridge; must stay cheap (see [AidlSession.offerEvent]). */
    override fun pushEvent(eventName: String, jsonData: String, source: String) =
        pushEvent(eventName, jsonData, source, null, 0L)

    override fun pushEvent(eventName: String, jsonData: String, source: String, sourceId: String?, buildVersionCode: Long) {
        for (session in sessions) session.offerEvent(eventName, jsonData, source, sourceId, buildVersionCode)
    }

    internal val sessionCount: Int get() = sessions.size

    /** Tests: the sessions currently counted against the per-uid limit. */
    internal fun sessionsSnapshot(): List<AidlSession> = sessions.toList()

    private companion object {
        const val TAG = "AidlTransport"
    }
}
