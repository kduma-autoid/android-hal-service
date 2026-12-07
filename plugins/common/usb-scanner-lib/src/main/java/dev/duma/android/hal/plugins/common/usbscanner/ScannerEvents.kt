package dev.duma.android.hal.plugins.common.usbscanner

import android.util.Base64
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.MethodDescriptor
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** What scanner plugins share in their events, errors and descriptors. */
object ScannerEvents {
    /**
     * The body of `barcodeScanner.onScan` for the code in [raw] from [start] to [end]: `data` as UTF-8, `rawData`
     * the exact bytes in Base64; [format] null is `UNKNOWN`, [aimId] null leaves it out.
     */
    fun barcode(raw: ByteArray, start: Int, end: Int, format: String?, aimId: String?): JsonObject = buildJsonObject {
        put("data", String(raw, start, end - start, Charsets.UTF_8))
        put("format", format ?: "UNKNOWN")
        put("rawData", Base64.encodeToString(raw, start, end - start, Base64.NO_WRAP))
        if (aimId != null) put("aimId", aimId)
    }

    /** A driver error by its [code], typed so a client can tell a timeout or a busy scanner from a bug. */
    fun failure(code: String, message: String?): CommandResult.Failure {
        val type = when (code) {
            "command_timeout" -> CommandResult.ErrorType.TIMEOUT
            "busy", "invalid_state", "unavailable", "device_disconnected", "permission_denied", "not_connected",
            "closing", "desynchronized" -> CommandResult.ErrorType.UNAVAILABLE
            "invalid_parameter" -> CommandResult.ErrorType.BAD_REQUEST
            else -> CommandResult.ErrorType.INTERNAL
        }
        return CommandResult.Failure(code, message ?: "Scanner error", type)
    }

    /** `pluginId.name`; a [diagnostic] method is experimental and needs super access. */
    fun method(
        pluginId: String,
        name: String,
        description: String,
        params: String = "{}",
        output: String = "{}",
        diagnostic: Boolean = false,
    ) = MethodDescriptor("$pluginId.$name", description, pluginId, superRequired = diagnostic, experimental = diagnostic,
        exampleParameters = params, exampleOutput = output)
}
