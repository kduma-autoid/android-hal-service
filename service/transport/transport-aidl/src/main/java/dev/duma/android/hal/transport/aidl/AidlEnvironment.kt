package dev.duma.android.hal.transport.aidl

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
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
    val certHash = if (pm != null && packageName != null) signerCertHash(pm, packageName) else null

    return CallerContext(
        transport = "aidl",
        packageName = packageName,
        certHash = certHash,
        callingUid = uid
    )
}

/**
 * SHA-256 of the first signer of [packageName], or null when it cannot be determined. Never throws: a
 * failing lookup must not take the binder thread (and with it the HAL process) down. [LinkageError] is
 * caught on purpose, an API-level mistake surfaces as `NoSuchFieldError`/`NoSuchMethodError`, which a
 * plain `catch (Exception)` lets through.
 */
private fun signerCertHash(pm: PackageManager, packageName: String): String? =
    try {
        // The signing API differs by level: PackageInfo.signingInfo exists from API 28 only, and on older
        // devices GET_SIGNING_CERTIFICATES is an unknown flag that yields no signatures at all.
        val signer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            firstSignerOfApi28(pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES))
        } else {
            @Suppress("DEPRECATION")
            firstSignerLegacy(pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES))
        }
        certHashOf(signer)
    } catch (_: Exception) {
        null
    } catch (e: LinkageError) {
        Log.w(TAG, "Caller signature lookup failed for $packageName", e)
        null
    }

/** API 28+: the current signers. Must stay `apkContentsSigners.first`, bound tokens compare the hash. */
@RequiresApi(Build.VERSION_CODES.P)
internal fun firstSignerOfApi28(info: PackageInfo): ByteArray? =
    info.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()

/** API 24-27: no key rotation yet, so the first of `signatures` is the signer. */
@Suppress("DEPRECATION")
internal fun firstSignerLegacy(info: PackageInfo): ByteArray? =
    info.signatures?.firstOrNull()?.toByteArray()

/** SHA-256 of a signing certificate, uppercase hex pairs separated by colons; null for no certificate. */
internal fun certHashOf(certificate: ByteArray?): String? =
    if (certificate == null) null
    else MessageDigest.getInstance("SHA-256").digest(certificate).joinToString(":") { "%02X".format(it) }

private const val TAG = "AidlEnvironment"
