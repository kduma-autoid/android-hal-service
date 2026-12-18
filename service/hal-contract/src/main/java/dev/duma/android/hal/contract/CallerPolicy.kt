package dev.duma.android.hal.contract

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.util.Log

/**
 * Decides which Binder callers may use a [PluginServiceWrapper]. Checked on every transaction with
 * `Binder.getCallingUid()`; a rejected call throws [SecurityException] before touching the plugin.
 */
fun interface CallerPolicy {
    fun isAllowed(callingUid: Int): Boolean
}

/**
 * Allows this process's own uid plus the uids of a set of packages (by default HAL Service).
 *
 * Package uids are resolved lazily and cached. A caller that does not match the cache triggers a
 * re-resolve (at most once per [refreshIntervalMs] per unknown uid; known uids are re-verified every [ttlMs]), so a reinstalled package - which may get another
 * uid - is accepted without restarting this process. On API 30+ the packages must be visible to this
 * app (`<queries><package .../></queries>`); the provider SDK declares HAL's package itself.
 *
 * To protect metadata reads as well as operations in a standalone bundle:
 * ```
 * wrapper.callerPolicy = PackageCallerPolicy(this, listOf(PackageCallerPolicy.HAL_SERVICE_PACKAGE))
 * ```
 */
class PackageCallerPolicy(
    private val packages: List<String>,
    private val uidResolver: (String) -> Int?,
    private val refreshIntervalMs: Long = DEFAULT_REFRESH_INTERVAL_MS,
    private val clock: () -> Long = System::currentTimeMillis,
    private val ownUid: Int = Process.myUid(),
    private val ttlMs: Long = DEFAULT_TTL_MS,
) : CallerPolicy {

    constructor(context: Context, packages: List<String> = listOf(HAL_SERVICE_PACKAGE)) :
        this(packages, packageManagerResolver(context.applicationContext ?: context))

    private val lock = Any()
    private var uids: Set<Int> = emptySet()
    private var resolvedAt: Long? = null

    /** Last re-resolve triggered by each unknown uid, so one stranger cannot delay another caller. */
    private val lastTried = object : LinkedHashMap<Int, Long>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Long>?) = size > MAX_TRACKED_UNKNOWN
    }

    override fun isAllowed(callingUid: Int): Boolean {
        if (callingUid == ownUid) return true
        synchronized(lock) {
            val now = clock()
            val age = resolvedAt?.let { now - it }
            // Known uids are re-checked after a TTL too: an uninstalled package's uid must not stay allowed.
            if (age == null || age >= ttlMs) refreshLocked(now)
            if (callingUid in uids) return true
            // Unknown uid: the package may have been reinstalled under a new uid. Look again, throttled per uid.
            val last = lastTried[callingUid]
            if (last == null || now - last >= refreshIntervalMs) {
                lastTried[callingUid] = now
                if (resolvedAt != now) refreshLocked(now)
            }
            return callingUid in uids
        }
    }

    /** Replaces the set: packages that no longer resolve drop out. */
    private fun refreshLocked(now: Long) {
        resolvedAt = now
        uids = packages.mapNotNull { pkg ->
            try {
                uidResolver(pkg)
            } catch (e: Exception) {
                Log.w(TAG, "Cannot resolve uid of $pkg: ${e.message}")
                null
            }
        }.toSet()
    }

    companion object {
        const val HAL_SERVICE_PACKAGE = "dev.duma.android.hal.service"
        const val DEFAULT_REFRESH_INTERVAL_MS = 2_000L
        const val DEFAULT_TTL_MS = 30_000L
        private const val MAX_TRACKED_UNKNOWN = 16
        private const val TAG = "PackageCallerPolicy"

        private fun packageManagerResolver(context: Context): (String) -> Int? = { pkg ->
            try {
                if (Build.VERSION.SDK_INT >= 33) {
                    context.packageManager.getPackageUid(pkg, PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    context.packageManager.getPackageUid(pkg, 0)
                }
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
        }
    }
}
