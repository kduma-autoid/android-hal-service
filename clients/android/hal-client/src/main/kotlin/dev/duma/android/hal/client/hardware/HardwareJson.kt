package dev.duma.android.hal.client.hardware

import dev.duma.android.hal.client.core.HalException
import kotlinx.serialization.json.Json
import java.util.function.Consumer

internal val hardwareJson = Json { ignoreUnknownKeys = true; explicitNulls = false }

internal inline fun <reified T> decodeHardware(body: String?): T {
    try {
        return hardwareJson.decodeFromString(requireNotNull(body) { "Missing HAL response" })
    } catch (failure: IllegalArgumentException) {
        throw HalException("invalid_response", "Unexpected response body. The operation may already have completed.", failure)
    }
}

internal inline fun <reified T> deliverHardware(body: String?, success: Consumer<T>, error: Consumer<HalException>) {
    val decoded = try { decodeHardware<T>(body) } catch (failure: HalException) {
        error.accept(failure)
        return
    }
    success.accept(decoded)
}
