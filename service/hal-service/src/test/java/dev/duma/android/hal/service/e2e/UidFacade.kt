package dev.duma.android.hal.service.e2e

import android.os.Binder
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
