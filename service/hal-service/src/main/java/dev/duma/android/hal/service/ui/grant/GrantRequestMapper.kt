package dev.duma.android.hal.service.ui.grant

import dev.duma.android.hal.service.R

/** The request as the service sees it plus what Android could resolve for it. Pure data, so the mapper is unit-testable. */
data class GrantRequestInput(
    val clientId: String,
    val packageName: String?,
    val origin: String?,
    /** Null = the client asked for everything (`*`). */
    val requestedPermissions: List<String>?,
    val deadlineMs: Long,
    /** PackageManager label of [packageName]; null when the package is not installed. */
    val appLabel: String? = null,
    /** Interface id -> name from the plugin registry, for interfaces without a translated name. */
    val interfaceNames: Map<String, String> = emptyMap(),
    val totalMs: Long = GrantRequestUiState.DEFAULT_TOTAL_MS,
)

/** Maps a [GrantRequestInput] to [GrantRequestUiState] (spec 6.10). */
object GrantRequestMapper {

    /** Interfaces with a translated name and an icon (fable-improvements.md #3c). */
    private val knownInterfaceNames = mapOf(
        "printer" to R.string.grant_iface_printer,
        "barcodeScanner" to R.string.grant_iface_barcodeScanner,
        "magneticCardReader" to R.string.grant_iface_magneticCardReader,
        "scale" to R.string.grant_iface_scale,
        "light" to R.string.grant_iface_light,
    )

    fun map(input: GrantRequestInput): GrantRequestUiState {
        val origin = input.origin?.takeIf { it.isNotBlank() }
        val pkg = input.packageName?.takeIf { it.isNotBlank() }
        val label = input.appLabel?.takeIf { it.isNotBlank() }

        val kind = when {
            origin != null -> ClientKind.Web
            pkg != null && label != null -> ClientKind.App
            else -> ClientKind.Unknown
        }
        val fullName = if (kind == ClientKind.App) label!! else input.clientId
        val clientIdLine = input.clientId.takeIf {
            kind == ClientKind.App && it.isNotBlank() && !it.equals(fullName, ignoreCase = true) && it != pkg
        }?.shorten()
        // The client chooses these strings; a huge one must not blow up the dialog or the notification.
        val name = fullName.shorten()
        val identity = when (kind) {
            ClientKind.Web -> origin
            else -> pkg
        }?.shorten()

        val rows = rows(input.requestedPermissions, input.interfaceNames)
        val risk = when {
            kind == ClientKind.Unknown -> GrantRisk.Unknown
            rows.any { it.isEverything } -> GrantRisk.FullAccess
            kind == ClientKind.Web && isUnencrypted(origin!!) -> GrantRisk.Unencrypted
            else -> GrantRisk.None
        }
        return GrantRequestUiState(
            kind = kind, name = name, identity = identity, clientId = clientIdLine,
            risk = risk, rows = rows, deadlineMs = input.deadlineMs, totalMs = input.totalMs,
        )
    }

    /** Longest client supplied string shown as is. */
    internal const val MAX_DISPLAY = 120

    internal fun String.shorten(): String = if (length <= MAX_DISPLAY) this else take(MAX_DISPLAY - 1) + "\u2026"

    /** `http://` that is not loopback. Anything without a scheme is not judged. */
    internal fun isUnencrypted(origin: String): Boolean {
        if (!origin.startsWith("http://", ignoreCase = true)) return false
        val host = origin.substring("http://".length).substringBefore('/').let {
            if (it.startsWith("[")) it.substringBefore(']') + "]" else it.substringBefore(':')
        }.lowercase()
        return host != "localhost" && host != "127.0.0.1" && host != "[::1]" && !host.endsWith(".localhost")
    }

    /** Groups permissions per interface, keeping the order of first appearance; `*` becomes the one "Everything" row. */
    internal fun rows(requested: List<String>?, interfaceNames: Map<String, String>): List<GrantPermissionRow> {
        if (requested == null || "*" in requested) {
            return listOf(GrantPermissionRow(null, null, null, listOf("*"), isEverything = true))
        }
        val byInterface = LinkedHashMap<String, MutableList<String>>()
        for (p in requested.distinct().map { it.shorten() }) byInterface.getOrPut(p.substringBefore('.')) { mutableListOf() }.add(p)
        return byInterface.map { (id, perms) ->
            GrantPermissionRow(
                interfaceId = id,
                nameRes = knownInterfaceNames[id],
                name = if (id in knownInterfaceNames) null else interfaceNames[id] ?: id.replaceFirstChar { it.uppercase() },
                permissions = perms,
                allMethods = id in perms,
                isSuper = perms.any { it.endsWith(".super") || it == "super" },
            )
        }
    }
}
