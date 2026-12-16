package dev.duma.android.hal.contract

/**
 * Implemented by a [PluginContext] that wants to learn how a plugin's initialization ended. HAL's
 * context implements it; [AidlPluginAdapter] forwards the provider's `IPluginContext.onInitialized`
 * to it. It is a separate interface so the public [PluginContext] stays untouched.
 *
 * A provider whose `initialize` finishes after `IHardwarePlugin.initialize` returned (a hosted SHARED
 * plugin, a standalone bundle that initializes on its main thread) reports the outcome exactly once per
 * initialize. `success = false` means the plugin could not start, which is NOT the same as "no hardware"
 * (that is `setPluginAvailable(false)` from a plugin that did initialize): HAL fails over to the next copy.
 *
 * Called on a Binder thread.
 */
interface InitializationObserver {
    fun onInitializationResult(success: Boolean, error: String?)
}
