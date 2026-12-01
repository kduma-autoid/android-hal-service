package dev.duma.android.hal.service

import android.app.Application
import dev.duma.android.hal.service.surface.HalSurfaces

/**
 * Brings the tile and the widgets in line with reality whenever the app process starts (improvement #13d):
 * after an update, a kill or a boot nobody else would push the new state.
 */
class HalApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        HalSurfaces.refresh(this)
    }
}
