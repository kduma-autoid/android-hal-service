package dev.duma.android.hal.plugins.sunmi.tms.kiosk

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

internal object CertificateUpdateCertificateInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("certPath", "Cert path.", Shape(Kind.STRING))
    ))
}

internal object CertificateGetCertificateInfoOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets current certificate info as JSON", Shape(Kind.STRING), required = false)
    ))
}

internal object CertificateGetTrustedFileCertChainOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets trusted certificate chain as JSON", Shape(Kind.STRING), required = false)
    ))
}

internal object EnableKioskFunctionInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enable", "Enable this option.", Shape(Kind.BOOLEAN))
    ))
}

internal object IsKioskFunctionEnabledOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Checks if kiosk feature is enabled", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object GetKioskModeStatusOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets whether device is currently in kiosk mode", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object AddAppToKioskListInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("packageNames", "Package names.", Shape(Kind.ARRAY, items = Shape(Kind.STRING)))
    ))
}

internal object RemoveAppFromKioskListInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("packageNames", "Package names.", Shape(Kind.ARRAY, items = Shape(Kind.STRING)))
    ))
}

internal object GetKioskAppListOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets list of all kiosk apps. Note: call with 300ms delay after addAppToKioskList.", Shape(Kind.ARRAY, items = Shape(Kind.STRING)), required = false)
    ))
}

internal object IsKioskAppInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("packageName", "Android application package name.", Shape(Kind.STRING))
    ))
}

internal object IsKioskAppOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Checks if app is in kiosk whitelist", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object SetKioskPwdByTypeInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("type", "Type.", Shape(Kind.INTEGER)),
        Field("psw", "Psw.", Shape(Kind.STRING))
    ))
}

internal object SetNavigationBarStatusForKioskInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("status", "Status.", Shape(Kind.INTEGER))
    ))
}

internal object GetNavigationBarStatusForKioskOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets nav bar status in kiosk mode", Shape(Kind.INTEGER), required = false)
    ))
}

internal object HideStatusBarForKioskInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("hide", "Hide.", Shape(Kind.BOOLEAN))
    ))
}

internal object IsStatusBarHiddenForKioskOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets whether status bar auto-hides in kiosk mode", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object SwitchKioskPwdByTypeInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("type", "Type.", Shape(Kind.INTEGER))
    ))
}

internal object GetSwitchKioskPwdByTypeOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets currently active exit password type (-1=default, 0=4-digit, 1=8-digit, 2=local)", Shape(Kind.INTEGER), required = false)
    ))
}

internal object ExitKioskModeInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("password", "Password.", Shape(Kind.STRING))
    ))
}
