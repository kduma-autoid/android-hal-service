package dev.duma.android.hal.plugins.generic

import dev.duma.android.hal.contract.toInterfaceContract
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.InterfaceContract
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor

/**
 * Definer for the `scale` interface — the unified weighing scale surface (first provider: `dymo.m10`).
 *
 * A **reading** is `{grams, value, unit, status, stable}`:
 * - `grams` — the weight in grams whatever unit the scale is set to, negative below zero (the field
 *   clients should use);
 * - `value` + `unit` (`"g"` / `"oz"`) — the weight exactly as the scale displays it;
 * - `status` — the state the scale itself reports: `zero`, `inMotion`, `stable`, `underZero`,
 *   `overWeight`, `fault`, `needCalibration`, `needZeroing` or `unknown`. Informational only.
 *   `scale.onStatus` can also report `offline` (the provider lost the scale's readings; there is no
 *   reading until they resume);
 * - `stable` — computed by the provider: the weight has settled (not changed for a short while) and
 *   the scale reports no error. Use this rather than `status`, which some scales (the M10) report as
 *   `stable` nearly all the time.
 *
 * This plugin only *registers* the contract (no hardware, no capabilities).
 */
class ScaleInterface : HalPlugin {

    override val pluginId = "interface.scale"
    override val version = 1

    override fun isSupported(): Boolean = true

    override fun getCapabilities(): List<String> = emptyList()

    override fun getDescriptor(): PluginDescriptor = PluginDescriptor(
        pluginId = pluginId,
        name = "[Interface] Scale",
        version = version,
        capabilities = emptyList(),
        groups = emptyList(),
        definesInterfaces = listOf(SCALE_CONTRACT)
    )

    override fun initialize(pluginContext: PluginContext) {}

    // Never routed here — interface methods run on the resolved provider plugin.
    override suspend fun execute(method: String, params: String): CommandResult =
        CommandResult.unsupportedMethod(method)

    override fun setEventCallback(callback: HalPluginEventCallback?) {}

    companion object {
        val SCALE_CONTRACT = dev.duma.android.hal.interfaces.scale.toInterfaceContract()
    }
}
