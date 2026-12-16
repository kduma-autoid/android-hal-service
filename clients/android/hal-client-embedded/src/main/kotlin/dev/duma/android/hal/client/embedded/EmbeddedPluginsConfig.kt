package dev.duma.android.hal.client.embedded

import dev.duma.android.hal.contract.HalPlugin

/** Whether an embedded plugin is visible to HAL Service (plan section 7). */
enum class PluginExposure {
    /** Usable by this app only (local routes and offline fallback). HAL never sees it. */
    PRIVATE,

    /** Usable locally and also served to HAL Service through the app's provider component. */
    SHARED,
}

/**
 * Creates the one instance of a plugin the host owns. Called exactly once, at install time, from
 * `Application.onCreate`: it must be cheap and must not touch hardware (that belongs in
 * [HalPlugin.initialize], which runs lazily on the first lease).
 */
fun interface PluginFactory {
    fun create(): HalPlugin
}

/** One `register(...)` call. */
class PluginRegistration internal constructor(val factory: PluginFactory, val exposure: PluginExposure) {
    /** Identity used to compare two installs: the factory's class (one per lambda call site) and the exposure. */
    internal val signature: String get() = "${factory.javaClass.name}:$exposure"
}

/** Immutable list of registrations, built with [Builder] (Kotlin DSL or Java). */
class EmbeddedPluginsConfig private constructor(val registrations: List<PluginRegistration>) {

    class Builder internal constructor() {
        private val items = ArrayList<PluginRegistration>()

        /** Registers a plugin; [exposure] defaults to [PluginExposure.PRIVATE]. */
        @JvmOverloads
        fun register(factory: PluginFactory, exposure: PluginExposure = PluginExposure.PRIVATE): Builder = apply {
            items += PluginRegistration(factory, exposure)
        }

        fun build(): EmbeddedPluginsConfig = EmbeddedPluginsConfig(items.toList())
    }

    companion object {
        @JvmStatic
        fun builder(): Builder = Builder()
    }
}
