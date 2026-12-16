package dev.duma.android.hal.client.provider

import dev.duma.android.hal.contract.PluginBuildInfo
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Runs the fixture shared with the TS tooling (`clients/ts/packages/native-config/contract/provider-manifest.json`)
 * against [ProviderManifestGenerator]. The fixture is the contract: do not edit it to make this pass.
 */
class ProviderManifestContractTest {

    private val fixture = File(System.getProperty("hal.repoRoot"), "clients/ts/packages/native-config/contract/provider-manifest.json")

    private fun JsonObject.str(key: String) = this[key]?.takeIf { it.toString() != "null" }?.jsonPrimitive?.content

    @Test
    fun `generator matches every case of the shared fixture`() {
        assertTrue(fixture.isFile, "fixture not found: $fixture")
        val cases = Json.parseToJsonElement(fixture.readText()).jsonObject.getValue("cases").jsonArray
        assertTrue(cases.isNotEmpty())
        val failures = mutableListOf<String>()
        for (case in cases.map { it.jsonObject }) {
            val name = case.str("name")
            val indent = case.str("baseIndent") ?: "        "
            val plugins = case.getValue("plugins").jsonArray.map { it.jsonObject }.map { p ->
                ProviderPluginDeclaration(
                    pluginId = p.str("pluginId")!!,
                    label = p.str("label"),
                    version = p["version"]?.jsonPrimitive?.int ?: 0,
                    build = p["build"]?.jsonObject?.let { b ->
                        PluginBuildInfo(b.getValue("versionCode").jsonPrimitive.long, b.str("versionName"))
                    },
                )
            }
            val expectedXml = case.str("expectedXml")
            val expectedError = case.str("expectedError")
            try {
                if (expectedError != null) {
                    val e = assertFailsWith<IllegalArgumentException> { ProviderManifestGenerator.generate(plugins, indent) }
                    if (expectedError !in (e.message ?: "")) failures += "[$name] error '${e.message}' lacks '$expectedError'"
                } else {
                    assertEquals(expectedXml, ProviderManifestGenerator.generate(plugins, indent), "[$name]")
                }
            } catch (e: Throwable) {
                failures += "[$name] ${e.message}"
            }
        }
        assertTrue(failures.isEmpty(), failures.joinToString("\n\n"))
    }
}
