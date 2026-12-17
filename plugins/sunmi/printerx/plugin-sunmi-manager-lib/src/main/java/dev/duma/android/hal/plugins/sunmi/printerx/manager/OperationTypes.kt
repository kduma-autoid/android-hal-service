package dev.duma.android.hal.plugins.sunmi.printerx.manager

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

internal object GetPrintersOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("printers", "Available printer identifiers.", Shape(Kind.ARRAY, items = Shape(Kind.STRING))),
        Field("defaultPrinter", "Default printer.", Shape(Kind.STRING, nullable = true))
    ))
}

internal object DefaultPrinterChangedPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("printerId", "New default printer identifier.", Shape(Kind.STRING, nullable = true))
    ))
}

internal object PrintersUpdatedPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("printers", "Available printer identifiers.", Shape(Kind.ARRAY, items = Shape(Kind.STRING)))
    ))
}
