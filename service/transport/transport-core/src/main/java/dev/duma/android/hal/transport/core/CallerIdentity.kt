package dev.duma.android.hal.transport.core

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import java.security.MessageDigest

/**
 * How the transports that can see an Android caller (AIDL by binder uid, Intent by the calling activity)
 * turn a package name into the signer hash HAL binds tokens to and compares service key restrictions with.
 * One implementation, so both transports compute the very same string: it is compared by exact equality in
 * `TokenManager`, `AuthManager` and `ServiceKeyVerifier`.
 */
object CallerIdentity {

    /**
     * SHA-256 of the first signer of [packageName] (uppercase hex pairs separated by colons), or null when it
     * cannot be determined. Never throws: a failing lookup must not take a binder thread (and with it the HAL
     * process) down. [LinkageError] is caught on purpose, an API-level mistake surfaces as
     * `NoSuchFieldError`/`NoSuchMethodError`, which a plain `catch (Exception)` lets through.
     */
    fun certHashOf(context: Context, packageName: String): String? = certHashOf(context.packageManager, packageName)

    internal fun certHashOf(pm: PackageManager, packageName: String): String? =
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

    private const val TAG = "CallerIdentity"
}
