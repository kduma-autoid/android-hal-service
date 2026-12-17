package dev.duma.android.hal.plugins.sunmi.tms.system

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

internal object UpdateSystemInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("systemPath", "System path.", Shape(Kind.STRING))
    ))
}

internal object SetDefaultLauncherInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("packageName", "Android application package name.", Shape(Kind.STRING))
    ))
}

internal object DoScreenshotOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Takes device screenshot. Returns base64-encoded PNG.", Shape(Kind.STRING), required = false)
    ))
}

internal object EnableCommonAppLockInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enable", "Enable this option.", Shape(Kind.BOOLEAN))
    ))
}

internal object IsCommonAppLockEnabledOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Checks if general app lock is enabled", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object SetSystemLanguageInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("language", "Language.", Shape(Kind.STRING))
    ))
}

internal object DisableSecurityPCI24HoursRebootInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("disable", "Disable.", Shape(Kind.BOOLEAN))
    ))
}

internal object Set24HourRebootRegularInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("type", "Type.", Shape(Kind.INTEGER)),
        Field("hour", "Hour.", Shape(Kind.INTEGER)),
        Field("minute", "Minute.", Shape(Kind.INTEGER)),
        Field("second", "Second.", Shape(Kind.INTEGER))
    ))
}

internal object SetSecurityCenterPwdInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("pwd", "Pwd.", Shape(Kind.STRING))
    ))
}

internal object EnableAdbInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enable", "Enable this option.", Shape(Kind.BOOLEAN))
    ))
}

internal object IsAdbEnabledOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Checks if ADB is enabled", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object QueryAppUsageStateInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("intervalType", "Interval type.", Shape(Kind.INTEGER)),
        Field("beginTime", "Begin time.", Shape(Kind.INTEGER)),
        Field("endTime", "End time.", Shape(Kind.INTEGER))
    ))
}

internal object QueryAppUsageStateOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Queries app usage stats (intervalType: 0=daily,1=weekly,2=monthly,3=yearly,4=adaptive)", Shape(Kind.ARRAY, items = Shape(fields = listOf(
                Field("packageName", "Android application package name.", Shape(Kind.STRING)),
                Field("beginTimeStamp", "Begin time stamp.", Shape(Kind.INTEGER)),
                Field("endTimeStamp", "End time stamp.", Shape(Kind.INTEGER)),
                Field("lastTimeUsed", "Last time used.", Shape(Kind.INTEGER)),
                Field("totalTimeInForeground", "Total time in foreground.", Shape(Kind.INTEGER)),
                Field("launchCount", "Launch count.", Shape(Kind.INTEGER)),
                Field("lastEvent", "Last event.", Shape(Kind.INTEGER))
            ))), required = false)
    ))
}

internal object GetSystemPackageListOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets system app package names with icons", Shape(Kind.ARRAY, items = Shape(Kind.STRING)), required = false)
    ))
}

internal object UpdateProgressPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("progress", "Progress.", Shape(Kind.INTEGER))
    ))
}

internal object UpdateFailPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("info", "Info.", Shape(Kind.STRING))
    ))
}

internal object SystemUiShowNavigationBarBackButtonInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("show", "Show.", Shape(Kind.BOOLEAN))
    ))
}

internal object SystemUiShowNavigationBarHomeButtonInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("show", "Show.", Shape(Kind.BOOLEAN))
    ))
}

internal object SystemUiShowNavigationBarRecentsButtonInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("show", "Show.", Shape(Kind.BOOLEAN))
    ))
}

internal object SystemUiShowNavigationBarInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("show", "Show.", Shape(Kind.BOOLEAN))
    ))
}

internal object SystemUiShowStatusBarInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("show", "Show.", Shape(Kind.BOOLEAN))
    ))
}

internal object SystemUiEnableNavigationBarBackButtonInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enable", "Enable this option.", Shape(Kind.BOOLEAN))
    ))
}

internal object SystemUiIsNavigationBarBackButtonEnabledOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Checks if navigation back button is enabled", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object SystemUiEnableNavigationBarHomeButtonInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enable", "Enable this option.", Shape(Kind.BOOLEAN))
    ))
}

internal object SystemUiIsNavigationBarHomeButtonEnabledOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Checks if navigation home button is enabled", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object SystemUiEnableNavigationBarRecentsButtonInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enable", "Enable this option.", Shape(Kind.BOOLEAN))
    ))
}

internal object SystemUiIsNavigationBarRecentsButtonEnabledOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Checks if navigation recents button is enabled", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object SystemUiEnableNotificationPanelInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enable", "Enable this option.", Shape(Kind.BOOLEAN))
    ))
}

internal object SystemUiClickableNavigationBarInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("clickable", "Clickable.", Shape(Kind.BOOLEAN))
    ))
}

internal object SystemUiSetAirplaneModeBarClickableInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("clickable", "Clickable.", Shape(Kind.BOOLEAN))
    ))
}

internal object SystemUiGetSettingsPPPCommunicationVisibleOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets whether the PPP communication settings entry is visible", Shape(Kind.INTEGER), required = false)
    ))
}

internal object SystemUiSetSettingsPPPCommunicationVisibleInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("visible", "Visible.", Shape(Kind.BOOLEAN))
    ))
}

internal object SystemUiSetSettingsPPPCommunicationVisibleOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Sets whether the PPP communication settings entry is visible", Shape(Kind.INTEGER), required = false)
    ))
}
