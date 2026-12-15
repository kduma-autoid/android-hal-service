package dev.duma.android.hal.client.embedded

import android.app.Application
import android.util.Log
import dev.duma.android.hal.client.core.HalRuntimeRegistry

/**
 * Entry point of the embedded plugin host. Call [install] from `Application.onCreate`; it needs no Activity,
 * client or JavaScript runtime, so HAL can start the app's provider process on its own.
 *
 * Kotlin:
 * ```
 * HalEmbeddedPlugins.install(this) {
 *     register(factory = { DemoAlphaPlugin() }, exposure = PluginExposure.SHARED)
 *     register(factory = { MyInternalPlugin() })            // PRIVATE
 * }
 * ```
 * Java:
 * ```
 * HalEmbeddedPlugins.install(this, EmbeddedPluginsConfig.builder()
 *     .register(DemoAlphaPlugin::new, PluginExposure.SHARED)
 *     .build());
 * ```
 */
object HalEmbeddedPlugins {
    private const val TAG = EmbeddedPluginHost.TAG
    private val installLock = Any()

    @Volatile
    private var installed: Installed? = null

    private class Installed(val host: EmbeddedPluginHost, val signature: List<String>)

    /** The installed host, or null before [install]. */
    @JvmStatic
    val host: EmbeddedPluginHost? get() = installed?.host

    /** The provider-facing view of [host]. */
    @JvmStatic
    val hostedAccess: HostedPluginAccess? get() = installed?.host

    /** Kotlin DSL form; see [EmbeddedPluginsConfig.Builder.register]. */
    @JvmStatic
    fun install(application: Application, block: EmbeddedPluginsConfig.Builder.() -> Unit): EmbeddedPluginHost =
        install(application, EmbeddedPluginsConfig.builder().apply(block).build())

    /**
     * Creates the host (once per process), registers it as [HalRuntimeRegistry.localRuntime] and returns it.
     * Idempotent: a second call returns the existing host and only logs when its registrations differ from the
     * first call's (compared by factory class and exposure).
     */
    @JvmStatic
    fun install(application: Application, config: EmbeddedPluginsConfig): EmbeddedPluginHost = synchronized(installLock) {
        val signature = config.registrations.map { it.signature }
        installed?.let { existing ->
            if (existing.signature != signature) {
                Log.w(TAG, "HalEmbeddedPlugins.install called again with different registrations; keeping the first host")
            }
            return existing.host
        }
        val host = EmbeddedPluginHost(application, config.registrations)
        installed = Installed(host, signature)
        HalRuntimeRegistry.localRuntime = host
        host
    }

    /** Test support: forgets the installed host and unregisters it from [HalRuntimeRegistry]. */
    internal fun resetForTesting() = synchronized(installLock) {
        installed?.host?.releaseLocalLeases()
        installed = null
        HalRuntimeRegistry.localRuntime = null
    }
}
