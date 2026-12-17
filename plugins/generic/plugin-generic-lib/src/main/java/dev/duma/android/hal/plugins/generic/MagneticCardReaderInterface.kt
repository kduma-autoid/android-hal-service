package dev.duma.android.hal.plugins.generic

import dev.duma.android.hal.contract.toInterfaceContract
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.InterfaceContract
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor

/**
 * Definer for the `magneticCardReader` interface — the unified magnetic stripe surface.
 *
 * Two kinds of provider fit it:
 * - **passive** readers (e.g. `sunmi.card`) that only report swipes via `magneticCardReader.onSwipe`;
 * - **active** readers/writers (e.g. `msr605x`) that can also be asked to wait for a swipe
 *   (`read`, feature `read`) and to encode a card (`write`, feature `write`).
 *
 * Track data is always given **without sentinels** (`%`/`;` … `?`). In a read result or event a
 * track is a string, `""` when the track is empty, or `null` when it could not be read.
 *
 * This plugin only *registers* the contract (no hardware, no capabilities).
 */
class MagneticCardReaderInterface : HalPlugin {

    override val pluginId = "interface.magneticCardReader"
    override val version = 1

    override fun isSupported(): Boolean = true

    override fun getCapabilities(): List<String> = emptyList()

    override fun getDescriptor(): PluginDescriptor = PluginDescriptor(
        pluginId = pluginId,
        name = "[Interface] Magnetic Card Reader",
        version = version,
        capabilities = emptyList(),
        groups = emptyList(),
        definesInterfaces = listOf(MAGNETIC_CARD_READER_CONTRACT)
    )

    override fun initialize(pluginContext: PluginContext) {}

    // Never routed here — interface methods run on the resolved provider plugin.
    override suspend fun execute(method: String, params: String): CommandResult =
        CommandResult.unsupportedMethod(method)

    override fun setEventCallback(callback: HalPluginEventCallback?) {}

    companion object {
        val MAGNETIC_CARD_READER_CONTRACT = dev.duma.android.hal.interfaces.magneticCardReader.toInterfaceContract()
    }
}
