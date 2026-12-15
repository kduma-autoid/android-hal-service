package dev.duma.android.hal.transport.aidl

import android.content.Context
import android.content.pm.PackageManager
import android.os.Binder
import dev.duma.android.hal.client.contract.HalProtocol
import dev.duma.android.hal.transport.core.CallerContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import java.security.MessageDigest

/**
 * Everything [AidlTransport] and [AidlSession] take from the outside world, in one place so tests can
 * substitute it (the calling uid, the caller identity lookup, the clock, the dispatcher, the limits).
 */
internal class AidlEnvironment(
    /** `Binder.getCallingUid()`. Only meaningful on a binder thread, inside the transaction. */
    val callingUid: () -> Int = { Binder.getCallingUid() },
    /** Resolves package name and signing certificate of [uid]; the default asks the PackageManager. */
    val identify: (context: Context?, uid: Int) -> CallerContext = ::identifyCaller,
    val clock: () -> Long = System::currentTimeMillis,
    val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** Upper bound for one incoming payload (checked against the declared length before reading). */
    val maxPayloadBytes: Long = HalProtocol.DEFAULT_MAX_PAYLOAD_BYTES,
    /** Wall-clock limit for reading one streamed payload. */
    val payloadTimeoutMs: Long = HalProtocol.DEFAULT_STREAM_TIMEOUT_MS,
    /** A stuck handler must not wedge the ordered authenticate/subscribe queue forever. */
    val controlTimeoutMs: Long = 30_000,
    /** Per-session bound of undelivered events; the oldest is dropped beyond it. */
    val eventQueueCapacity: Int = 256,
    /** Bound of queued authenticate/subscribe/unsubscribe operations per session. */
    val controlQueueCapacity: Int = 64,
    val maxSessionsPerUid: Int = 64,
    /** Cap of in-flight execute/requestToken per session; beyond it requests are answered `busy`. */
    val maxInFlightPerSession: Int = 32,
    /**
     * Where blocking payload reads run. Dedicated and small so slow or malicious senders can pin at most
     * this many threads instead of draining the shared IO pool.
     */
    val payloadDispatcher: CoroutineDispatcher = SharedPayloadDispatcher.instance
)

internal object SharedPayloadDispatcher {
    val instance: CoroutineDispatcher by lazy { Dispatchers.IO.limitedParallelism(8) }
}

/**
 * Caller identity exactly as the v1 transport computed it per call: first package of the uid and the
 * SHA-256 of its first signer (uppercase, colon separated). Captured once per session now.
 */
internal fun identifyCaller(context: Context?, uid: Int): CallerContext {
    val pm = context?.packageManager
    val packageName = pm?.getPackagesForUid(uid)?.firstOrNull()
    val certHash = if (packageName != null) {
        try {
            val info = pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            val sig = info.signingInfo?.apkContentsSigners?.firstOrNull()
            if (sig != null) {
                MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
                    .joinToString(":") { "%02X".format(it) }
            } else null
        } catch (_: Exception) {
            null
        }
    } else null

    return CallerContext(
        transport = "aidl",
        packageName = packageName,
        certHash = certHash,
        callingUid = uid
    )
}
