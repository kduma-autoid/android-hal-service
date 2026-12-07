package dev.duma.android.hal.service.surface

import android.app.Activity
import android.os.Bundle
import android.util.Log

/**
 * Invisible trampoline: starts the service and finishes at once. The Quick Settings tile launches it with
 * `startActivityAndCollapse` when Android refuses to start a foreground service straight from the tile
 * (spike #14); the widget starts it the same way, which also lets the tap show "Starting…" at once (spike #16). Translucent, no UI, not kept in recents.
 */
class ServiceStartActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { HalSurfaces.startService(this) }
            .onFailure {
                Log.w("HalTile", "Trampoline could not start the service either", it)
                HalSurfaces.clearStarting(this)
                HalSurfaces.refresh(this)
            }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
