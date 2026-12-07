package dev.duma.android.hal.service.auth

import android.app.AlertDialog
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.view.WindowManager
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.ui.grant.ConfirmKeyGate
import dev.duma.android.hal.service.ui.grant.GrantLegacyText
import dev.duma.android.hal.service.ui.grant.GrantRequestInputFactory
import dev.duma.android.hal.service.ui.grant.GrantRequestMapper
import kotlinx.coroutines.CompletableDeferred

/**
 * Shows a permission grant dialog as a system overlay using WindowManager with
 * TYPE_APPLICATION_OVERLAY. Displays over any app without requiring an Activity.
 * Requires SYSTEM_ALERT_WINDOW permission (Settings.canDrawOverlays).
 *
 * This stays a platform AlertDialog: hosting the Compose [dev.duma.android.hal.service.ui.grant.GrantRequestContent]
 * in an overlay window is unverified (spike #1). It shares the texts (translated, with the same warnings) with
 * the Compose dialog through [GrantLegacyText] and follows the system's day/night mode.
 */
object GrantOverlayDialog {

    /** Shows the dialog; returns a function dismissing it (no-op once it was answered). */
    fun show(
        context: Context,
        clientId: String,
        packageName: String?,
        origin: String?,
        requestedPermissions: List<String>?,
        deferred: CompletableDeferred<GrantDecision>,
        /** When the request times out (epoch ms); shown as a countdown on Deny. */
        deadlineMs: Long
    ): () -> Unit {
        // The operator's display, not a customer display (improvement #10, verified by spike #6).
        val windowContext = OperatorDisplay.contextFor(context)
        val state = GrantRequestMapper.map(
            GrantRequestInputFactory.create(windowContext, clientId, packageName, origin, requestedPermissions, deadlineMs)
        )

        val night = windowContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val theme = if (night) android.R.style.Theme_Material_Dialog_Alert else android.R.style.Theme_Material_Light_Dialog_Alert

        val dialog = AlertDialog.Builder(windowContext, theme)
            .setTitle(GrantLegacyText.title(windowContext, state))
            .setMessage(GrantLegacyText.message(windowContext, state))
            .setPositiveButton(R.string.grant_allow_always) { _, _ ->
                deferred.complete(GrantDecision.AllowPermanent)
            }
            .setNeutralButton(R.string.grant_allow_today) { _, _ ->
                deferred.complete(GrantDecision.AllowDay)
            }
            .setNegativeButton(R.string.grant_deny) { _, _ ->
                deferred.complete(GrantDecision.Deny)
            }
            .setCancelable(false)
            .create()

        // A scanner typing into the focused dialog must not press a button (improvement #6).
        val gate = ConfirmKeyGate()
        dialog.setOnKeyListener { _, _, event -> gate.onDialogKey(event) }

        dialog.window?.setType(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_SYSTEM_ALERT
        )

        dialog.show()

        val deny = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
        val countdown = DenyCountdown(deadlineMs, deny.text.toString()) { deny.text = it }
        dialog.setOnDismissListener { countdown.stop() }
        countdown.start()

        return { if (dialog.isShowing) dialog.dismiss() }
    }
}
