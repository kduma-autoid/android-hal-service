package dev.duma.android.hal.plugins.sunmi.tms.kiosk.handler

import com.sunmi.tms.api.TMSApi
import dev.duma.android.hal.contract.CommandResult
import org.json.JSONObject

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.JsonObject
import dev.duma.android.hal.plugins.sunmi.tms.kiosk.*

@HalHandler(SunmiTmsKioskPlugin::class)
internal class CertificateManagerHandler(private val api: TMSApi) {

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("certificate.updateCertificate", "Updates app signature verification cert. File must be in /sdcard/.", group = "Certificate", experimental = true, superRequired = true, input = CertificateUpdateCertificateInput::class)
    @HalExample("Example", "{\"certPath\":\"/sdcard/cert.crt\"}")
    suspend fun updateCertificate(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.certificateManager.updateCertificate(json.getString("certPath")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("certificate.getCertificateInfo", "Gets current certificate info as JSON", group = "Certificate", experimental = true, output = CertificateGetCertificateInfoOutput::class)
    @HalExample("Example", "{}", "{\"result\":\"{\\\"CertState\\\":1,\\\"Code\\\":0}\"}")
    suspend fun getCertificateInfo(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.certificateManager.certificateInfo).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("certificate.getTrustedFileCertChain", "Gets trusted certificate chain as JSON", group = "Certificate", experimental = true, output = CertificateGetTrustedFileCertChainOutput::class)
    @HalExample("Example", "{}", "{\"result\":\"{\\\"CertState\\\":1,\\\"Code\\\":0}\"}")
    suspend fun getTrustedFileCertChain(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.certificateManager.trustedFileCertChain).toString())
}
