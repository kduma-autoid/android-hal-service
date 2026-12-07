package dev.duma.android.hal.service.ui.shell

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import dev.duma.android.hal.service.ui.theme.enableTransparentEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.duma.android.hal.service.service.HalService
import dev.duma.android.hal.service.surface.HalSurfaces
import dev.duma.android.hal.service.ui.state.HalStateRepository
import dev.duma.android.hal.service.ui.theme.HalTheme

/**
 * The app's only activity UI (Compose), in every variant. The launcher entry is the `.service.DashboardActivity`
 * activity-alias in the manifest, which keeps the old launcher component name working.
 */
class MainActivity : ComponentActivity() {
    private var newTarget by mutableStateOf<DeepLinkRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableTransparentEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Opening the UI brings the service up: only on first creation, never on a recreation. A keyboard
        // coming or going (a scanner handed back on Stop) recreates the activity, and would start the service
        // the user has just stopped. Hence no `configChanges` for keyboard/navigation in the manifest either:
        // recreation is harmless now, and the UI state is saved.
        if (savedInstanceState == null && !HalService.isServiceRunning) HalStateRepository.get(this).start()
        setContent { HalTheme { HalApp(initialTarget = intent.getStringExtra(EXTRA_TARGET), newTarget = newTarget) } }
        disableDefaultFocusHighlight()
    }

    /**
     * A key press (a scanner typing) makes the view that holds the focus draw the platform's default focus
     * highlight over the whole screen, and touching does not take it away again. Compose draws its own
     * focus indication on the controls, so the platform one is switched off on the views around it.
     */
    private fun disableDefaultFocusHighlight() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        window.decorView.defaultFocusHighlightEnabled = false
        val content = findViewById<ViewGroup>(android.R.id.content)
        content.defaultFocusHighlightEnabled = false
        for (i in 0 until content.childCount) content.getChildAt(i).defaultFocusHighlightEnabled = false
    }

    /** The widget (or a shortcut) opened a screen while this activity was already up (it is `singleTop` for them). */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        newTarget = DeepLinkRequest(intent.getStringExtra(EXTRA_TARGET), (newTarget?.seq ?: 0) + 1)
    }

    override fun onStop() {
        super.onStop()
        // Permissions may have changed while the user was away: keep the widget's "needs attention" honest.
        HalSurfaces.refresh(this)
    }

    companion object {
        /** App shortcuts (res/xml/shortcuts.xml) open a screen directly: one of [ShortcutTarget]'s keys. */
        const val EXTRA_TARGET = "dev.duma.android.hal.service.extra.TARGET"
    }
}
