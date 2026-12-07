package dev.duma.android.hal.service.ui.grant

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GrantLegacyTextTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun message(perms: List<String>?) = GrantLegacyText.message(
        context,
        GrantRequestMapper.map(GrantRequestInput("pos", "com.acme.pos", null, perms, deadlineMs = 1, appLabel = "Acme POS")),
    )

    @Test fun `whole interface does not repeat the interface name`() {
        val lines = message(listOf("printer", "barcodeScanner.read")).lines()
        assertEquals("  • Printer: All methods", lines.first { it.contains("Printer") })
        assertEquals("  • Barcode Scanner: barcodeScanner.read", lines.first { it.contains("Barcode") })
        assertFalse(lines.any { it.contains("Printer: All methods: Printer") })
    }

    @Config(qualifiers = "pl")
    @Test fun `polish whole interface`() {
        val line = message(listOf("printer")).lines().first { it.contains("Drukarka") }
        assertEquals("  • Drukarka: Wszystkie metody", line)
    }
}
