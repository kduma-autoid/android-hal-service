package dev.duma.android.hal.plugins.mlkit.scanner.camera

import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.allMethods
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Exercise the real Android library on a host JVM without camera, Context or plugin initialization. */
class DescriptorExportTest {
    @Test fun export() {
        val descriptor = MlKitCameraScannerPlugin().getDescriptor()
        val payload = Json.encodeToString(PluginDescriptor.serializer(), descriptor)
        assertEquals(descriptor, Json.decodeFromString<PluginDescriptor>(payload))
        assertTrue(descriptor.allMethods.any { it.name == "mlkit.scanner.camera.trigger" })
        val file = File(checkNotNull(System.getProperty("hal.baseline.file")))
        file.parentFile?.mkdirs()
        file.writeText(payload)
    }
}
