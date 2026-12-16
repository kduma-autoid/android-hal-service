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

/**
 * Transparent activity that shows a permission grant dialog to the user.
 * Used as notification fallback when SYSTEM_ALERT_WINDOW is not granted.
 * It belongs to exactly one request, named by [EXTRA_REQUEST_ID]; the decision is delivered through
 * [PendingGrants], never through shared mutable state, so concurrent or stale requests cannot interfere.
 *
 * The content is the Compose [GrantRequestContent]. A decision completes the request; closing the
 * activity without one (Back, swipe away) means deny; [dismissPending] closes it for a request that
 * timed out, which is not a decision. An activity started for a request that is no longer pending (an old
 * notification tapped late) closes at once.
 */
class GrantPermissionActivity : ComponentActivity() {

    private var decided = false
    private var requestId = NO_REQUEST

    override fun onCreate(savedInstanceState: Bundle?) {
        enableTransparentEdgeToEdge()
        super.onCreate(savedInstanceState)
        requestId = intent.getLongExtra(EXTRA_REQUEST_ID, NO_REQUEST)
        if (!PendingGrants.isPending(requestId)) {
            decided = true // nothing to decide: must not deny anything on the way out
            finish()
            return
        }
        open.getOrPut(requestId) { mutableListOf() } += this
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
            override fun handleOnBackPressed() {
                // The notification tapped twice leaves two screens for one request: leaving one of them
                // is not a refusal while the other is still asking.
                if ((open[requestId]?.count { it !== this@GrantPermissionActivity && !it.isFinishing } ?: 0) > 0) {
                    decided = true
                    finish()
                } else {
                    completeWith(GrantDecision.Deny)
                }
            }
        })

        setContent {
            HalTheme { GrantRequestContent(state, onDecision = ::completeWith) }
        }
    }

    private fun completeWith(decision: GrantDecision) {
        if (!decided) {
            decided = true
            PendingGrants.complete(requestId, decision)
        }
        finish()
        finishAll(requestId) // a decision closes every screen of the request
    }

    override fun onDestroy() {
        super.onDestroy()
        val siblings = open[requestId]
        siblings?.remove(this)
        if (siblings != null && siblings.isEmpty()) open.remove(requestId)
        // Only the last screen of a request going away without a decision is a refusal. A rotation
        // recreates the activity: that is not a refusal either.
        if (!decided && !isChangingConfigurations && siblings.isNullOrEmpty()) {
            PendingGrants.complete(requestId, GrantDecision.Deny)
        }
    }

    companion object {
        const val EXTRA_REQUEST_ID = "request_id"
        const val EXTRA_CLIENT_ID = "client_id"
        const val EXTRA_PACKAGE_NAME = "package_name"
        const val EXTRA_ORIGIN = "origin"
        const val EXTRA_REQUESTED_PERMISSIONS = "requested_permissions"
        /** When the request times out (epoch ms); shown as the countdown. */
        const val EXTRA_DEADLINE = "deadline"
        private const val NO_REQUEST = -1L

        /**
         * The dialog activity was shown for the request currently being asked (the notification was tapped).
         * Read for the request log. A single flag is enough because consent dialogs are serialized HAL-wide
         * ([ConsentCoordinator]): it is reset when the next dialog starts and read before the one after.
         */
        @Volatile var opened: Boolean = false

        /** The dialog activities on screen by request id, so an unanswered request can close its own. Main thread only. */
        private val open = HashMap<Long, MutableList<GrantPermissionActivity>>()

        /** Closes the dialog of request [id] that timed out or whose client went away; other requests are untouched. */
        fun dismissPending(id: Long) {
            PendingGrants.release(id)
            finishAll(id)
        }

        /** Finishes every screen of request [id] without letting any of them deny it. */
        private fun finishAll(id: Long) {
            open.remove(id)?.forEach {
                it.decided = true // not a user's Deny
                it.finish()
            }
        }

        /** The "Don't allow" notification action: denies request [id]. True when it was still pending. */
        fun denyPending(id: Long): Boolean {
            val wasPending = PendingGrants.complete(id, GrantDecision.Deny)
            finishAll(id)
            return wasPending
        }
    }
}
