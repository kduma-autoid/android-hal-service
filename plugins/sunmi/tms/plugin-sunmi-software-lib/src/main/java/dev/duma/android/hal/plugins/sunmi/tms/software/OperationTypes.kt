package dev.duma.android.hal.plugins.sunmi.tms.software

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

internal object PackagesGetSystemAllPackageInfoOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets all installed app info as JSON array. Blocking.", Shape(Kind.STRING), required = false)
    ))
}

internal object InstallAppInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("appFilePath", "Absolute path to the package file on the device.", Shape(Kind.STRING))
    ))
}

internal object InstallAppV2Input : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("appFilePath", "Absolute path to the package file on the device.", Shape(Kind.STRING)),
        Field("autoStart", "Auto start.", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object UninstallAppInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("packageName", "Android application package name.", Shape(Kind.STRING))
    ))
}

internal object KillAppInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("packageName", "Android application package name.", Shape(Kind.STRING))
    ))
}

internal object RestartAppInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("packageName", "Android application package name.", Shape(Kind.STRING))
    ))
}

internal object SetBatteryOptimizationWhitelistInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("whitelist", "Whitelist.", Shape(Kind.STRING))
    ))
}

internal object SetAppEnabledInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("packageName", "Android application package name.", Shape(Kind.STRING)),
        Field("enabled", "Enabled.", Shape(Kind.BOOLEAN))
    ))
}

internal object GrantAppPermissionsInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("packageName", "Android application package name.", Shape(Kind.STRING)),
        Field("permissions", "Permissions.", Shape(Kind.STRING))
    ))
}

internal object RevokeAppPermissionInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("packageName", "Android application package name.", Shape(Kind.STRING)),
        Field("permissions", "Permissions.", Shape(Kind.STRING))
    ))
}

internal object GetRequestPermissionsInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("packageName", "Android application package name.", Shape(Kind.STRING))
    ))
}

internal object GetRequestPermissionsOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets permissions requested by an app", Shape(Kind.STRING), required = false)
    ))
}

internal object AllowAlertWindowPermissionInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("packageName", "Android application package name.", Shape(Kind.STRING))
    ))
}

internal object ProhibitUninstallInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("packageName", "Android application package name.", Shape(Kind.STRING)),
        Field("allowUninstall", "Allow uninstall.", Shape(Kind.BOOLEAN))
    ))
}

internal object GetProhibitUninstallListOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets semicolon-separated list of uninstall-prohibited apps", Shape(Kind.STRING), required = false)
    ))
}

internal object EnableAutoStartAppInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enable", "Enable this option.", Shape(Kind.BOOLEAN))
    ))
}

internal object IsAutoStartAppEnabledOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Checks if auto-start feature is enabled", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object SetAutoStartAppInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("packageName", "Android application package name.", Shape(Kind.STRING))
    ))
}

internal object GetAutoStartAppOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets auto-start app package name", Shape(Kind.STRING), required = false)
    ))
}

internal object ClearApplicationUserDataInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("packageName", "Android application package name.", Shape(Kind.STRING))
    ))
}

internal object DeleteApplicationCacheFilesInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("packageName", "Android application package name.", Shape(Kind.STRING))
    ))
}

internal object IsForegroundInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("packageName", "Android application package name.", Shape(Kind.STRING))
    ))
}

internal object IsForegroundOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Checks if an app is in foreground", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object AddAppToCommonAppLockListInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("packageNames", "Package names.", Shape(Kind.ARRAY, items = Shape(Kind.STRING))),
        Field("type", "Type.", Shape(Kind.INTEGER)),
        Field("password", "Password.", Shape(Kind.STRING))
    ))
}

internal object RemoveAppFromCommonAppLockListInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("packageNames", "Package names.", Shape(Kind.ARRAY, items = Shape(Kind.STRING)))
    ))
}

internal object GetCommonAppLockListOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets list of locked app package names", Shape(Kind.ARRAY, items = Shape(Kind.STRING)), required = false)
    ))
}

internal object IsCommonAppLockInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("packageName", "Android application package name.", Shape(Kind.STRING))
    ))
}

internal object IsCommonAppLockOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Checks if an app has a lock", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object SetNotificationsEnabledForPackageInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("packageName", "Android application package name.", Shape(Kind.STRING)),
        Field("enabled", "Enabled.", Shape(Kind.BOOLEAN))
    ))
}

internal object RemoveAllRecentTasksOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Removes all tasks from the recent apps list", Shape(Kind.INTEGER), required = false)
    ))
}

internal object InstallSuccessPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("packageName", "Android application package name.", Shape(Kind.STRING))
    ))
}

internal object InstallFailPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("packageName", "Android application package name.", Shape(Kind.STRING)),
        Field("errorId", "Error id.", Shape(Kind.INTEGER))
    ))
}

internal object UninstallSuccessPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("packageName", "Android application package name.", Shape(Kind.STRING))
    ))
}

internal object UninstallFailPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("packageName", "Android application package name.", Shape(Kind.STRING)),
        Field("errorId", "Error id.", Shape(Kind.INTEGER))
    ))
}

internal object InstallErrorPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("errorCode", "Error code.", Shape(Kind.INTEGER))
    ))
}

internal object UninstallErrorPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("errorCode", "Error code.", Shape(Kind.INTEGER))
    ))
}
