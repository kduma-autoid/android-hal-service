package dev.duma.android.hal.plugins.sunmi.nfc

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.JsonPrimitive

/** The command and change notification share the same immutable model. */
internal object NfcSnapshotShape : ShapeProvider {
    override fun shape() = Shape(model = "NfcSnapshot")
    private val pixels = Shape(Kind.INTEGER, unit = "px")
    private val rect = Shape(fields = listOf("x", "y", "width", "height").map {
        Field(it, "Antenna rectangle $it in display pixels.", pixels)
    })
    private val location = Shape(fields = listOf(
        Field("displayId", "Android display ID.", Shape(Kind.INTEGER)),
        Field("displayWidthPx", "Display width.", pixels),
        Field("displayHeightPx", "Display height.", pixels),
        Field("rotationDegrees", "Current display rotation.", Shape(Kind.INTEGER, unit = "degrees")),
        Field("rect", "Antenna rectangle in the current rotation.", rect),
        Field("estimated", "Whether the location is estimated.", Shape(Kind.BOOLEAN))
    ), nullable = true)
    private val module = Shape(fields = listOf(
        Field("sn", "Module serial number.", Shape(Kind.STRING)),
        Field("type", "Module type.", Shape(Kind.STRING, allowedValues = NfcModuleType.entries.map { JsonPrimitive(it.wireValue) })),
        Field("selected", "Whether this is the active reader.", Shape(Kind.BOOLEAN)),
        Field("hasWatermark", "Whether this module can show a watermark.", Shape(Kind.BOOLEAN)),
        Field("location", "Built-in reader location on the main display, when known.", location),
        Field("locationUnavailableReason", "Why no location is available.", Shape(Kind.STRING, nullable = true,
            allowedValues = LocationUnavailableReason.entries.map { JsonPrimitive(it.wireValue) }))
    ))
    val models = mapOf("NfcModule" to module, "NfcSnapshot" to Shape(fields = listOf(
        Field("state", "Initialization state.", Shape(Kind.STRING, allowedValues = NfcState.entries.map { JsonPrimitive(it.wireValue) })),
        Field("controller", "Active controller.", Shape(Kind.STRING, allowedValues = NfcController.entries.map { JsonPrimitive(it.wireValue) })),
        Field("watermarkAlpha", "Shared watermark level if available.", Shape(Kind.INTEGER, nullable = true, minimum = 0.0, maximum = 100.0)),
        Field("modules", "Available readers.", Shape(Kind.ARRAY, items = Shape(model = "NfcModule")))
    )))
}
