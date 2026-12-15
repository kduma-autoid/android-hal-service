package dev.duma.android.hal.generated

import android.app.Application
import java.util.concurrent.CopyOnWriteArrayList

/** Test stand-in for the class the Expo/Capacitor tooling generates. */
object HalGeneratedPlugins {
    val installs = CopyOnWriteArrayList<Application>()

    @JvmStatic
    fun install(application: Application) {
        installs += application
    }
}
