package dev.duma.android.hal.service.ui.permissions

import dev.duma.android.hal.contract.PermissionState
import dev.duma.android.hal.contract.UnavailableReason
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.permissions.PermissionRow
import dev.duma.android.hal.service.surface.WidgetMapper
import dev.duma.android.hal.service.ui.hardware.PluginGroup
import dev.duma.android.hal.service.ui.hardware.PluginStatus
import dev.duma.android.hal.service.ui.hardware.accessStatus
import dev.duma.android.hal.service.ui.hardware.group
import dev.duma.android.hal.service.ui.hardware.severity
import dev.duma.android.hal.service.ui.overview.AttentionKind
import dev.duma.android.hal.service.ui.overview.OverviewMapper
import dev.duma.android.hal.service.ui.preview.PreviewHalState
import dev.duma.android.hal.service.ui.settings.SettingsUiState
import dev.duma.android.hal.service.ui.settings.SettingsViewModel
import dev.duma.android.hal.service.ui.settings.SetupProgress
import dev.duma.android.hal.service.ui.settings.SetupStatus
import dev.duma.android.hal.service.ui.settings.requestKey
import dev.duma.android.hal.service.ui.shell.ShortcutTarget
import dev.duma.android.hal.service.ui.state.PluginFact
import dev.duma.android.hal.service.ui.state.PluginKind
import dev.duma.android.hal.service.ui.state.SetupRow
import dev.duma.android.hal.service.ui.state.Severity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionsUiTest {
    private val usb = PermissionRow(
        "hal:usb:1", "hal", "HAL", "usb", "Scanner", setOf("scanner"), listOf("Scanner"), "usb",
        required = true, state = PermissionState.Missing, settingsOnly = false,
    )
    private val camera = usb.copy(
        key = "hal:camera", permission = "android.permission.CAMERA", label = "Camera", purpose = "camera_scan",
        pluginIds = setOf("ml", "zx"), plugins = listOf("ML", "ZX"),
    )
    private val good = PreviewHalState.allGood

    @Test fun `USB devices stay distinct and package permissions group by owner even for identical labels`() {
        val other = camera.copy(key = "bundle:camera", owner = "bundle")
        val second = usb.copy(key = "hal:usb:2")
        assertEquals(
            listOf(listOf(camera), listOf(usb, second), listOf(other)),
            permissionGroups(listOf(other, usb, camera, second), "hal"),
        )
    }

    @Test fun `settings and onboarding keep pending and queued rows visible and exclude grants from missing`() {
        val rows = listOf(
            usb.copy(state = PermissionState.Pending), usb.copy(key = "2", state = PermissionState.Queued),
            usb.copy(key = "3", state = PermissionState.Granted), usb.copy(key = "4", state = PermissionState.NotApplicable),
        )
        val ui = SettingsViewModel.map(good.copy(device = good.device.copy(permissions = rows)), PreviewHalState.about)
        assertEquals(rows, ui.permissions)
        assertEquals(2, ui.missing)
        assertEquals(rows, ui.visiblePermissions(false))
        assertEquals(rows.take(2), ui.visiblePermissions(true))
        assertTrue(ui.visibleSetupRows(true).isEmpty())
        assertEquals(ui.rows, ui.visibleSetupRows(false))
        assertEquals(SetupProgress.RequiredMissing, ui.setupProgress)
    }

    @Test fun `only required failures enter the problem group and driver errors survive missing permission rows`() {
        fun status(state: PermissionState, required: Boolean = true) =
            accessStatus("scanner", listOf(usb.copy(state = state, required = required)), UnavailableReason.None)
        assertEquals(Severity.State, status(PermissionState.Queued)?.severity)
        assertEquals(PluginStatus.PermissionPending, status(PermissionState.Pending))
        assertEquals(PluginGroup.Problem, status(PermissionState.Denied)?.group)
        assertEquals(PluginStatus.PermissionTimedOut, status(PermissionState.TimedOut))
        assertNull(status(PermissionState.Denied, required = false))
        assertNull(status(PermissionState.Granted))
        assertNull(accessStatus("scanner", emptyList(), UnavailableReason.DeviceNotAttached))
        assertEquals(PluginStatus.DriverError, accessStatus("scanner", emptyList(), UnavailableReason.DriverError))
    }

    @Test fun `one refusal blocking two plugins gets one attention row with a working widget target`() {
        val snapshot = good.copy(
            device = good.device.copy(permissions = listOf(camera.copy(state = PermissionState.Denied))),
            plugins = listOf(PluginFact("ml", "ML", PluginKind.PermissionProblem), PluginFact("zx", "ZX", PluginKind.PermissionProblem)),
        )
        assertEquals(AttentionKind.PermissionDenied, OverviewMapper.attention(snapshot).single().kind)
        val data = WidgetMapper.map(snapshot, emptyList(), false)
        assertEquals(2, data.pluginIssues)
        assertEquals(ShortcutTarget.SETTINGS_DEVICE_SETUP, data.attention.single().target)
    }

    @Test fun `waiting and optional denials stay neutral while timeouts and driver errors need attention`() {
        fun attention(state: PermissionState, required: Boolean) =
            OverviewMapper.attention(good.copy(device = good.device.copy(permissions = listOf(usb.copy(state = state, required = required)))))
        assertTrue(attention(PermissionState.Queued, true).isEmpty())
        assertTrue(attention(PermissionState.Pending, true).isEmpty())
        assertTrue(attention(PermissionState.Denied, false).isEmpty())
        assertEquals(AttentionKind.PermissionTimedOut, attention(PermissionState.TimedOut, true).single().kind)
        val failed = good.copy(plugins = listOf(PluginFact("scanner", "Scanner", PluginKind.DriverError)))
        assertEquals("hardware/plugin/scanner", WidgetMapper.map(failed, emptyList(), true).attention.single().target)
    }

    @Test fun `first camera use offers a dialog and permanent refusal offers system settings only`() {
        val row = camera.copy(required = false)
        val initial = SettingsViewModel.map(good.copy(device = good.device.copy(permissions = listOf(row))), PreviewHalState.about)
        assertEquals(R.string.settings_action_allow, permissionAction(initial.permissions.single().state))
        assertNull(accessStatus("ml", initial.permissions, UnavailableReason.None))
        assertEquals(R.string.permission_retry, permissionAction(PermissionState.Denied))
        assertEquals(R.string.permission_settings, permissionAction(PermissionState.SettingsRequired))
        assertEquals(R.string.permission_settings, permissionAction(PermissionState.Missing, settingsOnly = true))
    }

    @Test fun `queued retries supersede stale USB refusal`() {
        val queued = usb.copy(state = PermissionState.Queued)
        val current = good.copy(device = good.device.copy(permissions = listOf(queued)))
        val ui = SettingsViewModel.map(current, PreviewHalState.about)
        assertEquals(PluginStatus.PermissionPending, accessStatus("scanner", ui.permissions, UnavailableReason.UsbPermissionDenied))
        assertEquals(PluginStatus.PermissionMissing, accessStatus("scanner", listOf(usb), UnavailableReason.UsbPermissionPending))
    }

    @Test fun `only granted or inapplicable rows count as complete`() {
        val ui = SettingsViewModel.map(good, PreviewHalState.about)
        for (state in PermissionState.entries) {
            val complete = state == PermissionState.Granted || state == PermissionState.NotApplicable
            val required = ui.copy(permissions = listOf(usb.copy(state = state)))
            val optional = ui.copy(permissions = listOf(camera.copy(state = state, required = false)))
            assertEquals(state.name, if (complete) SetupProgress.Complete else SetupProgress.RequiredMissing, required.setupProgress)
            assertEquals(state.name, if (complete) SetupProgress.Complete else SetupProgress.OptionalMissing, optional.setupProgress)
        }
    }

    @Test fun `required grants take priority over optional rows and hidden rows never block setup`() {
        val ui = SettingsViewModel.map(PreviewHalState.running, PreviewHalState.about)
        assertEquals(SetupProgress.Preparing, SettingsUiState().setupProgress)
        assertEquals(SetupProgress.OptionalMissing, ui.setupProgress) // Keyboard filter is off.
        assertEquals(SetupProgress.RequiredMissing, ui.copy(permissions = listOf(usb)).setupProgress)
        assertEquals(SetupProgress.RequiredMissing, ui.copy(overlay = ui.overlay.copy(status = SetupStatus.Restricted)).setupProgress)
        val missing = ui.copy(notifications = ui.notifications!!.copy(status = SetupStatus.Missing))
        assertEquals(SetupProgress.RequiredMissing, missing.copy(notificationState = PermissionState.Queued).setupProgress)
        assertEquals(SetupProgress.RequiredMissing, missing.copy(notificationState = PermissionState.Denied).setupProgress)
        assertEquals(SetupProgress.Complete, missing.copy(notifications = null, keyboardFilter = null).setupProgress)
    }

    @Test fun `empty and optional only inventories cannot finish until discovery is ready`() {
        val empty = SettingsViewModel.map(good.copy(device = good.device.copy(setupReady = false)), PreviewHalState.about)
        val optional = empty.copy(permissions = listOf(camera.copy(required = false)))
        assertEquals(SetupProgress.Preparing, empty.setupProgress)
        assertEquals(SetupProgress.Preparing, optional.setupProgress)
        assertEquals(SetupProgress.Complete, empty.copy(setupReady = true).setupProgress)
        assertEquals(SetupProgress.OptionalMissing, optional.copy(setupReady = true).setupProgress)
        assertEquals(SetupProgress.RequiredMissing, optional.copy(setupReady = true, permissions = listOf(usb)).setupProgress)
    }

    @Test fun `built in requests expose independent queue states and use the matching key when skipped`() {
        val source = PreviewHalState.setupNeeded
        val snapshot = source.copy(device = source.device.copy(
            notificationState = PermissionState.Denied,
            overlayState = PermissionState.Queued,
            keyboardState = PermissionState.Pending,
            restricted = setOf(SetupRow.Overlay),
        ))
        val ui = SettingsViewModel.map(snapshot, PreviewHalState.about)
        assertEquals(PermissionState.Denied, ui.permissionState(ui.notifications!!))
        assertEquals(PermissionState.Queued, ui.permissionState(ui.overlay))
        assertEquals(PermissionState.Pending, ui.permissionState(ui.keyboardFilter!!))
        assertEquals("android.permission.POST_NOTIFICATIONS", SetupRow.Notifications.requestKey)
        assertEquals("android.permission.SYSTEM_ALERT_WINDOW", SetupRow.Overlay.requestKey)
        assertEquals("keyboard", SetupRow.KeyboardFilter.requestKey)
        assertEquals(listOf(AttentionKind.NotificationsOff), OverviewMapper.attention(snapshot).map { it.kind })
        assertEquals(SetupProgress.RequiredMissing, ui.setupProgress)
    }

    @Test fun `an in flight action takes precedence over a stale grant until the queue has finished`() {
        val ui = SettingsViewModel.map(good, PreviewHalState.about)
        val queued = ui.copy(overlayState = PermissionState.Pending, keyboardState = PermissionState.Queued)
        assertEquals(listOf(SetupRow.Overlay, SetupRow.KeyboardFilter), queued.visibleSetupRows(true).map { it.row })
        assertEquals(SetupProgress.RequiredMissing, queued.setupProgress)
        assertEquals(SetupProgress.OptionalMissing, queued.copy(overlayState = PermissionState.Granted).setupProgress)
        assertEquals(SetupProgress.Complete, ui.setupProgress)
    }
}
