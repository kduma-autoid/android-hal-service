package dev.duma.android.hal.service.e2e

import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.IBinder
import dev.duma.android.hal.client.contract.HalPayload
import dev.duma.android.hal.client.contract.IHalCallback
import dev.duma.android.hal.client.contract.IHalService
import dev.duma.android.hal.client.contract.IHalSession
import org.robolectric.shadows.ShadowBinder

/**
 * Gives every session the linux uid of the app that opened it.
 *
 * On a device `Binder.getCallingUid()` is per transaction. Robolectric has ONE global value, and HAL's AIDL session
 * checks it on every call (`callerIsOwner`), so two apps in one JVM cannot both be right at once by merely setting it.
 * This wrapper stands between the clients and the real transport binder: [openSession] runs as the uid chosen by
 * [uidForNext] (the test sets it just before an app connects), and the returned session sets that uid around each of
 * its calls. The calls are oneway and only enqueue work, so holding the lock for them is short.
 */
internal class UidAwareService(private val real: IHalService, private val uidForNext: () -> Int) : IHalService.Stub() {
    override fun getProtocolVersion(): Int = real.protocolVersion

    override fun openSession(callback: IHalCallback?): IHalSession {
        val uid = uidForNext()
        val session = asUid(uid) { real.openSession(callback) }
        return UidSession(session, uid)
    }

    private class UidSession(private val real: IHalSession, private val uid: Int) : IHalSession.Stub() {
        override fun requestToken(requestId: Long, request: HalPayload?) = asUid(uid) { real.requestToken(requestId, request) }
        override fun authenticate(requestId: Long, token: String?) = asUid(uid) { real.authenticate(requestId, token) }
        override fun execute(requestId: Long, method: String?, params: HalPayload?) = asUid(uid) { real.execute(requestId, method, params) }
        override fun subscribe(requestId: Long, events: Array<out String?>?) = asUid(uid) { real.subscribe(requestId, events) }
        override fun unsubscribe(requestId: Long, events: Array<out String?>?) = asUid(uid) { real.unsubscribe(requestId, events) }
        override fun cancel(requestId: Long) = asUid(uid) { real.cancel(requestId) }
        override fun close() = asUid(uid) { real.close() }
    }

    companion object {
        private val lock = Any()

        fun <T> asUid(uid: Int, block: () -> T): T = synchronized(lock) {
            val previous = Binder.getCallingUid()
            ShadowBinder.setCallingUid(uid)
            try {
                block()
            } finally {
                ShadowBinder.setCallingUid(previous)
            }
        }
    }
}

/**
 * The context of one simulated app: HAL's binder reaches it through a [UidAwareService] bound to the app's own uid, so
 * every connection the app's SDK makes (including its automatic reconnects) keeps that identity, whichever other app
 * connects at the same moment. [getApplicationContext] is the wrapper itself, which is what the SDK keeps.
 */
internal class AppContext(base: Context, private val uid: Int) : ContextWrapper(base) {
    private val wrapped = HashMap<ServiceConnection, ServiceConnection>()

    override fun getApplicationContext(): Context = this

    override fun bindService(service: Intent, conn: ServiceConnection, flags: Int): Boolean {
        if (service.action != ACTION_HAL_SERVICE) return super.bindService(service, conn, flags)
        val facade = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                val real = binder?.let { dev.duma.android.hal.client.contract.IHalService.Stub.asInterface(it) }
                conn.onServiceConnected(name, real?.let { UidAwareService(it) { uid } })
            }
            override fun onServiceDisconnected(name: ComponentName?) = conn.onServiceDisconnected(name)
            override fun onBindingDied(name: ComponentName?) = conn.onBindingDied(name)
            override fun onNullBinding(name: ComponentName?) = conn.onNullBinding(name)
        }
        synchronized(wrapped) { wrapped[conn] = facade }
        val ok = super.bindService(service, facade, flags)
        if (!ok) synchronized(wrapped) { wrapped.remove(conn) }
        return ok
    }

    override fun unbindService(conn: ServiceConnection) {
        val facade = synchronized(wrapped) { wrapped.remove(conn) } ?: conn
        super.unbindService(facade)
    }
}
