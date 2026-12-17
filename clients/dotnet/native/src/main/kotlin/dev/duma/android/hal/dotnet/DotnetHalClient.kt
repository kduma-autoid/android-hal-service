package dev.duma.android.hal.dotnet

import android.content.Context
import dev.duma.android.hal.client.Cancellable
import dev.duma.android.hal.client.HalClient
import dev.duma.android.hal.client.Subscription
import dev.duma.android.hal.client.core.CommandFailedException
import dev.duma.android.hal.client.core.HalException
import dev.duma.android.hal.client.core.HalResult
import dev.duma.android.hal.client.core.TokenInfo
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import java.util.function.Consumer

/** A command completes once. A listener can report multiple values before a terminal error. */
interface DotnetCallback {
    fun onSuccess(json: String)
    fun onError(code: String, message: String, errorType: String?)
}

/** Cancels a command or removes a listener. Safe to call more than once. */
fun interface DotnetHandle {
    fun cancel()
}

/**
 * Small Java surface for .NET for Android. The SDK owns routing, AIDL, auth, callback dispatch
 * (Android main thread), cancellation and disposal. No Kotlin SDK types cross the binding.
 */
class DotnetHalClient(context: Context, optionsJson: String) {
    private val client = parseOptions(optionsJson).configure(HalClient.builder(context)).build()

    fun connect(callback: DotnetCallback): DotnetHandle =
        client.connectAsync({ callback.onSuccess("null") }, callback::fail).handle()

    fun requestToken(permissionsJson: String?, callback: DotnetCallback): DotnetHandle {
        val success = Consumer<TokenInfo> { callback.onSuccess(it.json()) }
        return if (permissionsJson == null) {
            client.requestTokenAsync(success, callback::fail)
        } else {
            client.requestTokenAsync(Json.decodeFromString<List<String>>(permissionsJson), success, callback::fail)
        }.handle()
    }

    fun authenticate(token: String, callback: DotnetCallback): DotnetHandle =
        client.authenticateAsync(token, { callback.onSuccess("null") }, callback::fail).handle()

    fun clearToken() = client.clearToken()

    fun execute(method: String, paramsJson: String?, callback: DotnetCallback): DotnetHandle {
        val success = Consumer<HalResult> { callback.onSuccess(it.json()) }
        // The raw execute path would bypass the merged catalog and its offline fallback.
        return when (method) {
            "system.describe" -> client.getDescribeAsync(paramsJson, success, callback::fail)
            "system.status" -> client.getStatusAsync(success, callback::fail)
            else -> client.executeAsync(method, paramsJson, success, callback::fail)
        }.handle()
    }

    fun subscribe(pattern: String, callback: DotnetCallback): DotnetHandle =
        client.on(pattern, { callback.onSuccess(it.json()) }, callback::fail).handle()

    fun observeConnection(callback: DotnetCallback): DotnetHandle =
        client.addConnectionStateListener { callback.state(it) }.handle()

    fun observeAuth(callback: DotnetCallback): DotnetHandle =
        client.addAuthStateListener { callback.state(it) }.handle()

    fun observeProviders(callback: DotnetCallback): DotnetHandle =
        client.addProviderChangeListener { callback.state(it.reason) }.handle()

    fun disconnect() = client.disconnect()

    fun close() = client.close()
}

private fun Cancellable.handle() = DotnetHandle { cancel() }
private fun Subscription.handle() = DotnetHandle { close() }
private fun DotnetCallback.state(value: Enum<*>) = onSuccess(JsonPrimitive(value.name).toString())
private fun DotnetCallback.fail(error: HalException) =
    onError(error.code, error.message ?: error.code, (error as? CommandFailedException)?.errorType)
