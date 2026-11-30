package dev.duma.android.hal.service.ui.grant

import android.content.Context
import dev.duma.android.hal.service.R

/**
 * Plain-text rendering of a [GrantRequestUiState] for the platform AlertDialogs (the overlay window and the
 * Activity's legacy path), so those get the same translated wording and the same warnings as the Compose dialog.
 */
object GrantLegacyText {

    fun title(context: Context, state: GrantRequestUiState): String = context.getString(R.string.grant_title, state.name)

    fun message(context: Context, state: GrantRequestUiState): String = buildString {
        state.identity?.let { appendLine(it) }
        state.clientId?.let { appendLine(context.getString(R.string.grant_client_id, it)) }
        riskText(context, state.risk)?.let { appendLine(); appendLine(it) }
        appendLine()
        appendLine(context.getString(R.string.grant_list_label))
        if (state.rows.isEmpty()) appendLine("  • " + context.getString(R.string.grant_basic_only))
        for (row in state.rows) {
            val name = when {
                row.isEverything -> context.getString(R.string.grant_everything)
                row.nameRes != null -> context.getString(row.nameRes)
                else -> row.name.orEmpty()
            }
            val detail = if (row.isEverything) context.getString(R.string.grant_everything_body)
            else if (row.allMethods) context.getString(R.string.grant_all_methods, name)
            else row.permissions.joinToString(", ")
            appendLine("  • $name: $detail")
        }
    }.trimEnd()

    private fun riskText(context: Context, risk: GrantRisk): String? = when (risk) {
        GrantRisk.Unknown -> context.getString(R.string.grant_unknown_title) + ". " + context.getString(R.string.grant_unknown_body)
        GrantRisk.FullAccess -> context.getString(R.string.grant_full_title) + ". " + context.getString(R.string.grant_full_body)
        GrantRisk.Unencrypted -> context.getString(R.string.grant_unencrypted_title) + ". " + context.getString(R.string.grant_unencrypted_body)
        GrantRisk.None -> null
    }
}
