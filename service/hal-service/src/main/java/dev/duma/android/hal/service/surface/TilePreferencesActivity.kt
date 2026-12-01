package dev.duma.android.hal.service.surface

import android.app.Activity
import android.os.Bundle
import dev.duma.android.hal.service.BuildConfig
import dev.duma.android.hal.service.ui.shell.MainActivity
import dev.duma.android.hal.service.ui.shell.ShortcutTarget

/**
 * Long-press on the Quick Settings tile (`android.service.quicksettings.action.QS_TILE_PREFERENCES`). Without
 * a handler Android opens the system App info; this opens our own app instead: Settings > Device setup in
 * development builds ([MainActivity]), the dashboard in stable ones.
 *
 * Exported because SystemUI starts it, but only for that one action; it reads nothing from the incoming
 * intent and forwards to a fixed, internal target, so a foreign caller can at most open our own app.
 */
class TilePreferencesActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val intent = HalSurfaces.openAppIntent(this)
        if (BuildConfig.DEVELOPMENT) intent.putExtra(MainActivity.EXTRA_TARGET, ShortcutTarget.DEVICE_SETUP)
        startActivity(intent)
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
