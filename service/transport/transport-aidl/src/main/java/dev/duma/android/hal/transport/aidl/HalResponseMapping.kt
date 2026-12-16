package dev.duma.android.hal.transport.aidl

import dev.duma.android.hal.client.contract.HalResponse
import dev.duma.android.hal.contract.CommandResult
import java.io.IOException

/**
 * Maps a handler result to the wire response: `errorType` is the [CommandResult.ErrorType] name,
 * `provider` the plugin that handled an interface method, `sourceId` the implementation that served the call. The body is streamed automatically when large.
 *
 * @throws IOException when a streamed body cannot be started (writer pool saturated).
 */
@Throws(IOException::class)
internal fun CommandResult.toHalResponse(): HalResponse = when (this) {
    is CommandResult.Success -> HalResponse.success(body, provider, sourceId)
    is CommandResult.Failure -> HalResponse.failure(code, message, type.name)
}
