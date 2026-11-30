package dev.duma.android.hal.service.auth

import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import dev.duma.android.hal.service.BuildConfig
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.service.HalService
import dev.duma.android.hal.service.ui.grant.ConfirmKeyGate
import dev.duma.android.hal.service.ui.grant.GrantLegacyText
import dev.duma.android.hal.service.ui.grant.GrantRequestContent
import dev.duma.android.hal.service.ui.grant.GrantRequestInputFactory
import dev.duma.android.hal.service.ui.grant.GrantRequestUiState
import dev.duma.android.hal.service.ui.theme.HalTheme
import kotlinx.coroutines.CompletableDeferred

/**
 * Transparent activity that shows a permission grant dialog to the user.
 * Used as notification fallback when SYSTEM_ALERT_WINDOW is not granted.
 * Result is delivered via [pendingResult] CompletableDeferred in companion object.
 *
 * The content is the Compose [GrantRequestContent] when [BuildConfig.GRANT_COMPOSE_UI] is on (development
 * builds), otherwise the former AlertDialog. The contract is the same either way: a decision completes
 * [pendingResult]; closing the activity without one (Back, swipe away, process teardown) means deny;
 * [dismissPending] closes it for a request that timed out, which is not a decision.
 */
class GrantPermissionActivity : AppCompatActivity() {

    private var decided = false
    private var countdown: DenyCountdown? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        if (BuildConfig.GRANT_COMPOSE_UI) enableEdgeToEdge()
        else setTheme(R.style.Theme_HALService_GrantHost_Legacy) // dims the background, Compose draws its own scrim
        super.onCreate(savedInstanceState)
        current = this
        opened = true

        val deadline = intent.getLongExtra(EXTRA_DEADLINE, 0L).takeIf { it > 0 }
            ?: (System.currentTimeMillis() + HalService.GRANT_DIALOG_TIMEOUT_MS)
        val input = GrantRequestInputFactory.create(
            context = this,
            clientId = intent.getStringExtra(EXTRA_CLIENT_ID) ?: "Unknown",
            packageName = intent.getStringExtra(EXTRA_PACKAGE_NAME),
            origin = intent.getStringExtra(EXTRA_ORIGIN),
            requestedPermissions = intent.getStringArrayExtra(EXTRA_REQUESTED_PERMISSIONS)?.toList(),
            deadlineMs = deadline,
        )
        val state = GrantRequestInputFactory.uiState(input, this)

        // Back is "Don't allow" (the legacy dialog was not cancelable, but it also denied when closed).
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = completeWith(GrantDecision.Deny)
        })

        if (BuildConfig.GRANT_COMPOSE_UI) {
            setContent {
                HalTheme { GrantRequestContent(state, onDecision = ::completeWith) }
            }
        } else {
            showLegacyDialog(state, hasDeadline = intent.getLongExtra(EXTRA_DEADLINE, 0L) > 0)
        }
    }

    private fun showLegacyDialog(state: GrantRequestUiState, hasDeadline: Boolean) {
        val dialog = AlertDialog.Builder(this)
            .setTitle(GrantLegacyText.title(this, state))
            .setMessage(GrantLegacyText.message(this, state))
            .setPositiveButton(R.string.grant_allow_always) { _, _ ->
                completeWith(GrantDecision.AllowPermanent)
            }
            .setNeutralButton(R.string.grant_allow_today) { _, _ ->
                completeWith(GrantDecision.AllowDay)
            }
            .setNegativeButton(R.string.grant_deny) { _, _ ->
                completeWith(GrantDecision.Deny)
            }
            .setCancelable(false)
            .show()

        val gate = ConfirmKeyGate()
        dialog.setOnKeyListener { _, keyCode, event ->
            // Back is handled by the activity's callback; everything else goes through the scanner gate.
            keyCode != android.view.KeyEvent.KEYCODE_BACK && gate.onDialogKey(event)
        }

        if (hasDeadline) {
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.let { deny ->
                countdown = DenyCountdown(state.deadlineMs, deny.text.toString()) { deny.text = it }.also { it.start() }
            }
        }
    }

    private fun completeWith(decision: GrantDecision) {
        if (!decided) {
            decided = true
            pendingResult?.complete(decision)
            pendingResult = null
        }
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        countdown?.stop()
        if (current === this) current = null
        if (!decided) {
            pendingResult?.complete(GrantDecision.Deny)
            pendingResult = null
        }
    }

    companion object {
        const val EXTRA_CLIENT_ID = "client_id"
        const val EXTRA_PACKAGE_NAME = "package_name"
        const val EXTRA_ORIGIN = "origin"
        const val EXTRA_REQUESTED_PERMISSIONS = "requested_permissions"
        /** When the request times out (epoch ms); shown as the countdown. */
        const val EXTRA_DEADLINE = "deadline"

        var pendingResult: CompletableDeferred<GrantDecision>? = null

        /** The dialog activity was shown for the pending request (the notification was tapped). Read for the request log. */
        @Volatile var opened: Boolean = false

        /** The dialog activity on screen, so an unanswered request can close it. Main thread only. */
        private var current: GrantPermissionActivity? = null

        /** Closes the dialog of a request that timed out or whose client went away. */
        fun dismissPending() {
            pendingResult = null
            current?.let {
                it.decided = true // not a user's Deny
                it.finish()
            }
        }

        /** The "Don't allow" notification action: denies the pending request and closes the dialog if it is open. */
        fun denyPending() {
            pendingResult?.complete(GrantDecision.Deny)
            pendingResult = null
            current?.let {
                it.decided = true
                it.finish()
            }
        }
    }
}
