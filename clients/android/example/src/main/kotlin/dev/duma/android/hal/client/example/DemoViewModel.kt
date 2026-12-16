package dev.duma.android.hal.client.example

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import dev.duma.android.hal.client.core.HalRuntimeRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/** Holds the [DemoController] across configuration changes; closes its client when the screen is gone for good. */
class DemoViewModel(app: Application) : AndroidViewModel(app) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val controller = DemoController(
        scope = scope,
        clientFactory = { mode -> ExampleClients.create(app, mode) },
        // The embedded runtime is installed by the flavour's Application code; the `client` role has none.
        hasLocalRuntime = { HalRuntimeRegistry.localRuntime != null },
        initialMode = FlavorProfile.defaultMode,
    ).also { it.start() }

    override fun onCleared() {
        controller.close()
        scope.cancel()
    }
}
