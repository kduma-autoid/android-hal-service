package dev.duma.android.hal.plugins.sunmi.docker

import dev.duma.android.hal.contract.toPluginDescriptor
import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import com.sunmi.docker.IDockerController
import dev.duma.android.hal.contract.BaseHalPlugin
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.stripExperimental
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * HAL plugin wrapping the Sunmi DockerManager/IDockerController SDK.
 * Controls reverse power on the SUNMI CPad docking station.
 * Binds directly to the Docker controller service via AIDL.
 *
 * @param context Android Context needed to bind Docker controller service.
 */
@HalPluginSpec("sunmi.docker", "Sunmi: Docker Service", "Controls reverse power on the Sunmi CPad docking station.", devices = ["sunmi"], experimental = true)
class SunmiDockerPlugin(
    private val context: Context? = null
) : BaseHalPlugin() {

    override val pluginId = "sunmi.docker"
    override val version = 1

    private var callback: HalPluginEventCallback? = null
    private val mutex = Mutex()
    private var dockerController: IDockerController? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            dockerController = service?.let { IDockerController.Stub.asInterface(it) }
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            dockerController = null
        }
    }

    override fun isSupported(): Boolean {
        val ctx = context ?: return false
        val intent = Intent("com.sunmi.docker.service")
        return ctx.packageManager.resolveService(intent, 0) != null
    }

    override fun getCapabilities(): List<String> = listOf("sunmi.docker")

    override fun initialize(pluginContext: PluginContext) {
        this.context?.let { ctx ->
            try {
                val intent = Intent().apply {
                    component = ComponentName(
                        "com.sunmi.dockercontroller",
                        "com.sunmi.dockercontroller.DockerControllerService"
                    )
                }
                ctx.bindService(intent, connection, Context.BIND_AUTO_CREATE)
            } catch (_: Exception) { }
        }
    }

    override fun getDescriptor() = SunmiDockerPluginHal.contract.toPluginDescriptor(getCapabilities()).let {
        if (BuildConfig.WITH_EXPERIMENTAL) it else it.stripExperimental()
    }

    private val registry by lazy {
        val routes = SunmiDockerPluginHal.routes
        Registry(this, routes, { CommandResult.unsupportedMethod(it) }, { CommandResult.badRequest(it) },
            mode = ValidationMode.OBSERVE, development = BuildConfig.WITH_EXPERIMENTAL,
            report = { java.util.logging.Logger.getLogger(pluginId).warning(it.toString()) })
    }

    override suspend fun onExecute(method: String, params: String): CommandResult {
        val input = try {
            Json.parseToJsonElement(params.ifBlank { "{}" }).jsonObject
        } catch (_: IllegalArgumentException) {
            return CommandResult.badRequest("Invalid JSON params")
        }
        return registry.dispatch(method, input)
    }

    private suspend fun guarded(block: suspend () -> CommandResult): CommandResult = mutex.withLock {
        try {
            block()
        } catch (e: Exception) {
            CommandResult.internalError(e.message ?: "Unknown SDK error")
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalCommand("enableReversePower", "Enable reverse power (power from tablet to dock).", experimental = true, superRequired = true)
    @HalExample("Example", "{}")
    internal suspend fun handleEnableReversePower(): CommandResult = guarded {
        val controller = dockerController
            ?: return@guarded CommandResult.unavailable("Docker controller not connected")
        controller.enableReversePower()
        CommandResult.Success()
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalCommand("disableReversePower", "Disable reverse power.", experimental = true, superRequired = true)
    @HalExample("Example", "{}")
    internal suspend fun handleDisableReversePower(): CommandResult = guarded {
        val controller = dockerController
            ?: return@guarded CommandResult.unavailable("Docker controller not connected")
        controller.disableReversePower()
        CommandResult.Success()
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalCommand("isReversePowerEnabled", "Check if reverse power is currently enabled.", experimental = true, output = IsReversePowerEnabledOutput::class)
    @HalExample("Example", "{}", "{\"enabled\":true}")
    internal suspend fun handleIsReversePowerEnabled(): CommandResult = guarded {
        val controller = dockerController
            ?: return@guarded CommandResult.unavailable("Docker controller not connected")
        CommandResult.Success("""{"enabled":${controller.isReversePowerEnabled}}""")
    }


    override fun setEventCallback(callback: HalPluginEventCallback?) {
        this.callback = callback
    }

}
