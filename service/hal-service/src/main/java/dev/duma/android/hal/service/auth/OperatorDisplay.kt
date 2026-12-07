package dev.duma.android.hal.service.auth

import android.app.ActivityOptions
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.view.Display

/**
 * Keeps the grant dialog on the operator's screen (improvement #10): on terminals with a customer display
 * a dialog with the app name and the allow buttons must never appear on the customer's side.
 *
 * Both helpers are deliberately small and fail soft (they fall back to "no preference"). Whether the
 * platform honours them with a second display attached is spike #6 and can only be checked on such a
 * terminal.
 */
object OperatorDisplay {

    /** Options for `PendingIntent.getActivity` / `startActivity` of [GrantPermissionActivity]; null below API 26. */
    fun launchOptions(): Bundle? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        return try {
            ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle()
        } catch (_: Exception) {
            null
        }
    }

    /** A context bound to [Display.DEFAULT_DISPLAY] for the overlay window; the given context when that fails. */
    fun contextFor(context: Context): Context = try {
        val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
        if (display != null) context.createDisplayContext(display) else context
    } catch (_: Exception) {
        context
    }
}
