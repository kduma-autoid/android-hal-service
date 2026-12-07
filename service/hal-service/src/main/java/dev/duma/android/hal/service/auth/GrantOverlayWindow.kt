package dev.duma.android.hal.service.auth

import android.content.Context
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.duma.android.hal.service.ui.grant.GrantRequestContent
import dev.duma.android.hal.service.ui.grant.GrantRequestInputFactory
import dev.duma.android.hal.service.ui.grant.GrantRequestUiState
import dev.duma.android.hal.service.ui.grant.GRANT_SCRIM_ALPHA
import dev.duma.android.hal.service.ui.theme.HalTheme
import kotlinx.coroutines.CompletableDeferred

/**
 * The grant dialog as a Compose window over every app (spike #1; spec 7.3): a full-screen
 * `TYPE_APPLICATION_OVERLAY` window whose root is a [ComposeView] hosting the same [GrantRequestContent]
 * as [GrantPermissionActivity]. The scrim is the window's own dim (FLAG_DIM_BEHIND at the same 32% as the
 * Activity's Compose scrim): the window manager draws it behind us over any launcher, whatever the content does. Plan B is [GrantOverlayDialog]; the
 * caller (HalService) falls back to it when [show] throws, see [GrantOverlayFallback].
 *
 * Decision contract (identical to [GrantOverlayDialog] and the Activity):
 *  - Allow today / Always / Deny complete the deferred, once, and close the window.
 *  - Back is Deny (as in the Activity, whose Back callback denies). Taps outside the card do nothing.
 *  - The returned function closes the window without a decision (timeout, client gone); no-op once closed.
 *  - Hardware Enter etc. pass through [dev.duma.android.hal.service.ui.grant.ConfirmKeyGate] in the content.
 */
object GrantOverlayWindow {
    private const val TAG = "GrantOverlay"

    /**
     * Tapjacking protection (spike #5): with this on, touches are dropped while another app's window
     * covers ours (even partly). Our own windows never count as obscuring. Downside to check on the
     * device: a foreign floating overlay (chat head, screen filter) on top makes the dialog unresponsive
     * until it times out. Flip to false if that shows up in practice; the 800 ms arm delay still applies.
     */
    const val FILTER_TOUCHES_WHEN_OBSCURED = true

    /** Shows the window and returns a function closing it. Throws on any failure; the caller falls back. */
    fun show(
        context: Context,
        clientId: String,
        packageName: String?,
        origin: String?,
        requestedPermissions: List<String>?,
        deferred: CompletableDeferred<GrantDecision>,
        deadlineMs: Long,
    ): () -> Unit {
        val windowContext = themedContext(OperatorDisplay.contextFor(context), context)
        val state = GrantRequestInputFactory.uiState(
            GrantRequestInputFactory.create(windowContext, clientId, packageName, origin, requestedPermissions, deadlineMs),
            windowContext,
        )
        val host = Host(windowContext, state) { decision -> deferred.complete(decision) }
        GrantOverlayFallback.markAttempt(context)
        try {
            host.attach(windowContext.getSystemService(WindowManager::class.java))
        } catch (t: Throwable) {
            host.dismiss()
            GrantOverlayFallback.markShown(context)
            throw t
        }
        host.view.viewTreeObserver.addOnDrawListener(object : ViewTreeObserver.OnDrawListener {
            override fun onDraw() {
                GrantOverlayFallback.markShown(context)
                host.view.post { host.view.viewTreeObserver.removeOnDrawListener(this) }
            }
        })
        return host::dismiss
    }

    /**
     * The display context with the app's night mode and locales applied (spike #3): the default-display
     * context can carry a configuration of its own, the app's resources are the ones that follow the
     * system's dark mode and the per-app language.
     */
    internal fun themedContext(display: Context, app: Context): Context {
        val config = Configuration(display.resources.configuration)
        val source = app.resources.configuration
        config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
            (source.uiMode and Configuration.UI_MODE_NIGHT_MASK)
        config.setLocales(source.locales)
        config.setLayoutDirection(source.locales.get(0))
        return display.createConfigurationContext(config)
    }

    internal fun layoutParams() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_SYSTEM_ALERT,
        // Focusable (no FLAG_NOT_FOCUSABLE): needed for keys (Back, Tab, Enter gate) and TalkBack.
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
            WindowManager.LayoutParams.FLAG_DIM_BEHIND,
        PixelFormat.TRANSLUCENT,
    ).apply {
        title = "HAL grant request"
        dimAmount = GRANT_SCRIM_ALPHA
    }

    /** The window, its minimal lifecycle/saved-state/view-model owners and the decision plumbing. */
    internal class Host(
        context: Context,
        state: GrantRequestUiState,
        private val onDecision: (GrantDecision) -> Unit,
    ) : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {

        private val registry = LifecycleRegistry(this)
        private val savedState = SavedStateRegistryController.create(this)
        private val store = ViewModelStore()
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry
        override val viewModelStore: ViewModelStore get() = store

        private var windowManager: WindowManager? = null
        private var attached = false
        private var closed = false

        /** Window root; ComposeView is final, so the key handling lives in this wrapper. */
        val view: FrameLayout = object : FrameLayout(context) {
            // Back = Deny, like the Activity; consumed on both edges so nothing else sees it.
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                    if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) decide(GrantDecision.Deny)
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }

        init {
            savedState.performAttach()
            savedState.performRestore(null as Bundle?)
            registry.currentState = Lifecycle.State.CREATED
            view.setViewTreeLifecycleOwner(this)
            view.setViewTreeSavedStateRegistryOwner(this)
            view.setViewTreeViewModelStoreOwner(this)
            view.filterTouchesWhenObscured = FILTER_TOUCHES_WHEN_OBSCURED
            view.isFocusable = true
            view.isFocusableInTouchMode = true
            val compose = ComposeView(context).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                setContent { HalTheme { GrantRequestContent(state, onDecision = ::decide, drawScrim = false) } }
            }
            view.addView(compose, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }

        fun attach(wm: WindowManager) {
            windowManager = wm
            wm.addView(view, layoutParams())
            attached = true
            registry.currentState = Lifecycle.State.STARTED
            registry.currentState = Lifecycle.State.RESUMED
            Log.i(TAG, "Compose overlay window shown")
            view.requestFocus()
        }

        private fun decide(decision: GrantDecision) {
            if (closed) return
            onDecision(decision)
            dismiss()
        }

        /** Closes the window without a decision; idempotent. */
        fun dismiss() {
            if (closed) return
            closed = true
            // The lifecycle ends after the view is gone, so the composition is disposed while still alive.
            try {
                if (attached) windowManager?.removeView(view)
            } catch (e: Exception) {
                Log.w(TAG, "Removing the overlay window failed", e)
            } finally {
                attached = false
                registry.currentState = Lifecycle.State.DESTROYED
                store.clear()
            }
        }
    }
}
