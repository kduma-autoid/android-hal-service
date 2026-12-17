package dev.duma.android.hal.service.surface

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import dev.duma.android.hal.service.R

/**
 * Quick Settings tile (improvement #8). Shows whether the service runs and starts it with one tap, without
 * opening the app. Tapping while it runs opens the app; it never stops the service (that cuts hardware off
 * for every app, so it stays behind a confirmation in the app).
 *
 * Not an "active tile": the system binds it whenever the panel opens, so [onStartListening] reads the truth
 * even after the process was killed. The service additionally calls `requestListeningState` when the shown state changes (only while the tile is added).
 *
 * Long-press on the tile opens the app through [TilePreferencesActivity] (QS_TILE_PREFERENCES).
 */
class HalTileService : TileService() {

    override fun onTileAdded() {
        HalSurfaces.setTileAdded(this, true)
    }

    override fun onTileRemoved() {
        HalSurfaces.setTileAdded(this, false)
    }

    override fun onStartListening() {
        // Tiles added before the flag existed never got onTileAdded; being bound proves the tile is there.
        if (!HalSurfaces.isTileAdded(this)) HalSurfaces.setTileAdded(this, true)
        render(SurfaceStateReader.get(this).readCheap())
    }

    override fun onClick() {
        val state = SurfaceStateReader.get(this).readCheap()
        if (state.running) {
            if (isLocked) unlockAndRun { openApp() } else openApp()
        } else {
            startService(state)
        }
    }

    private fun startService(state: SurfaceState) {
        try {
            HalSurfaces.startService(this)
            Log.i(TAG, "Start path: direct foreground service start from onClick")
            render(state.copy(status = SurfaceStatus.Starting))
        } catch (e: IllegalStateException) {
            // Android 12+ refuses a foreground start from the background (ForegroundServiceStartNotAllowedException).
            Log.w(TAG, "Start path: direct start refused (${e.javaClass.simpleName}), using the ServiceStartActivity trampoline")
            launchAndCollapse(Intent(this, ServiceStartActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun openApp() {
        Log.i(TAG, "Tap while running: opening the app")
        launchAndCollapse(HalSurfaces.openAppIntent(this))
    }

    private fun launchAndCollapse(intent: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun render(state: SurfaceState, starting: Boolean = false) {
        val tile = qsTile ?: return
        val model = SurfaceMapper.tile(state, starting)
        tile.state = when (model.kind) {
            TileKind.Active -> Tile.STATE_ACTIVE
            TileKind.Inactive -> Tile.STATE_INACTIVE
            TileKind.Unavailable -> Tile.STATE_UNAVAILABLE
        }
        tile.label = getString(R.string.tile_label)
        tile.icon = Icon.createWithResource(this, R.drawable.ic_stat_hal)
        val subtitle = when (val s = model.subtitle) {
            is TileSubtitle.Running -> getString(R.string.tile_subtitle_running, s.port)
            TileSubtitle.NeedsAttention -> getString(R.string.attention_title)
            TileSubtitle.TapToStart -> getString(R.string.tile_subtitle_stopped)
            TileSubtitle.CrashedTapToStart -> getString(R.string.tile_subtitle_crashed)
            TileSubtitle.Starting -> getString(R.string.tile_subtitle_starting)
        }
        // The subtitle only exists from Android 10; below that the label is all there is.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = subtitle
        else if (model.subtitle == TileSubtitle.NeedsAttention) tile.label = "⚠ ${tile.label}"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) tile.stateDescription = subtitle
        tile.updateTile()
    }

    private companion object {
        const val TAG = "HalTile"
    }
}
