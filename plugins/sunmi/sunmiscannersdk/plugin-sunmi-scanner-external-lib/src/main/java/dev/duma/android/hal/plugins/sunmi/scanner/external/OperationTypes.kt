package dev.duma.android.hal.plugins.sunmi.scanner.external

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

internal object TriggerOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("status", "Status.", Shape(Kind.STRING))
    ))
}

internal object SetParamsInput : ShapeProvider {
    override fun shape() = Shape(Kind.MAP, items = Shape(Kind.STRING))
}

internal object GetVersionOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("version", "Version.", Shape(Kind.STRING))
    ))
}

internal object SendDataInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("data", "Hexadecimal bytes.", Shape(Kind.STRING))
    ))
}

internal object IsServiceConnectedOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("connected", "Connected.", Shape(Kind.BOOLEAN))
    ))
}

internal object BarcodePayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("data", "Decoded data.", Shape(Kind.STRING)),
        Field("format", "Decoded barcode format.", Shape(Kind.STRING)),
        Field("status", "Status.", Shape(Kind.STRING)),
        Field("rawData", "Original scanner data.", Shape(Kind.STRING))
    ))
}

internal object InitializedPayload : ShapeProvider {
    override fun shape() = Shape()
}

internal object InitFailedPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("message", "Message.", Shape(Kind.STRING))
    ))
}

internal object ServiceConnectedPayload : ShapeProvider {
    override fun shape() = Shape()
}

internal object ServiceDisconnectedPayload : ShapeProvider {
    override fun shape() = Shape()
}
