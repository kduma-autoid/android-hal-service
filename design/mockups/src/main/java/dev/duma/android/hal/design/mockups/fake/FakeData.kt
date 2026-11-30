package dev.duma.android.hal.design.mockups.fake

/** Spec 10.1 fake data. Clock: 2026-11-30 09:15. Variant genericDevelopment, version 0.0.13 (16). */
object FakeData {
    const val VERSION = "0.0.13 (16)"
    const val LOCAL_ADDRESS = "127.0.0.1:8400"
    const val WS_URL = "ws://127.0.0.1:8400/ws"
    const val HTTP_URL = "http://127.0.0.1:8400/api"
    val LAN_ADDRESS = "169.254.0.2"
    const val DEVICE_KEY = "qJ4Gj521kPUgXJy6BPkMQbNGgPIG5sF8aHIq-DD7Nhc"

    val httpEndpoints = listOf(
        Triple("POST", "/api/token", "Get an access token"),
        Triple("POST", "/api/execute", "Call a hardware method"),
        Triple("GET", "/api/health", "Check that the service is running"),
        Triple("GET", "/api/status", "Service and plugin status"),
        Triple("GET", "/api/describe", "Describe plugins and interfaces"),
    )

    private const val B = "dev.duma.android.hal.bundle."


    // SS2222 descriptor data is taken from the real SunmiSs2222ScannerPlugin.descriptor() / getSettings().
    private const val SS = "sunmi.scanner.ss2222"
    private fun ssMethod(name: String, desc: String, group: String, params: String = "{}", result: String = "{}", diag: Boolean = false) =
        MethodDoc("$SS.$name", desc, SS, params, result, group, isSuper = diag, experimental = diag)

    val ss2222Methods = listOf(
        ssMethod("trigger", "Wait for one barcode until decoded or stopped.", "Scanning", result = """{"status":"scanning"}"""),
        ssMethod("stop", "Stop scanning; already idle is a successful no-op.", "Scanning"),
        ssMethod("startContinuous", "Read successive barcodes until stop.", "Scanning", result = """{"status":"scanning"}"""),
        ssMethod(
            "getStatus",
            "Session state, keyboard filter setting (enabled does not prove effective filtering) and whether continuous reading is on.",
            "Scanning",
            result = """{"state":"SCANNING","available":true,"keyboardFilterEnabled":false,"continuous":true,"usbMode":"data"}""",
        ),
        ssMethod(
            "getDeviceInfo", "Read SS2222 product, hardware and firmware information.", "Scanning",
            result = """{"model":"SS2222","hardwareVersion":"V3.0.A","firmwareVersion":"2.4.94"}""",
        ),
        ssMethod(
            "getConfig", "Read supported symbology switches, good-read beep and volume.", "Configuration",
            result = """{"symbologies":{"EAN13":true},"goodReadBeep":true,"beepVolume":"high"}""",
        ),
        ssMethod(
            "setConfig", "Apply temporary settings while idle; verify and roll back on failure.", "Configuration",
            params = """{"symbologies":{"DATA_MATRIX":true},"goodReadBeep":false,"beepVolume":"medium"}""",
        ),
        ssMethod("beep", "Play the scanner's OK or error sound (muted when volume is mute).", "Configuration", params = """{"kind":"ok"}"""),
        ssMethod(
            "readParam", "Read one observed SSI parameter; value is hex bytes.", "SSI diagnostics",
            params = """{"id":138}""", result = """{"id":138,"value":"11"}""", diag = true,
        ),
        ssMethod(
            "setParams", "Temporary, idle-only writes restricted to the named configuration allowlist.", "SSI diagnostics",
            params = """{"parameters":[{"id":3,"value":1}]}""", diag = true,
        ),
        ssMethod(
            "rawCommand", "Controlled SSI opcode and hex payload. A3/C7/C6/E6/E9/EA only; the controller enforces state and write policy.",
            "SSI diagnostics", params = """{"opcode":163,"data":""}""", diag = true,
        ),
    )

    val ss2222Events = listOf(
        EventDoc("$SS.barcode", "Decoded barcode; rawData preserves all bytes including the terminator.", """{"data":"123","format":"UNKNOWN","rawData":"MTIzDQ=="}"""),
        EventDoc("$SS.stateChanged", "Scanner lifecycle or scan session changed.", """{"state":"IDLE"}"""),
        EventDoc("$SS.error", "USB, protocol or configuration failure.", """{"code":"command_timeout","message":"SSI response timed out"}"""),
    )

    val printerMethods = listOf(
        MethodDoc(
            "sunmi.printer.print", "Prints plain text lines with optional alignment and font size.", "sunmi.printer.print",
            """{"lines":["HAL Cafe","Latte x2   7.00","TOTAL     7.00"],"align":"center","fontSize":24}""",
            """{"jobId":"j-1042","status":"queued"}""", "Printing",
        ),
        MethodDoc(
            "sunmi.printer.printEscPos", "Sends raw ESC/POS commands to the printer.", "sunmi.printer.raw",
            """{"data":"G0AbYQFIQUwgQ2FmZQ0K"}""", """{"jobId":"j-1043","status":"queued"}""", "Printing", isSuper = true,
        ),
        MethodDoc(
            "sunmi.printer.cut", "Cuts the paper.", "sunmi.printer.cut",
            """{"mode":"partial"}""", """{"ok":true}""", "Printing",
        ),
        MethodDoc(
            "sunmi.printer.getStatus", "Reads paper, cover and temperature state.", "sunmi.printer.status",
            "{}", """{"paper":"ok","cover":"closed","overheat":false}""", "Status",
        ),
    )

    val printerEvents = listOf(
        EventDoc(
            "sunmi.printer.statusChanged", "Fired when paper, cover or temperature state changes.",
            """{"paper":"out","cover":"closed","overheat":false}""",
        ),
        EventDoc("sunmi.printer.jobFinished", "Fired when a queued print job completes.", """{"jobId":"j-1042","ok":true}"""),
    )

    val plugins: List<Plugin> = listOf(
        Plugin("Bluetooth ESC/POS Printer", "bt.printer", 1, Source.External(B + "btprinter"), 1, 0, PluginState.Active),
        Plugin("Dymo M10 Postal Scale", "dymo.m10", 2, Source.External(B + "dymo"), 1, 1, PluginState.Active),
        Plugin(
            "MSR605X Card Reader/Writer", "msr605x", 4, Source.External(B + "msr605x"), 3, 1, PluginState.Active,
            capabilities = listOf("msr605x"),
            keyboardRules = listOf("USB 0801:0003", "USB 1A86:7523"),
            methodDocs = listOf(
                MethodDoc("msr605x.read", "Reads the tracks of the swiped card.", "msr605x.read", "{}", """{"track1":"%B4111…^DOE/JOHN^"}""", "Cards"),
                MethodDoc("msr605x.write", "Writes tracks to a card.", "msr605x.write", """{"track1":"%B4111…"}""", """{"ok":true}""", "Cards", isSuper = true),
                MethodDoc("msr605x.erase", "Erases all tracks of a card.", "msr605x.erase", "{}", """{"ok":true}""", "Cards", isSuper = true),
            ),
        ),
        Plugin(
            "Sunmi Card Reader", "sunmi.card", 2, Source.BuiltIn, 3, 2, PluginState.Active,
            capabilities = listOf("card.reader"),
            keyboardRules = listOf("USB 1A86:7523"),
            experimentalMethods = 2, experimentalEvents = 1, experimentalOptIn = false,
            methodDocs = listOf(
                MethodDoc("sunmi.card.read", "Waits for a magnetic stripe swipe and returns the tracks.", "sunmi.card.read", """{"timeoutMs":15000}""", """{"track1":"%B4111…^DOE/JOHN^"}""", "Cards"),
                MethodDoc("sunmi.card.readNfc", "Reads an NFC card UID (preview).", "sunmi.card.readNfc", "{}", """{"uid":"04A224B2"}""", "Cards", experimental = true),
                MethodDoc("sunmi.card.emvTransaction", "Runs a raw EMV transaction (preview, may change).", "sunmi.card.emv", """{"amount":700}""", """{"approved":true}""", "Cards", isSuper = true, experimental = true),
            ),
            eventDocs = listOf(
                EventDoc("sunmi.card.swiped", "A card was swiped through the stripe reader.", """{"track1":"%B4111…"}"""),
                EventDoc("sunmi.card.nfcDetected", "An NFC tag entered the field (preview).", """{"uid":"04A224B2"}""", experimental = true),
            ),
            providesInterface = "magneticCardReader", interfaceSummary = "Provides v1 · read",
        ),
        Plugin("Sunmi Device Info", "sunmi.device", 1, Source.BuiltIn, 1, 0, PluginState.Active, capabilities = listOf("device.info")),
        Plugin(
            "Sunmi Printer", "sunmi.printer", 3, Source.BuiltIn, 4, 2, PluginState.Active,
            capabilities = listOf("printer", "print", "receipt"),
            settings = listOf(
                PluginSetting("Cut the paper after every receipt", "When enabled the cutter fires after each print job; disable for continuous label rolls.", true),
                PluginSetting("Beep when a print job finishes", null, false),
                PluginSetting("High print density", "Darker output, slower printing and more paper-roll heat; recommended only for thin thermal paper.", false),
            ),
            methodDocs = printerMethods, eventDocs = printerEvents,
            providesInterface = "printer", interfaceSummary = "Provides v1 · escpos, tspl, image, cut",
            contractIgnored = listOf("scale" to "Dymo M10 Postal Scale"),
        ),
        Plugin("Sunmi Scanner", "sunmi.scanner", 2, Source.BuiltIn, 2, 1, PluginState.Active, capabilities = listOf("scanner", "barcode")),
        Plugin(
            "Sunmi: SS2222 USB Scanner", SS, 1, Source.BuiltIn, 11, 3, PluginState.Active,
            capabilities = listOf(SS),
            keyboardRules = listOf("USB 324F:0113"), keyboardFilterOn = true,
            settings = listOf(
                PluginSetting(
                    "Disable the scanner between scans",
                    "HAL disables the scanner and enables it only for trigger / startContinuous. Turn off to keep it reading every barcode in front of it, as it does without HAL; HAL then reports each one as an event.",
                    true,
                ),
                PluginSetting(
                    "Use data mode (no keyboard)",
                    "HAL switches the scanner to its TTDATA USB mode: it stops typing every code as a keyboard and reads about twice as fast. Turn off to keep the factory keyboard mode. HAL hands the scanner back in keyboard mode when it stops.",
                    true,
                ),
            ),
            methodDocs = ss2222Methods, eventDocs = ss2222Events,
            experimentalMethods = 3, experimentalOptIn = false,
            providesInterface = "barcodeScanner",
        ),
        Plugin("USB ESC/POS Printer", "usb.printer", 1, Source.External(B + "usbprinter"), 1, 0, PluginState.Active),
        Plugin("[Demo] Alpha (uppercase)", "demo.alpha", 1, Source.BuiltIn, 0, 0, PluginState.Active),
        Plugin("[Demo] Beta (reverse)", "demo.beta", 1, Source.BuiltIn, 0, 0, PluginState.Active),
        Plugin(
            "Sunmi Kiosk Mode", "sunmi.kiosk", 1, Source.BuiltIn, 2, 0, PluginState.Experimental,
            capabilities = listOf("kiosk"), experimentalMethods = 2, experimentalOptIn = true,
        ),
        Plugin(
            "Sunmi Network Config", "sunmi.network", 1, Source.BuiltIn, 1, 0, PluginState.ExperimentalOff,
            capabilities = listOf("network.config"), experimentalMethods = 1,
        ),
        Plugin("Legacy Serial Printer", "legacy.printer", 1, Source.BuiltIn, 1, 0, PluginState.NotConnected),
        Plugin("Sunmi Status Light", "sunmi.statuslight", 1, Source.BuiltIn, 1, 0, PluginState.NotConnected),
        Plugin("Sunmi Label Printer", "sunmi.label", 1, Source.BuiltIn, 1, 0, PluginState.NotSupported),
        Plugin(
            "Sunmi NFC", "sunmi.nfc", 1, Source.BuiltIn, 1, 1, PluginState.NotSupported,
            methodDocs = listOf(MethodDoc("sunmi.nfc.poll", "Waits for an NFC tag.", "sunmi.nfc.poll", "{}", """{"uid":"04A224B2"}""", "NFC")),
            eventDocs = listOf(EventDoc("sunmi.nfc.tag", "An NFC tag entered the field.", """{"uid":"04A224B2"}""")),
        ),
    )

    fun plugin(id: String) = plugins.first { it.id == id }

    val interfaces = listOf(
        InterfaceInfo("Light", "light", 1, 4, 0, 0, 1, listOf("multiFlash", "timeout"), null),
        InterfaceInfo("Barcode Scanner", "barcodeScanner", 1, 2, 1, 1, 1, emptyList(), "Sunmi Scanner"),
        InterfaceInfo("Demo", "demo", 1, 3, 1, 2, 2, listOf("uppercase", "reverse"), "[Demo] Alpha (uppercase)"),
        InterfaceInfo("Magnetic Card Reader", "magneticCardReader", 1, 4, 2, 2, 2, listOf("read", "write"), "MSR605X Card Reader/Writer"),
        InterfaceInfo("Printer", "printer", 1, 5, 0, 3, 5, listOf("escpos", "tspl", "zpl", "image", "cut"), "Sunmi Printer"),
        InterfaceInfo("Scale", "scale", 1, 2, 1, 1, 1, emptyList(), "Dymo M10 Postal Scale"),
    )

    val printerProviders = listOf(
        Provider("Sunmi Printer", "sunmi.printer", Source.BuiltIn, true, ProviderState.Ready, isDefault = true),
        Provider("Bluetooth ESC/POS Printer", "bt.printer", Source.External(B + "btprinter"), true, ProviderState.Ready),
        Provider("USB ESC/POS Printer", "usb.printer", Source.External(B + "usbprinter"), false, ProviderState.Ready),
        Provider("Legacy Serial Printer", "legacy.printer", Source.BuiltIn, true, ProviderState.NotConnected),
        Provider("Sunmi Label Printer", "sunmi.label", Source.BuiltIn, true, ProviderState.NotSupported),
    )

    val cardReaderProviders = listOf(
        Provider("MSR605X Card Reader/Writer", "msr605x", Source.External(B + "msr605x"), true, ProviderState.Ready, isDefault = true),
        Provider("Sunmi Card Reader", "sunmi.card", Source.BuiltIn, true, ProviderState.Ready),
    )

    val printerInterfaceMethods = listOf(
        MethodDoc("printer.printEscPos", "Prints raw ESC/POS bytes.", "printer", """{"data":"G0A="}""", """{"ok":true}""", "Printing", needs = "escpos"),
        MethodDoc("printer.printTspl", "Prints a TSPL label program.", "printer", """{"program":"SIZE 40 mm,30 mm"}""", """{"ok":true}""", "Printing", needs = "tspl"),
        MethodDoc("printer.printZpl", "Prints a ZPL label program.", "printer", """{"program":"^XA^FDHello^FS^XZ"}""", """{"ok":true}""", "Printing", needs = "zpl"),
        MethodDoc(
            "printer.printImage", "Prints a bitmap, optionally dithered.", "printer",
            """{"bitmap":"iVBORw0KGgo=","style":{"algorithm":"BINARIZATION","value":200}}""", """{"ok":true}""", "Printing", needs = "image",
        ),
        MethodDoc("printer.cut", "Cuts the paper.", "printer", "{}", """{"ok":true}""", "Printing", needs = "cut"),
    )

    val broadcastEvents = listOf(
        BroadcastEvent("sunmi.card.swiped", "A card was swiped through the stripe reader.", "Sunmi Card Reader", true),
        BroadcastEvent("sunmi.card.nfcDetected", "An NFC tag entered the field (preview).", "Sunmi Card Reader", false),
        BroadcastEvent("msr605x.swiped", "A card was swiped through the MSR605X.", "MSR605X Card Reader/Writer", false),
        BroadcastEvent("sunmi.printer.statusChanged", "Fired when paper, cover or temperature state changes.", "Sunmi Printer", false),
        BroadcastEvent("sunmi.printer.jobFinished", "Fired when a queued print job completes.", "Sunmi Printer", false),
        BroadcastEvent("dymo.m10.weightChanged", "The weight on the scale changed.", "Dymo M10 Postal Scale", true),
        BroadcastEvent("sunmi.scanner.scanned", "A barcode was scanned.", "Sunmi Scanner", true),
    )

    val tokens = listOf(
        Token(
            "pos-frontend", ClientType.Web, listOf("printer.*", "barcodeScanner.read", "magneticCardReader.read"),
            "https://pos.example-shop.com", null, "A person on this device", "30 Nov 2026, 06:15", "1 Dec 2026, 06:15", "in 21 h", "hal_9…2a468",
        ),
        Token(
            "Acme Cashier", ClientType.Android, listOf("*"), "com.acme.cashier", "3fa91c0b7de4…",
            "A person on this device", "29 Nov 2026, 07:15", "Never", null, "hal_c…12e90",
        ),
        Token(
            "dev-portal-test", ClientType.Web, emptyList(), "http://localhost:5173", null,
            "Service key dev-42", "30 Nov 2026, 09:05", "30 Nov 2026, 10:15", "in 1 h", "hal_0…9e8a7", serviceOnly = true,
        ),
        Token(
            "label-printer-bridge", ClientType.Service,
            listOf("printer.print", "printer.printEscPos", "printer.printTspl", "printer.printZpl", "printer.printImage", "printer.cut", "scale.read", "light.on"),
            "dev.duma.labelbridge", "a1b2c3d4e5f6…", "Device key", "23 Nov 2026, 09:15", "23 Dec 2026, 09:15", "in 23 days", "hal_e…5f2d4",
        ),
    )

    val requestApp = GrantRequest(
        "Acme Cashier", "com.acme.cashier", "com.acme.cashier", false, true,
        listOf("printer.print", "barcodeScanner.read", "magneticCardReader.read"), 42,
    )
    val requestFull = GrantRequest("pos-frontend", "pos-frontend", "https://pos.example-shop.com", true, true, listOf("*"), 42)
    val requestUnknown = GrantRequest("unknown-client", "unknown-client", "com.unknown.app", false, false, listOf("scale.read"), 42)
    val requestOverlay = GrantRequest(
        "pos-frontend", "pos-frontend", "https://pos.example-shop.com", true, true, listOf("printer.print", "barcodeScanner.read"), 42,
    )

    val attentionDefault = listOf(
        AttentionItem("Keyboard filter is off", "MSR605X Card Reader/Writer and 1 more may type into other apps.", null),
        AttentionItem("No provider for \"light\"", "Apps calling light.* will fail.", null),
    )
    val attentionSetup = listOf(
        AttentionItem("Notifications are off", "You won't see access requests.", "Fix"),
        AttentionItem("Can't show requests over other apps", "Access requests will arrive as notifications instead.", "Fix"),
        AttentionItem("Keyboard filter is off", "MSR605X Card Reader/Writer and 1 more may type into other apps.", null),
        AttentionItem("No provider for \"light\"", "Apps calling light.* will fail.", null),
    )
    val attentionLan = attentionDefault + AttentionItem("Service is reachable from the network", "Any device on this network can connect.", "Fix")
}
