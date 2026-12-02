package dev.duma.android.hal.service.ui.shell

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.duma.android.hal.service.service.HalService
import dev.duma.android.hal.service.surface.HalSurfaces
import dev.duma.android.hal.service.ui.state.HalStateRepository
import dev.duma.android.hal.service.ui.theme.HalTheme

/**
 * Entry point of the new Compose UI. Reachable from the old dashboard's drawer ("Try new UI", development
 * builds only); it has no launcher intent filter yet.
 */
class MainActivity : ComponentActivity() {
    private var newTarget by mutableStateOf<DeepLinkRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Like DashboardActivity.autoStartService: opening the UI brings the service up.
        if (savedInstanceState == null && !HalService.isServiceRunning) HalStateRepository.get(this).start()
        setContent { HalTheme { HalApp(initialTarget = intent.getStringExtra(EXTRA_TARGET), newTarget = newTarget) } }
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
