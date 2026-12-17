package dev.duma.android.hal.plugins.dymo.m10

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

internal object GetWeightOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("grams", "Weight in grams, independent of the display unit.", Shape(Kind.NUMBER)),
        Field("value", "Displayed weight.", Shape(Kind.NUMBER)),
        Field("unit", "Display unit (g or oz).", Shape(Kind.STRING)),
        Field("status", "Device status.", Shape(Kind.STRING)),
        Field("stable", "True when the weight has settled without a device error.", Shape(Kind.BOOLEAN))
    ))
}

internal object GetInfoOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("name", "Device name.", Shape(Kind.STRING)),
        Field("connected", "Whether the device is connected.", Shape(Kind.BOOLEAN)),
        Field("permission", "Whether USB permission has been granted.", Shape(Kind.BOOLEAN)),
        Field("reading", "Latest scale reading, null until the first report.", Shape(fields = listOf(
            Field("grams", "Weight in grams, independent of the display unit.", Shape(Kind.NUMBER)),
            Field("value", "Displayed weight.", Shape(Kind.NUMBER)),
            Field("unit", "Display unit (g or oz).", Shape(Kind.STRING)),
            Field("status", "Device status.", Shape(Kind.STRING)),
            Field("stable", "True when the weight has settled without a device error.", Shape(Kind.BOOLEAN))
        ), nullable = true))
    ))
}

internal object WeightPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("grams", "Weight in grams, independent of the display unit.", Shape(Kind.NUMBER)),
        Field("value", "Displayed weight.", Shape(Kind.NUMBER)),
        Field("unit", "Display unit (g or oz).", Shape(Kind.STRING)),
        Field("status", "Device status.", Shape(Kind.STRING)),
        Field("stable", "True when the weight has settled without a device error.", Shape(Kind.BOOLEAN))
    ))
}

internal object StatusPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("status", "Device status.", Shape(Kind.STRING)),
        Field("previous", "Previous device status.", Shape(Kind.STRING))
    ))
}

internal object AttachedPayload : ShapeProvider {
    override fun shape() = Shape()
}

internal object DetachedPayload : ShapeProvider {
    override fun shape() = Shape()
}
