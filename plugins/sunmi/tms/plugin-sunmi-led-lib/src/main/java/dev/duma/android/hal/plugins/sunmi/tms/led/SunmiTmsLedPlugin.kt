package dev.duma.android.hal.plugins.sunmi.tms.led

import android.content.Context
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.toPluginDescriptor
import dev.duma.android.hal.descriptor.*
import dev.duma.android.hal.interfaces.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.plugins.sunmi.tms.base.BaseTmsPlugin
import dev.duma.android.hal.plugins.sunmi.tms.led.handler.RgbLedHandler
import dev.duma.android.hal.plugins.sunmi.tms.led.handler.RgbLedHandlerHal
import dev.duma.android.hal.plugins.sunmi.tms.support.RgbLedSupport

/**
 * HAL plugin for the built-in RGB status light, currently only built into Sunmi CPad.
 * Its counterpart is the external light (`sunmi.statuslight`), a USB accessory for CPad and FLEX 3.
 *
 * Backed by the Sunmi Customer API (TMS) SDK's [com.sunmi.tmsmaster.aidl.devicemanager.IDeviceManager]
 * RGB LED methods (available from SDK 1.3.48). Currently compatible with CPad running Android 14.
 *
 * The built-in RGB LED is a fixed hardware attribute, so support is a static registration gate
 * ([isSupported]) rather than dynamic availability — a device either has the LED or it never will.
 */
class SunmiTmsLedPlugin(context: Context? = null) : BaseTmsPlugin(context) {

    override val pluginId = "sunmi.tms.led"
    override val version = 1

    private val rgbLedHandler by lazy { RgbLedHandler(tmsApi) }

    override fun isSupported(): Boolean = super.isSupported() && RgbLedSupport.hasBuiltinLedByProperty()

    override fun getCapabilities() = listOf("sunmi.tms.led")

    private val spec = RgbLedHandlerHal.contract
    private val router by lazy {
        val features = spec.bindings.single().features
        Registry(rgbLedHandler, RgbLedHandlerHal.routes.implement(light, RgbLedHandlerHal.aliases, features),
            { CommandResult.unsupportedMethod(it) }, { CommandResult.badRequest(it) }, ValidationMode.OBSERVE,
            { android.util.Log.w("HAL.LED", it.toString()) }, features = features)
    }

    override fun getDescriptor() = spec.toPluginDescriptor(getCapabilities())

    override suspend fun onExecute(method: String, params: String): CommandResult = guardedExecute {
        router.dispatch(method, Json.parseToJsonElement(params.ifBlank { "{}" }).jsonObject)
    }
}
