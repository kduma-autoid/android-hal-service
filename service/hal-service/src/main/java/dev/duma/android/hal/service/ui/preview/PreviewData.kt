package dev.duma.android.hal.service.ui.preview

import dev.duma.android.hal.service.ui.components.EventDocUi
import dev.duma.android.hal.service.ui.components.MethodDocUi

/**
 * Fake data for @Preview functions and screenshot tests (spec 10.1: clock 2026-11-30 09:15, variant
 * genericDevelopment, version 0.0.13 (16)). Lives in main because previews compile with main; it is tiny
 * and unreferenced from production code, so R8 drops it from release builds.
 */
object PreviewData {
    const val VERSION = "0.0.13 (16)"
    const val LOCAL_ADDRESS = "127.0.0.1:8400"
    const val WS_URL = "ws://127.0.0.1:8400/ws"
    const val HTTP_URL = "http://127.0.0.1:8400/api"
    const val DEVICE_KEY = "qJ4Gj521kPUgXJy6BPkMQbNGgPIG5sF8aHIq-DD7Nhc"

    val printMethod = MethodDocUi(
        id = "sunmi.printer.print",
        description = "Prints plain text lines with optional alignment and font size.",
        permission = "sunmi.printer.print",
        params = """{"lines":["HAL Cafe","Latte x2   7.00","TOTAL     7.00"],"align":"center","fontSize":24}""",
        result = """{"jobId":"j-1042","status":"queued"}""",
        group = "Printing",
    )

    val escPosMethod = MethodDocUi(
        id = "sunmi.printer.printEscPos",
        description = "Sends raw ESC/POS commands to the printer.",
        permission = "sunmi.printer.raw",
        params = """{"data":"G0AbYQFIQUwgQ2FmZQ0K"}""",
        result = """{"jobId":"j-1043","status":"queued"}""",
        group = "Printing",
        isSuper = true,
    )

    val nfcMethod = MethodDocUi(
        id = "sunmi.card.readNfc",
        description = "Reads an NFC card UID (preview).",
        permission = "sunmi.card.readNfc",
        params = "{}",
        result = """{"uid":"04A224B2"}""",
        group = "Cards",
        experimental = true,
        needs = "NFC",
    )

    val statusMethod = MethodDocUi(
        id = "sunmi.printer.getStatus",
        description = "Reads paper, cover and temperature state.",
        permission = "sunmi.printer.status",
        params = "{}",
        result = "{}",
        group = "Status",
    )

    val methods = listOf(printMethod, escPosMethod, nfcMethod, statusMethod)

    val statusChangedEvent = EventDocUi(
        id = "sunmi.printer.statusChanged",
        description = "Fired when paper, cover or temperature state changes.",
        payload = """{"paper":"out","cover":"closed","overheat":false}""",
    )
}
