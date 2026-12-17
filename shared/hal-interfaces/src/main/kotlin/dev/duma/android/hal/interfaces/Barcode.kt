package dev.duma.android.hal.interfaces

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

val barcodePayload = Shape(fields = listOf(
    Field("data", "Decoded text.", Shape(Kind.STRING)),
    Field("format", "Barcode format.", Shape(Kind.STRING)),
    Field("rawData", "Original bytes when supplied by the decoder.", Shape(Kind.STRING, format = "base64"), required = false),
    Field("aimId", "AIM identifier when available.", Shape(Kind.STRING), required = false)
))
val barcodeScanner = Contract(
    "barcodeScanner", "Barcode Scanner", "Read barcodes using a built-in, USB or camera scanner.", 1,
    methods = listOf(
        Command("barcodeScanner.trigger", "Start a scan and receive its result in barcodeScanner.onScan.", "barcodeScanner",
            listOf(CommandExample("Start", buildJsonObject {}, buildJsonObject { put("status", "scanning") })),
            outputs = Shape(fields = listOf(Field("status", "New scan status.", Shape(Kind.STRING))))),
        Command("barcodeScanner.stop", "Stop scanning.", "barcodeScanner",
            listOf(CommandExample("Stop", buildJsonObject {}, buildJsonObject {})), outputs = Shape())
    ),
    events = listOf(Event("barcodeScanner.onScan", "A barcode was decoded. The source header identifies the provider.",
        "barcodeScanner", barcodePayload, listOf(EventExample("EAN-13", buildJsonObject {
            put("data", "5901234123457")
            put("format", "EAN13")
        })))),
    isInterface = true
)
