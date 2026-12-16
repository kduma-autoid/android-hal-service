package dev.duma.android.hal.service.ui.hardware

/**
 * What the Hardware screens read and write. [HardwareMapper] is the real implementation over
 * `PluginRegistry`; view-model tests inject a fake.
 */
interface HardwareBackend {
    /** Null while the service is not running (no registry). */
    fun readLists(): HardwareListsUi?

    fun readPlugin(id: String): DetailState<PluginDetailUi>

    fun readInterface(id: String): DetailState<InterfaceDetailUi>

    fun setPluginSetting(pluginId: String, key: String, value: Boolean)

    fun setExperimental(pluginId: String, enabled: Boolean)

    fun setProviderEnabled(interfaceId: String, pluginId: String, enabled: Boolean)

    /** Moves a provider one step up (-1) or down (+1) among the supported ones. */
    fun moveProvider(interfaceId: String, pluginId: String, delta: Int)

    /** Pins [pluginId] to one implementation, or back to automatic selection. The registry decides what that means. */
    fun setImplementation(pluginId: String, choice: ImplementationChoice)
}
