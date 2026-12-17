package dev.duma.android.hal.plugins.sunmi.printerx.lcd

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

internal object ConfigInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("command", "Command.", Shape(Kind.STRING)),
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false)
    ))
}

internal object ShowTextInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("text", "Text to render.", Shape(Kind.STRING)),
        Field("size", "Size.", Shape(Kind.INTEGER), required = false),
        Field("fill", "Fill.", Shape(Kind.BOOLEAN), required = false),
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false)
    ))
}

internal object ShowTextsInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("texts", "Texts.", Shape(Kind.ARRAY, items = Shape(Kind.STRING))),
        Field("align", "Align.", Shape(Kind.ARRAY, items = Shape(Kind.INTEGER))),
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false)
    ))
}

internal object ShowBitmapInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("bitmap", "Base64 encoded image.", Shape(Kind.STRING)),
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false)
    ))
}

internal object ShowDigitalInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("digital", "Digital.", Shape(Kind.STRING)),
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false)
    ))
}
