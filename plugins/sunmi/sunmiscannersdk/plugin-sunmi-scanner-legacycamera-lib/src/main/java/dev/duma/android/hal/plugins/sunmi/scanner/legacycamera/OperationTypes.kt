package dev.duma.android.hal.plugins.sunmi.scanner.legacycamera

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

internal object GetStatusOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("state", "Scanner state.", Shape(Kind.STRING)),
        Field("available", "Whether the scanner can accept commands.", Shape(Kind.BOOLEAN)),
        Field("app", "App.", Shape(Kind.STRING)),
        Field("illumination", "Illumination.", Shape(Kind.BOOLEAN)),
        Field("deviceBeep", "Device beep.", Shape(Kind.BOOLEAN))
    ))
}

internal object BarcodePayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("data", "Decoded data.", Shape(Kind.STRING)),
        Field("format", "Decoded barcode format.", Shape(Kind.STRING)),
        Field("rawData", "Original scanner data.", Shape(Kind.STRING)),
        Field("symbology", "Symbology.", Shape(Kind.STRING))
    ))
}

internal object StateChangedPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("state", "Scanner state.", Shape(Kind.STRING)),
        Field("reason", "Reason.", Shape(Kind.STRING))
    ))
}

internal object ErrorPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("code", "Code.", Shape(Kind.STRING)),
        Field("message", "Message.", Shape(Kind.STRING))
    ))
}

internal object GetSymbologiesOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("EAN13", "Ean13.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("EAN8", "Ean8.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("UPC_A", "Upc a.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("UPC_E", "Upc e.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("CODE128", "Code128.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("CODE39", "Code39.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("CODE93", "Code93.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("ITF", "Itf.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("CODABAR", "Codabar.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("CODE11", "Code11.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("GS1_DATABAR", "Gs1 databar.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("GS1_DATABAR_EXPANDED", "Gs1 databar expanded.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("QR_CODE", "Qr code.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("MICRO_QR", "Micro qr.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("DATA_MATRIX", "Data matrix.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("PDF417", "Pdf417.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("MICRO_PDF417", "Micro pdf417.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("AZTEC", "Aztec.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("HANXIN", "Hanxin.", Shape(Kind.BOOLEAN, nullable = true))
    ))
}

internal object SetSymbologiesInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("EAN13", "Ean13.", Shape(Kind.BOOLEAN), required = false),
        Field("EAN8", "Ean8.", Shape(Kind.BOOLEAN), required = false),
        Field("UPC_A", "Upc a.", Shape(Kind.BOOLEAN), required = false),
        Field("UPC_E", "Upc e.", Shape(Kind.BOOLEAN), required = false),
        Field("CODE128", "Code128.", Shape(Kind.BOOLEAN), required = false),
        Field("CODE39", "Code39.", Shape(Kind.BOOLEAN), required = false),
        Field("CODE93", "Code93.", Shape(Kind.BOOLEAN), required = false),
        Field("ITF", "Itf.", Shape(Kind.BOOLEAN), required = false),
        Field("CODABAR", "Codabar.", Shape(Kind.BOOLEAN), required = false),
        Field("CODE11", "Code11.", Shape(Kind.BOOLEAN), required = false),
        Field("GS1_DATABAR", "Gs1 databar.", Shape(Kind.BOOLEAN), required = false),
        Field("GS1_DATABAR_EXPANDED", "Gs1 databar expanded.", Shape(Kind.BOOLEAN), required = false),
        Field("QR_CODE", "Qr code.", Shape(Kind.BOOLEAN), required = false),
        Field("MICRO_QR", "Micro qr.", Shape(Kind.BOOLEAN), required = false),
        Field("DATA_MATRIX", "Data matrix.", Shape(Kind.BOOLEAN), required = false),
        Field("PDF417", "Pdf417.", Shape(Kind.BOOLEAN), required = false),
        Field("MICRO_PDF417", "Micro pdf417.", Shape(Kind.BOOLEAN), required = false),
        Field("AZTEC", "Aztec.", Shape(Kind.BOOLEAN), required = false),
        Field("HANXIN", "Hanxin.", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object IsIlluminationOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enabled", "Whether the option is enabled.", Shape(Kind.BOOLEAN))
    ))
}

internal object SetIlluminationInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enabled", "Whether the option is enabled.", Shape(Kind.BOOLEAN))
    ))
}

internal object IsBeepOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enabled", "Whether the option is enabled.", Shape(Kind.BOOLEAN, nullable = true))
    ))
}

internal object SetBeepInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enabled", "Whether the option is enabled.", Shape(Kind.BOOLEAN))
    ))
}
