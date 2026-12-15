package dev.duma.android.hal.client.provider

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import dev.duma.android.hal.contract.PackageCallerPolicy

/**
 * Which packages may call the provider services of this app. Default: HAL Service only. An
 * `<application>` meta-data overrides or extends it:
 *
 * ```
 * <meta-data android:name="dev.duma.android.hal.provider.allowedCallers"
 *            android:value="default,com.example.testharness" />
 * ```
 * Comma-separated package names; the token `default` stands for HAL Service, so a list without it
 * replaces the default. On API 30+ every listed package needs a `<queries><package .../></queries>`
 * entry in the app manifest to be resolvable (HAL's own is declared by this library).
 */
object AllowedCallers {
    const val META_ALLOWED_CALLERS = "dev.duma.android.hal.provider.allowedCallers"
    const val DEFAULT_TOKEN = "default"
    private const val TAG = "HalProvider"

    /** Pure parsing, for tests and the TS tooling mirror: null/blank means the default. */
    fun parse(value: String?): List<String> {
        if (value.isNullOrBlank()) return listOf(PackageCallerPolicy.HAL_SERVICE_PACKAGE)
        return value.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            .map { if (it == DEFAULT_TOKEN) PackageCallerPolicy.HAL_SERVICE_PACKAGE else it }
            .distinct()
    }

    fun fromManifest(context: Context): List<String> = try {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= 33) {
            pm.getApplicationInfo(context.packageName, PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getApplicationInfo(context.packageName, PackageManager.GET_META_DATA)
        }
        parse(info.metaData?.getString(META_ALLOWED_CALLERS))
    } catch (e: Exception) {
        Log.w(TAG, "Cannot read $META_ALLOWED_CALLERS, using the default: ${e.message}")
        listOf(PackageCallerPolicy.HAL_SERVICE_PACKAGE)
    }
}
