package dev.duma.android.hal.client.example

import android.app.Application
import android.util.Log
import dev.duma.android.hal.client.embedded.HalEmbeddedPlugins
import dev.duma.android.hal.client.embedded.PluginExposure
import dev.duma.android.hal.client.provider.HalProviderDiagnostics
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.PluginBuildInfo
import dev.duma.android.hal.plugins.generic.demo.DemoAlphaPlugin
import dev.duma.android.hal.plugins.generic.demo.DemoInterface

/**
 * Roles that embed plugins (`pos`, `posNext`; the source directory is shared, see build.gradle.kts): this app brings
 * its own copy of `demo.alpha`, usable in-process and, being SHARED, also by HAL Service.
 */
object FlavorProfile {
    val defaultMode = DemoMode.HYBRID

    /** Short description of what this build embeds, for the header of the screen. */
    val embeddedSummary: String get() = "demo.alpha ${BuildConfig.ALPHA_VERSION_NAME} (build ${BuildConfig.ALPHA_VERSION_CODE}) + interface.demo, SHARED"

    fun install(app: Application) {
        HalEmbeddedPlugins.install(app) {
            register(
                factory = { VersionedPlugin(DemoAlphaPlugin(), ALPHA_BUILD) },
                exposure = PluginExposure.SHARED,
            )
            // The definer of the `demo` contract, shared too: a HAL without the demo module (a stable build) has no
            // `demo` interface unless an app supplies its definer, and HAL accepts that only while no built-in
            // defines it (a development HAL ignores it with a warning). Its manifest slot is HalPluginSlot1; its
            // build number is the demo library's own (`HalBuildInfo`), which the manifest placeholders repeat.
            register(factory = { DemoInterface() }, exposure = PluginExposure.SHARED)
        }
        // Compares the manifest's provider slot with the registered plugins; logs a warning per mismatch (tag HalProvider).
        if (BuildConfig.DEBUG) HalProviderDiagnostics.checkAndLog(app)
        Log.i("HalExample", "Embedded plugins installed: $embeddedSummary")
    }

    /**
     * The release this copy of Alpha reports. HAL ranks implementations of one pluginId by this build version code
     * (docs/spec/plugin-sources.md), so the Gradle properties `hal.example.alphaVersionCode` /
     * `hal.example.alphaNextVersionCode` decide how this Alpha ranks against other copies of demo.alpha. The manifest slot
     * carries the same numbers (placeholders), HAL reads those before the service answers.
     */
    private val ALPHA_BUILD = PluginBuildInfo(
        versionCode = BuildConfig.ALPHA_VERSION_CODE,
        versionName = BuildConfig.ALPHA_VERSION_NAME,
        artifact = "plugin-generic-demo-lib",
    )
}

/**
 * [DemoAlphaPlugin] is final, so the build number is changed by delegation: everything is the wrapped plugin except
 * [buildInfo], which `HalPlugin` otherwise resolves from the library's generated `HalBuildInfo`.
 */
private class VersionedPlugin(
    private val delegate: HalPlugin,
    override val buildInfo: PluginBuildInfo?,
) : HalPlugin by delegate
