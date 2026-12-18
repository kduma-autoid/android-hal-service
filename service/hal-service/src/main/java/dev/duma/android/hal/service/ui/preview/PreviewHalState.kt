package dev.duma.android.hal.service.ui.preview

import dev.duma.android.hal.service.ui.diagnostics.DeviceInfo
import dev.duma.android.hal.service.ui.settings.AboutInfo
import dev.duma.android.hal.service.ui.state.DeviceSetup
import dev.duma.android.hal.service.ui.state.HalSnapshot
import dev.duma.android.hal.service.ui.state.InterfaceFact
import dev.duma.android.hal.service.ui.state.LastStop
import dev.duma.android.hal.service.ui.state.PluginFact
import dev.duma.android.hal.service.ui.state.PluginKind
import dev.duma.android.hal.service.ui.state.ServiceState
import dev.duma.android.hal.service.ui.state.SetupRow
import dev.duma.android.hal.service.ui.state.StopReason

/** Fake [HalSnapshot]s for previews, screenshot tests and unit tests (same terminal as PreviewData: 17 plugins, 6 interfaces). */
object PreviewHalState {
    /** 2026-11-30 08:52 UTC. */
    const val STOPPED_AT = 1_796_028_720_000L

    /** 2026-11-30 09:15 UTC, the fixed "now" of previews. */
    const val NOW = 1_796_030_100_000L

    val about = AboutInfo("0.0.13 (16)", "generic", development = true)
    val deviceInfo = DeviceInfo("14", 34, "sdk_gphone64")

    private fun plugin(id: String, name: String, kind: PluginKind = PluginKind.Active, keyboard: Boolean = false) =
        PluginFact(id, name, kind, keyboard)

    val plugins = listOf(
        plugin("msr605x", "MSR605X Card Reader/Writer", keyboard = true),
        plugin("sunmi.card", "Sunmi Card Reader", keyboard = true),
        plugin("sunmi.printer", "Sunmi Printer"),
        plugin("sunmi.scanner", "Sunmi Scanner"),
        plugin("dymo", "Dymo M10 Postal Scale"),
        plugin("sunmi.nfc", "Sunmi NFC"),
        plugin("sunmi.lcd", "Sunmi LCD"),
        plugin("sunmi.led", "Sunmi LED"),
        plugin("sunmi.drawer", "Sunmi Cash Drawer"),
        plugin("sunmi.device", "Sunmi Device"),
        plugin("sunmi.screen", "Sunmi Screen"),
        plugin("demo.alpha", "[Demo] Alpha (uppercase)", PluginKind.Experimental),
        plugin("demo.beta", "[Demo] Beta", PluginKind.ExperimentalOff),
        plugin("sunmi.light", "Sunmi Status Light", PluginKind.NotConnected),
        plugin("sunmi.rfid", "Sunmi RFID", PluginKind.NotConnected),
        plugin("sunmi.camera", "Sunmi Camera Scanner", PluginKind.NotSupported),
        plugin("sunmi.kiosk", "Sunmi Kiosk", PluginKind.NotSupported),
    )

    val interfaces = listOf(
        // Not plugged in: a neutral state, never a warning.
        InterfaceFact("light", "Light", total = 1, ready = 0, brokenProviderName = "Sunmi Status Light"),
        InterfaceFact("barcodeScanner", "Barcode Scanner", 1, 1, "Sunmi Scanner"),
        InterfaceFact("demo", "Demo", 2, 2, "[Demo] Alpha (uppercase)"),
        InterfaceFact("magneticCardReader", "Magnetic Card Reader", 2, 2, "MSR605X Card Reader/Writer"),
        InterfaceFact("printer", "Printer", 5, 3, "Sunmi Printer"),
        InterfaceFact("scale", "Scale", 1, 1, "Dymo M10 Postal Scale"),
    )

    private val grantedDevice = DeviceSetup(setupReady = true, notificationsGranted = true, overlayGranted = true, keyboardFilterEnabled = false)

    /** The V2A-01 state: running, keyboard filter off, Light not plugged in. */
    val running = HalSnapshot(
        service = ServiceState.Running,
        device = grantedDevice,
        plugins = plugins,
        interfaces = interfaces,
        tokenCount = 4,
        fullAccessTokenCount = 1,
        transportsOn = 6,
        transportsTotal = 7,
        broadcastOn = false,
    )

    /** Everything on, every interface served. */
    val allGood = running.copy(
        device = grantedDevice.copy(keyboardFilterEnabled = true),
    )

    /** Round 9 problems: the only ready printer provider is switched off, and a plugin app failed to connect. */
    val problems = allGood.copy(
        interfaces = interfaces.map { if (it.id == "printer") it.copy(total = 1, ready = 0, switchedOff = 1, switchedOffProviderName = "Sunmi Printer") else it },
        bundleAppProblems = 1,
    )

    val stopped = running.copy(service = ServiceState.Stopped, plugins = emptyList(), interfaces = emptyList(), tokenCount = 0, fullAccessTokenCount = 0, transportsOn = 0, transportsTotal = 0, broadcastOn = null)
    val starting = stopped.copy(service = ServiceState.Starting)
    val failed = stopped.copy(service = ServiceState.Failed)

    /** The user pressed Stop: the hero says "Stopped by you today at ...". */
    val stoppedByUser = stopped.copy(lastStop = LastStop(StopReason.User, STOPPED_AT))

    /** Improvement #2 (UI only until the backend records exit reasons). */
    val stoppedUnexpectedly = stopped.copy(
        lastStop = LastStop(StopReason.Error, STOPPED_AT, "Address already in use: 127.0.0.1:8400"),
    )

    val lan = running.copy(host = "0.0.0.0", lanAddresses = listOf("192.168.1.42"))

    /** Fresh install: nothing granted. */
    val setupNeeded = running.copy(device = DeviceSetup(setupReady = true))

    /** Android 12: no notification permission to grant. */
    val setupNeededNoNotifications = running.copy(device = DeviceSetup(setupReady = true, notificationsRequired = false, notificationsGranted = true))

    /** I-04: the overlay setting can't be opened on this device. */
    val restricted = running.copy(
        device = grantedDevice.copy(overlayGranted = false, restricted = setOf(SetupRow.Overlay)),
    )
}
