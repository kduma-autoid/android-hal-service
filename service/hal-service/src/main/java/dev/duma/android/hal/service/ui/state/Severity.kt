package dev.duma.android.hal.service.ui.state

/**
 * How serious a hardware fact is (round 9). Absent hardware is not a fault:
 *
 * - [Problem]: it should work on this device and does not, and the user can do something about it.
 *   Only this level reaches "Needs attention", the widget's attention badge and the tile.
 * - [State]: a neutral description of what is connected right now (not connected, interface unavailable).
 * - [NotApplicable]: this device does not have it and never will (not supported). Muted and collapsed.
 */
enum class Severity { Ok, Problem, State, NotApplicable }

val PluginKind.severity: Severity
    get() = when (this) {
        PluginKind.ContractIgnored, PluginKind.PermissionProblem, PluginKind.DriverError -> Severity.Problem
        PluginKind.NotConnected, PluginKind.PermissionPending -> Severity.State
        PluginKind.NotSupported -> Severity.NotApplicable
        PluginKind.Active, PluginKind.Experimental, PluginKind.ExperimentalOff, PluginKind.InterfaceDefiner -> Severity.Ok
    }

/**
 * An interface with a ready provider is fine. Without one it is a [Severity.Problem] only when a provider is
 * present and merely switched off (one switch fixes it); otherwise it is a neutral [Severity.State].
 */
val InterfaceFact.severity: Severity
    get() = when {
        ready > 0 -> Severity.Ok
        switchedOff > 0 -> Severity.Problem
        else -> Severity.State
    }

val InterfaceFact.available: Boolean get() = ready > 0

/** Whether a token permission (`printer`, `printer.print`, `printer.*`) reaches into interface [interfaceId]. */
fun permissionCoversInterface(permission: String, interfaceId: String): Boolean {
    val p = permission.trim().removeSuffix("*")
    if (p.isEmpty()) return false
    val prefix = "$interfaceId."
    return prefix.startsWith(p) || p.startsWith(prefix)
}

/** What to tell the user about an interface that has no ready provider. Neutral wording unless a switch is involved. */
enum class InterfaceHintKind { None, Connect, NothingProvides, SwitchedOff }

data class InterfaceHint(val kind: InterfaceHintKind, val providerName: String? = null) {
    companion object {
        val None = InterfaceHint(InterfaceHintKind.None)

        fun of(ready: Int, switchedOffProvider: String?, notConnectedProvider: String?): InterfaceHint = when {
            ready > 0 -> None
            switchedOffProvider != null -> InterfaceHint(InterfaceHintKind.SwitchedOff, switchedOffProvider)
            notConnectedProvider != null -> InterfaceHint(InterfaceHintKind.Connect, notConnectedProvider)
            else -> InterfaceHint(InterfaceHintKind.NothingProvides)
        }
    }
}

val InterfaceFact.hint: InterfaceHint
    get() = InterfaceHint.of(ready, switchedOffProviderName.takeIf { switchedOff > 0 }, brokenProviderName)
