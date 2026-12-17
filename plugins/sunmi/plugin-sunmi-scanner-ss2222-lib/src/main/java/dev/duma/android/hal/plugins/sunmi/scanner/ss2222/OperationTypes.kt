package dev.duma.android.hal.plugins.sunmi.scanner.ss2222

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

internal object GetStatusOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("state", "Scanner state.", Shape(Kind.STRING)),
        Field("available", "Whether the scanner can accept commands.", Shape(Kind.BOOLEAN)),
        Field("keyboardFilterEnabled", "Keyboard filter enabled.", Shape(Kind.BOOLEAN)),
        Field("continuous", "Continuous.", Shape(Kind.BOOLEAN)),
        Field("deviceBeep", "Device beep.", Shape(Kind.BOOLEAN)),
        Field("usbMode", "Usb mode.", Shape(Kind.STRING)),
        Field("device", "Device.", Shape(fields = listOf(
            Field("model", "Model.", Shape(Kind.STRING, nullable = true)),
            Field("productId", "Product id.", Shape(Kind.STRING)),
            Field("hardwareVersion", "Hardware version.", Shape(Kind.STRING)),
            Field("firmwareVersion", "Firmware version.", Shape(Kind.STRING))
        )))
    ))
}

internal object GetDeviceInfoOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("model", "Model.", Shape(Kind.STRING, nullable = true)),
        Field("productId", "Product id.", Shape(Kind.STRING)),
        Field("hardwareVersion", "Hardware version.", Shape(Kind.STRING)),
        Field("firmwareVersion", "Firmware version.", Shape(Kind.STRING))
    ))
}

internal object GetSymbologiesOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("EAN13", "Ean13.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("EAN8", "Ean8.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("UPC_A", "Upc a.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("UPC_E", "Upc e.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("CODE128", "Code128.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("GS1_128", "Gs1 128.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("CODE39", "Code39.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("ITF", "Itf.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("CODABAR", "Codabar.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("QR_CODE", "Qr code.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("DATA_MATRIX", "Data matrix.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("PDF417", "Pdf417.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("CODE11", "Code11.", Shape(Kind.BOOLEAN, nullable = true)),
        Field("GS1_DATABAR", "Gs1 databar.", Shape(Kind.BOOLEAN, nullable = true))
    ))
}

internal object SetSymbologiesInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("EAN13", "Ean13.", Shape(Kind.BOOLEAN), required = false),
        Field("EAN8", "Ean8.", Shape(Kind.BOOLEAN), required = false),
        Field("UPC_A", "Upc a.", Shape(Kind.BOOLEAN), required = false),
        Field("UPC_E", "Upc e.", Shape(Kind.BOOLEAN), required = false),
        Field("CODE128", "Code128.", Shape(Kind.BOOLEAN), required = false),
        Field("GS1_128", "Gs1 128.", Shape(Kind.BOOLEAN), required = false),
        Field("CODE39", "Code39.", Shape(Kind.BOOLEAN), required = false),
        Field("ITF", "Itf.", Shape(Kind.BOOLEAN), required = false),
        Field("CODABAR", "Codabar.", Shape(Kind.BOOLEAN), required = false),
        Field("QR_CODE", "Qr code.", Shape(Kind.BOOLEAN), required = false),
        Field("DATA_MATRIX", "Data matrix.", Shape(Kind.BOOLEAN), required = false),
        Field("PDF417", "Pdf417.", Shape(Kind.BOOLEAN), required = false),
        Field("CODE11", "Code11.", Shape(Kind.BOOLEAN), required = false),
        Field("GS1_DATABAR", "Gs1 databar.", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object GetSymbologyOptionsOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("EAN13", "Ean13.", Shape(fields = listOf(
            Field("transmitCheckDigit", "Transmit check digit.", Shape(Kind.BOOLEAN, nullable = true)),
            Field("convertToIssn", "Convert to issn.", Shape(Kind.BOOLEAN, nullable = true)),
            Field("addOn2", "Add on2.", Shape(Kind.BOOLEAN, nullable = true)),
            Field("addOn5", "Add on5.", Shape(Kind.BOOLEAN, nullable = true)),
            Field("requireAddOn", "Require add on.", Shape(Kind.BOOLEAN, nullable = true))
        ))),
        Field("EAN8", "Ean8.", Shape(fields = listOf(
            Field("transmitCheckDigit", "Transmit check digit.", Shape(Kind.BOOLEAN, nullable = true)),
            Field("addOn2", "Add on2.", Shape(Kind.BOOLEAN, nullable = true)),
            Field("addOn5", "Add on5.", Shape(Kind.BOOLEAN, nullable = true)),
            Field("requireAddOn", "Require add on.", Shape(Kind.BOOLEAN, nullable = true))
        ))),
        Field("UPC_A", "Upc a.", Shape(fields = listOf(
            Field("preamble", "Preamble.", Shape(Kind.STRING, nullable = true)),
            Field("transmitCheckDigit", "Transmit check digit.", Shape(Kind.BOOLEAN, nullable = true))
        ))),
        Field("UPC_E", "Upc e.", Shape(fields = listOf(
            Field("preamble", "Preamble.", Shape(Kind.STRING, nullable = true)),
            Field("transmitCheckDigit", "Transmit check digit.", Shape(Kind.BOOLEAN, nullable = true)),
            Field("convertToUpcA", "Convert to upc a.", Shape(Kind.BOOLEAN, nullable = true))
        ))),
        Field("CODE39", "Code39.", Shape(fields = listOf(
            Field("fullAscii", "Full ascii.", Shape(Kind.BOOLEAN, nullable = true)),
            Field("verifyCheckDigit", "Verify check digit.", Shape(Kind.BOOLEAN, nullable = true)),
            Field("transmitCheckDigit", "Transmit check digit.", Shape(Kind.BOOLEAN, nullable = true))
        ))),
        Field("ITF", "Itf.", Shape(fields = listOf(
            Field("verifyCheckDigit", "Verify check digit.", Shape(Kind.BOOLEAN, nullable = true)),
            Field("transmitCheckDigit", "Transmit check digit.", Shape(Kind.BOOLEAN, nullable = true))
        ))),
        Field("CODABAR", "Codabar.", Shape(fields = listOf(
            Field("stripStartStop", "Strip start stop.", Shape(Kind.BOOLEAN, nullable = true))
        ))),
        Field("CODE11", "Code11.", Shape(fields = listOf(
            Field("checkDigits", "Check digits.", Shape(Kind.STRING, nullable = true)),
            Field("transmitCheckDigit", "Transmit check digit.", Shape(Kind.BOOLEAN, nullable = true))
        )))
    ))
}

internal object SetSymbologyOptionsInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("EAN13", "Ean13.", Shape(fields = listOf(
            Field("transmitCheckDigit", "Transmit check digit.", Shape(Kind.BOOLEAN), required = false),
            Field("convertToIssn", "Convert to issn.", Shape(Kind.BOOLEAN), required = false),
            Field("addOn2", "Add on2.", Shape(Kind.BOOLEAN), required = false),
            Field("addOn5", "Add on5.", Shape(Kind.BOOLEAN), required = false),
            Field("requireAddOn", "Require add on.", Shape(Kind.BOOLEAN), required = false)
        )), required = false),
        Field("EAN8", "Ean8.", Shape(fields = listOf(
            Field("transmitCheckDigit", "Transmit check digit.", Shape(Kind.BOOLEAN), required = false),
            Field("addOn2", "Add on2.", Shape(Kind.BOOLEAN), required = false),
            Field("addOn5", "Add on5.", Shape(Kind.BOOLEAN), required = false),
            Field("requireAddOn", "Require add on.", Shape(Kind.BOOLEAN), required = false)
        )), required = false),
        Field("UPC_A", "Upc a.", Shape(fields = listOf(
            Field("preamble", "Preamble.", Shape(Kind.STRING), required = false),
            Field("transmitCheckDigit", "Transmit check digit.", Shape(Kind.BOOLEAN), required = false)
        )), required = false),
        Field("UPC_E", "Upc e.", Shape(fields = listOf(
            Field("preamble", "Preamble.", Shape(Kind.STRING), required = false),
            Field("transmitCheckDigit", "Transmit check digit.", Shape(Kind.BOOLEAN), required = false),
            Field("convertToUpcA", "Convert to upc a.", Shape(Kind.BOOLEAN), required = false)
        )), required = false),
        Field("CODE39", "Code39.", Shape(fields = listOf(
            Field("fullAscii", "Full ascii.", Shape(Kind.BOOLEAN), required = false),
            Field("verifyCheckDigit", "Verify check digit.", Shape(Kind.BOOLEAN), required = false),
            Field("transmitCheckDigit", "Transmit check digit.", Shape(Kind.BOOLEAN), required = false)
        )), required = false),
        Field("ITF", "Itf.", Shape(fields = listOf(
            Field("verifyCheckDigit", "Verify check digit.", Shape(Kind.BOOLEAN), required = false),
            Field("transmitCheckDigit", "Transmit check digit.", Shape(Kind.BOOLEAN), required = false)
        )), required = false),
        Field("CODABAR", "Codabar.", Shape(fields = listOf(
            Field("stripStartStop", "Strip start stop.", Shape(Kind.BOOLEAN), required = false)
        )), required = false),
        Field("CODE11", "Code11.", Shape(fields = listOf(
            Field("checkDigits", "Check digits.", Shape(Kind.STRING), required = false),
            Field("transmitCheckDigit", "Transmit check digit.", Shape(Kind.BOOLEAN), required = false)
        )), required = false)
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

internal object BeepInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("kind", "Feedback tone, ok or error.", Shape(Kind.STRING, allowedValues = listOf(JsonPrimitive("ok"), JsonPrimitive("error"))), required = false)
    ))
}

internal object ReadParamInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("id", "Id.", Shape(Kind.INTEGER))
    ))
}

internal object ReadParamOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("id", "Id.", Shape(Kind.INTEGER)),
        Field("value", "Parameter value.", Shape(Kind.STRING))
    ))
}

internal object SetParamsInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("parameters", "Parameters.", Shape(Kind.ARRAY, items = Shape(fields = listOf(
                Field("id", "Id.", Shape(Kind.INTEGER)),
                Field("value", "Parameter value.", Shape(Kind.NUMBER))
            ))))
    ))
}

internal object RawCommandInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("opcode", "Opcode.", Shape(Kind.INTEGER)),
        Field("data", "Hexadecimal bytes.", Shape(Kind.STRING), required = false)
    ))
}

internal object RawCommandOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("reply", "Reply.", Shape(Kind.STRING))
    ))
}

internal object BarcodePayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("data", "Decoded data.", Shape(Kind.STRING)),
        Field("format", "Decoded barcode format.", Shape(Kind.STRING)),
        Field("rawData", "Original scanner data.", Shape(Kind.STRING)),
        Field("aimId", "Aim id.", Shape(Kind.STRING))
    ))
}

internal object StateChangedPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("state", "Scanner state.", Shape(Kind.STRING))
    ))
}

internal object ErrorPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("code", "Code.", Shape(Kind.STRING)),
        Field("message", "Message.", Shape(Kind.STRING))
    ))
}
