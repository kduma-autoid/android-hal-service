package dev.duma.android.hal.service.ui.grant

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap

/** Who is asking, as far as HAL can tell. */
enum class ClientKind { App, Web, Unknown }

/** The single most serious reason for a banner (spec 6.10: at most one). Ordered by weight, highest first. */
enum class GrantRisk { Unknown, FullAccess, Unencrypted, None }

/**
 * One row of the permission list: all requested permissions of one interface (or the single "Everything"
 * row). [nameRes] is set for interfaces with a translated name, otherwise [name] holds the registry name.
 */
@Immutable
data class GrantPermissionRow(
    /** Interface id (`printer`), or null for the "Everything" row. */
    val interfaceId: String?,
    @StringRes val nameRes: Int?,
    val name: String?,
    /** Raw permission strings of this interface, in request order (`printer.print`). */
    val permissions: List<String>,
    /** The bare interface prefix was requested: every method of it. */
    val allMethods: Boolean = false,
    /** A `.super` permission is among them (only reachable when the user allowed super via dialog). */
    val isSuper: Boolean = false,
    val isEverything: Boolean = false,
)

/** Everything [GrantRequestContent] shows. Built from the request by [GrantRequestMapper]; no Android types but the icon. */
@Immutable
data class GrantRequestUiState(
    val kind: ClientKind,
    /** App label, or the client id for web origins and unknown apps. */
    val name: String,
    /** Package name or web origin (shown monospace), null when HAL knows neither. */
    val identity: String?,
    /** "Client ID" line, only when the client id says something the name does not. */
    val clientId: String?,
    val risk: GrantRisk,
    val rows: List<GrantPermissionRow>,
    /** Wall-clock epoch ms at which the request ends without access. */
    val deadlineMs: Long,
    val totalMs: Long = DEFAULT_TOTAL_MS,
    val appIcon: ImageBitmap? = null,
) {
    /** "Always allow" is demoted to a text button when the request is for everything or from an unverified caller. */
    val demoteAlways: Boolean get() = risk == GrantRisk.FullAccess || risk == GrantRisk.Unknown ||
        rows.any { it.isEverything }

    companion object {
        const val DEFAULT_TOTAL_MS = 60_000L
    }
}
