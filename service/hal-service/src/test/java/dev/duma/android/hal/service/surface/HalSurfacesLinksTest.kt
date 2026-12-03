package dev.duma.android.hal.service.surface

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.service.ui.shell.MainActivity
import dev.duma.android.hal.service.ui.shell.ShortcutTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The intents behind every widget tap. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HalSurfacesLinksTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test fun `links route inside MainActivity with the target key`() {
        val i = HalSurfaces.deepLinkIntent(context, "access/requests")
        assertEquals(MainActivity::class.java.name, i.component!!.className)
        assertEquals("access/requests", i.getStringExtra(MainActivity.EXTRA_TARGET))
        assertTrue(i.flags and android.content.Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(i.flags and android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP != 0)
    }

    @Test fun `every target gets an intent PendingIntent matching tells apart`() {
        val keys = listOf(
            ShortcutTarget.OVERVIEW, ShortcutTarget.interfaceKey("printer"), ShortcutTarget.interfaceKey("light"),
            ShortcutTarget.HARDWARE_PLUGINS, ShortcutTarget.HARDWARE_PLUGINS_ISSUES, ShortcutTarget.ACCESS_REQUESTS,
            ShortcutTarget.ACCESS_TOKENS, "settings/device-setup#Overlay", "connections/server",
        )
        val intents = keys.map { HalSurfaces.deepLinkIntent(context, it) }
        for (a in intents.indices) for (b in a + 1 until intents.size) {
            assertFalse("${keys[a]} vs ${keys[b]}", intents[a].filterEquals(intents[b]))
        }
    }

    @Test fun `the same target gives the same intent`() {
        assertTrue(
            HalSurfaces.deepLinkIntent(context, "overview").filterEquals(HalSurfaces.deepLinkIntent(context, "overview")),
        )
    }

    @Test fun `the privacy switch defaults to on and is stored`() {
        assertTrue(HalSurfaces.showRequestsOnWidget(context))
        HalSurfaces.setShowRequestsOnWidget(context, false)
        assertFalse(HalSurfaces.showRequestsOnWidget(context))
        HalSurfaces.setShowRequestsOnWidget(context, true)
    }
}
