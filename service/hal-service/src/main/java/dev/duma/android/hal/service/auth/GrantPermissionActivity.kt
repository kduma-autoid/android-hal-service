package dev.duma.android.hal.service.auth

import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import dev.duma.android.hal.service.ui.theme.enableTransparentEdgeToEdge
import androidx.activity.ComponentActivity
import dev.duma.android.hal.service.service.HalService
import dev.duma.android.hal.service.ui.grant.GrantRequestContent
import dev.duma.android.hal.service.ui.grant.GrantRequestInputFactory
import dev.duma.android.hal.service.ui.theme.HalTheme
import kotlinx.coroutines.CompletableDeferred

/**
 * Transparent activity that shows a permission grant dialog to the user.
 * Used as notification fallback when SYSTEM_ALERT_WINDOW is not granted.
 * Result is delivered via [pendingResult] CompletableDeferred in companion object.
 *
 * The content is the Compose [GrantRequestContent]. A decision completes
 * [pendingResult]; closing the activity without one (Back, swipe away, process teardown) means deny;
 * [dismissPending] closes it for a request that timed out, which is not a decision.
 */
class GrantPermissionActivity : ComponentActivity() {

    private var decided = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableTransparentEdgeToEdge()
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

        // Back is "Don't allow".
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = completeWith(GrantDecision.Deny)
        })

        setContent {
            HalTheme { GrantRequestContent(state, onDecision = ::completeWith) }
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
