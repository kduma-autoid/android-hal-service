package dev.duma.android.hal.contract

/**
 * In-process hardware plugin interface. Each plugin (e.g. Sunmi printer, scanner)
 * implements this interface. hal-service registers plugins and routes commands
 * to the appropriate plugin based on method name (e.g. "sunmi.printer.print").
 */
interface HalPlugin {
    val pluginId: String
    val version: Int
    fun isSupported(): Boolean
    fun getCapabilities(): List<String>
    fun getDescriptor(): PluginDescriptor
    fun initialize(pluginContext: PluginContext)
    suspend fun execute(method: String, params: String): CommandResult
    fun setEventCallback(callback: HalPluginEventCallback?)

    /**
     * Releases resources acquired in [initialize] (e.g. registered BroadcastReceivers,
     * bound services). Called when the plugin is torn down — on hal-service shutdown,
     * when displaced by a higher-priority plugin, or from a bundle Service's onDestroy.
     * Default is a no-op; override only if the plugin holds releasable resources.
     */
    fun dispose() {}

    /** User-facing settings shown on the plugin's detail screen in hal-service. Default: none. */
    fun getSettings(): List<PluginSetting> = emptyList()

    /** Stable metadata. Reading this must not access hardware or start a dialog. */
    fun getPermissionRequirements(): List<PermissionRequirement> = emptyList()

    /** The coordinator selected this attached device. Recheck access before requesting it. */
    fun requestUsbPermission(deviceKey: String, attempt: String): Boolean = false

    /** An embedded instance kept alive locally gained or lost a HAL permission coordinator. */
    fun onUsbPermissionHostChanged(managed: Boolean) {}

    /** Recheck and report actual USB access without starting a dialog. */
    fun refreshUsbPermission(deviceKey: String) {}

    /** Called when the user changes one of [getSettings] (on the thread that made the change). */
    fun onSettingChanged(key: String, value: Boolean) {}

    /**
     * Key events of this plugin's peripherals that HAL's keyboard filter should swallow, e.g. a HID
     * keyboard by its USB id ([KeyboardFilterRule.UsbDevice]). While the user has enabled the filter
     * (one Android accessibility service in the HAL app, shared by all plugins), matching key
     * DOWN/UP events are consumed so they never reach the focused app — the plugin delivers the data
     * through its own API instead. Keystrokes injected in software are out of its reach.
     *
     * Read once when the plugin registers; the list is expected to be constant for the instance.
     * Default: none.
     */
    fun getKeyboardFilterRules(): List<KeyboardFilterRule> = emptyList()

    /**
     * Release this implementation was built as (generated `HalBuildInfo` of its library), or null
     * when the library carries none. Resolved by walking up the plugin class's package; a remote
     * plugin reports the value over AIDL instead.
     */
    val buildInfo: PluginBuildInfo? get() = PluginBuildInfo.lookup(javaClass)
}
