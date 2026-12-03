package dev.duma.android.hal.service.ui.settings

import dev.duma.android.hal.service.ui.diagnostics.DiagnosticsReport
import dev.duma.android.hal.service.ui.preview.PreviewHalState
import dev.duma.android.hal.service.ui.state.PluginFact
import dev.duma.android.hal.service.ui.state.PluginKind
import dev.duma.android.hal.service.ui.state.SetupRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsMapperTest {
    private val about = PreviewHalState.about

    @Test fun `rows show granted, missing and restricted`() {
        val ui = SettingsViewModel.map(PreviewHalState.restricted, about)
        assertEquals(SetupStatus.Granted, ui.notifications?.status)
        assertEquals(SetupStatus.Restricted, ui.overlay.status)
        assertEquals(SetupStatus.Missing, ui.keyboardFilter?.status)
    }

    @Test fun `the widget privacy switch is on by default and follows the stored value`() {
        assertTrue(SettingsViewModel.map(PreviewHalState.running, about).widgetShowRequests)
        assertFalse(SettingsViewModel.map(PreviewHalState.running, about, widgetShowRequests = false).widgetShowRequests)
    }

    @Test fun `the hub summarises how many rows still need granting`() {
        assertEquals(0, SettingsViewModel.map(PreviewHalState.allGood, about).missing)
        // Notifications granted, overlay restricted, keyboard filter off: restricted counts as not granted.
        assertEquals(2, SettingsViewModel.map(PreviewHalState.restricted, about).missing)
        assertEquals(3, SettingsViewModel.map(PreviewHalState.setupNeeded, about).missing)
    }

    @Test fun `the Developer group summary carries the saved server settings`() {
        val ui = SettingsViewModel.map(PreviewHalState.running, about, server = 9000 to true)
        assertEquals(9000, ui.serverPort)
        assertTrue(ui.serverNetwork)
        assertEquals(8400, SettingsViewModel.map(PreviewHalState.running, about).serverPort)
        assertFalse(SettingsViewModel.map(PreviewHalState.running, about).serverNetwork)
    }

    @Test fun `notifications row is hidden below Android 13`() {
        assertNull(SettingsViewModel.map(PreviewHalState.setupNeededNoNotifications, about).notifications)
    }

    @Test fun `keyboard filter row is hidden when no plugin declares rules`() {
        val s = PreviewHalState.running.copy(plugins = PreviewHalState.plugins.map { it.copy(usesKeyboardFilter = false) })
        assertNull(SettingsViewModel.map(s, about).keyboardFilter)
    }

    @Test fun `keyboard filter names the plugins that use it`() {
        assertEquals(listOf("MSR605X Card Reader/Writer", "Sunmi Card Reader"), SettingsViewModel.map(PreviewHalState.running, about).keyboardPlugins)
    }

    @Test fun `diagnostics report is an allowlist without tokens or keys`() {
        val s = PreviewHalState.running.copy(plugins = listOf(PluginFact("p", "Plugin", PluginKind.Active)))
        val json = DiagnosticsReport.build(s, about, PreviewHalState.deviceInfo)
        assertTrue(json.contains("\"tokens\""))
        assertTrue(json.contains("\"count\": 4"))
        assertFalse(json.contains("secret", ignoreCase = true))
        assertFalse(json.contains("deviceKey", ignoreCase = true))
    }

    @Test fun `adb command names the package`() {
        assertTrue(adbCommand(SetupRow.Overlay, "x.y").contains("appops set x.y SYSTEM_ALERT_WINDOW allow"))
        assertTrue(adbCommand(SetupRow.Notifications, "x.y").contains("pm grant x.y android.permission.POST_NOTIFICATIONS"))
        assertTrue(adbCommand(SetupRow.KeyboardFilter, "x.y").contains("HalKeyboardFilterService"))
    }
}
