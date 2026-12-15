package dev.duma.android.hal.client.example

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.client.embedded.HalEmbeddedPlugins
import dev.duma.android.hal.client.provider.HalPluginSlot0
import dev.duma.android.hal.client.provider.HalPluginSlot1
import dev.duma.android.hal.client.provider.HalProviderDiagnostics
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The `pos` role as Robolectric sees it: [ExampleApplication] ran `FlavorProfile.install`, and the merged manifest
 * carries the hand-written provider slot.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EmbeddedAlphaTest {
    @Test
    fun alphaIsSharedAndReportsTheConfiguredBuildNumber() {
        val host = assertNotNull(HalEmbeddedPlugins.host, "FlavorProfile.install did not run in Application.onCreate")
        val entries = host.catalog.value.plugins.associateBy { it.pluginId }
        val alpha = assertNotNull(entries["demo.alpha"])
        assertTrue(alpha.shared)
        assertEquals(BuildConfig.ALPHA_VERSION_CODE, alpha.buildVersionCode)
        assertEquals(BuildConfig.ALPHA_VERSION_NAME, alpha.buildVersionName)
        // The interface definer is shared too (second slot), with the demo library's own build number.
        val definer = assertNotNull(entries["interface.demo"])
        assertTrue(definer.shared)
        assertEquals(listOf("demo"), definer.definedInterfaces)
    }

    @Test
    fun twoSlotsDeclareTheSharedPluginsWithMatchingBuildNumbers() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val entries = HalEmbeddedPlugins.host!!.catalog.value.plugins.associateBy { it.pluginId }
        // Android stores number-looking values as numbers, so compare their text (HAL reads them as text too).
        fun meta(slot: Class<*>) = ctx.packageManager
            .getServiceInfo(ComponentName(ctx, slot), PackageManager.GET_META_DATA).metaData
        val slot0 = meta(HalPluginSlot0::class.java)
        val slot1 = meta(HalPluginSlot1::class.java)
        assertEquals("demo.alpha", slot0.getString("plugin.id"))
        assertEquals("interface.demo", slot1.getString("plugin.id"))
        for ((slot, id) in listOf(slot0 to "demo.alpha", slot1 to "interface.demo")) {
            val entry = entries.getValue(id)
            assertEquals(entry.buildVersionCode.toString(), slot.get("plugin.build.versionCode").toString(), id)
            assertEquals(entry.buildVersionName, slot.get("plugin.build.versionName").toString(), id)
            assertEquals(entry.version.toString(), slot.get("plugin.version").toString(), id)
            assertEquals("app_embedded", slot.getString("plugin.source"))
        }
    }

    @Test
    fun manifestSlotMatchesTheRegisteredPlugin() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val report = HalProviderDiagnostics.check(ctx)
        assertTrue(report.isHealthy, report.problems.toString())
        assertEquals(emptyList(), report.sharedWithoutSlot)
    }
}
