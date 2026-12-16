package dev.duma.android.hal.client.example

import android.app.Application

/**
 * The `client` role: no embedded plugins, no provider slot. It can only use plugins through HAL Service, like the
 * "second application" of plan section 18.4 (steps 5 and 13).
 */
object FlavorProfile {
    val defaultMode = DemoMode.REMOTE

    val embeddedSummary: String get() = "nothing (client only)"

    @Suppress("UNUSED_PARAMETER")
    fun install(app: Application) = Unit
}
