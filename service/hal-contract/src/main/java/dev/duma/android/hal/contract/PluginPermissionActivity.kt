package dev.duma.android.hal.contract

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle

/**
 * The owner of a runtime permission must ask for it. HAL opens this private activity for result
 * using a single-use token from that owner. There is no plugin command or hardware startup here.
 */
class PluginPermissionActivity : Activity() {
    private val permission get() = intent.getStringExtra(EXTRA_PERMISSION).orEmpty()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val name = permission
        when {
            !isRuntimePermission(this, name) -> complete(PermissionState.NotApplicable)
            checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED -> complete(PermissionState.Granted)
            // Android routes the original permission result to the recreated activity.
            savedInstanceState != null -> return
            else -> {
                val names = if (Build.VERSION.SDK_INT >= 31 && name == Manifest.permission.ACCESS_FINE_LOCATION) {
                    // Android 12+ ignores a request for precise location without approximate location.
                    arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, name)
                } else arrayOf(name)
                try {
                    requestPermissions(names, REQUEST)
                } catch (_: SecurityException) {
                    complete(PermissionState.Restricted)
                } catch (_: android.content.ActivityNotFoundException) {
                    complete(PermissionState.SettingsRequired)
                }
            }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST) return
        complete(when {
            checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED -> PermissionState.Granted
            grantResults.isEmpty() -> PermissionState.Missing
            shouldShowRequestPermissionRationale(permission) -> PermissionState.Denied
            else -> PermissionState.SettingsRequired
        })
    }

    private fun complete(state: PermissionState) {
        setResult(RESULT_OK, Intent().putExtra(EXTRA_ATTEMPT, intent.getStringExtra(EXTRA_ATTEMPT))
            .putExtra(EXTRA_STATE, state.name))
        finish()
    }

    companion object {
        const val EXTRA_ATTEMPT = "dev.duma.android.hal.permission.ATTEMPT"
        const val EXTRA_STATE = "dev.duma.android.hal.permission.STATE"
        private const val EXTRA_PERMISSION = "dev.duma.android.hal.permission.NAME"
        private const val REQUEST = 1

        /** Only for HAL itself or a requirement authorized by the plugin's permission endpoint. */
        fun prepare(context: Context, permission: String, attempt: String): PendingIntent? {
            if (attempt.isBlank() || !isRuntimePermission(context, permission)) return null
            val intent = Intent(context, PluginPermissionActivity::class.java)
                // Extras are not part of PendingIntent identity. Give each attempt a distinct URI.
                .setData(Uri.Builder().scheme("hal-permission").authority(context.packageName)
                    .appendPath(permission).appendPath(attempt).build())
                .putExtra(EXTRA_ATTEMPT, attempt)
                .putExtra(EXTRA_PERMISSION, permission)
            return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE)
        }

        @Suppress("DEPRECATION")
        internal fun isRuntimePermission(context: Context, name: String): Boolean {
            if (name.isBlank()) return false
            val pm = context.packageManager
            return try {
                val requested = pm.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
                    .requestedPermissions ?: return false
                if (name !in requested) return false
                if (Build.VERSION.SDK_INT >= 31 && name == Manifest.permission.ACCESS_FINE_LOCATION &&
                    Manifest.permission.ACCESS_COARSE_LOCATION !in requested) return false
                val info = pm.getPermissionInfo(name, 0)
                (info.protectionLevel and PermissionInfo.PROTECTION_MASK_BASE) == PermissionInfo.PROTECTION_DANGEROUS
            } catch (_: PackageManager.NameNotFoundException) {
                false
            }
        }
    }
}
