package dev.duma.android.hal.client.example

import android.content.Context
import dev.duma.android.hal.client.HalClient

/** Builds the clients of this app; shared by the Compose UI (Kotlin API) and `JavaDemoActivity` (Java API). */
object ExampleClients {
    /** The only permission the demo interface needs (`demo.echo`, `demo.ping`, `demo.emit`, event `demo.notice`). */
    const val DEMO_PERMISSION = "demo"

    /**
     * A client for [mode]. The clientId is this app's package name, so HAL's consent dialog and token list tell
     * the example roles (`pos`, `posNext`, `client`) apart.
     *
     * Throws [IllegalStateException] for [DemoMode.STANDALONE] when this build embeds no plugins.
     */
    @JvmStatic
    fun create(context: Context, mode: DemoMode): HalClient =
        HalClient.builder(context)
            .clientId(context.applicationContext.packageName)
            .requestedPermissions(DEMO_PERMISSION)
            .mode(mode.halMode)
            .build()
}
