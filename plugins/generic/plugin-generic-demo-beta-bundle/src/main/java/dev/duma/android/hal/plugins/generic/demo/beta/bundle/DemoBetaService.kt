package dev.duma.android.hal.plugins.generic.demo.beta.bundle

import android.app.Service
import android.content.Intent
import android.os.IBinder
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.PluginBuildInfo
import dev.duma.android.hal.contract.PluginServiceWrapper
import dev.duma.android.hal.plugins.generic.demo.DemoBetaPlugin
import dev.duma.android.hal.plugins.generic.demo.DemoInterface

/**
 * Base of the bundle's services: serves one plugin over AIDL. The plugins need no hardware, so they are always
 * available once installed.
 */
abstract class DemoBundleService : Service() {
    private var wrapper: PluginServiceWrapper? = null

    protected abstract fun createPlugin(): HalPlugin

    override fun onBind(intent: Intent): IBinder {
        return PluginServiceWrapper(VersionedPlugin(createPlugin(), BETA_BUILD), applicationContext)
            .also { wrapper = it }
    }

    override fun onDestroy() {
        wrapper?.dispose()
        wrapper = null
        super.onDestroy()
    }

    private companion object {
        /** Same values as the manifest meta-data (both come from `hal.demoBeta.versionCode`). */
        val BETA_BUILD = PluginBuildInfo(
            versionCode = BuildConfig.BETA_BUILD_VERSION_CODE,
            versionName = BuildConfig.BETA_BUILD_VERSION_NAME,
            artifact = "plugin-generic-demo-lib",
        )
    }
}

/** [DemoBetaPlugin] (`demo.beta`, the `demo` interface's reversing provider), served as an independent bundle. */
class DemoBetaService : DemoBundleService() {
    override fun createPlugin(): HalPlugin = DemoBetaPlugin()
}

/**
 * [DemoInterface] (`interface.demo`), the definer of the `demo` contract. A second service in the same APK so a HAL
 * build without the demo module (a stable one) still knows the interface when no app embeds the definer, or after the
 * last such app is uninstalled. HAL accepts a non-built-in definer only while no built-in defines the interface.
 */
class DemoInterfaceService : DemoBundleService() {
    override fun createPlugin(): HalPlugin = DemoInterface()
}

/**
 * Reports [buildInfo] instead of the one resolved from the library's generated `HalBuildInfo`, so a tester can pick
 * the release number HAL ranks this copy by. Everything else is the wrapped plugin.
 */
private class VersionedPlugin(
    private val delegate: HalPlugin,
    override val buildInfo: PluginBuildInfo?,
) : HalPlugin by delegate
