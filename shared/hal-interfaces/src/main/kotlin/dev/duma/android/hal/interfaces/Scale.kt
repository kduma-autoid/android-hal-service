package dev.duma.android.hal.interfaces

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

val scale = Contract(
    "scale", "Scale", "Weight readings from a connected scale.", 1,
    isInterface = true,
    methods = listOf(
        Command("scale.getInfo", "Scale name, connection state and the latest reading (null before the first one).", "scale",
            listOf(CommandExample("Example", Json.parseToJsonElement("{}").jsonObject,
                Json.parseToJsonElement("{\"name\":\"Dymo M10\",\"connected\":true,\"reading\":{\"grams\":1250,\"value\":1250,\"unit\":\"g\",\"status\":\"stable\",\"stable\":true}}"))),
            inputs = Shape(),
            outputs = Shape(fields = listOf(
                Field("name", "Device name.", Shape(Kind.STRING)),
                Field("connected", "Whether the device is connected.", Shape(Kind.BOOLEAN)),
                Field("reading", "Latest scale reading, null until the first report.", Shape(fields = listOf(
                    Field("grams", "Weight in grams, independent of the display unit.", Shape(Kind.NUMBER)),
                    Field("value", "Displayed weight.", Shape(Kind.NUMBER)),
                    Field("unit", "Display unit (g or oz).", Shape(Kind.STRING)),
                    Field("status", "Device status.", Shape(Kind.STRING)),
                    Field("stable", "True when the weight has settled without a device error.", Shape(Kind.BOOLEAN)),
                    Field("permission", "Whether USB permission has been granted.", Shape(Kind.BOOLEAN), required = false)
                ), nullable = true)),
                Field("permission", "Whether USB permission has been granted.", Shape(Kind.BOOLEAN), required = false)
            ))),
        Command("scale.getWeight", "The latest reading: grams, the displayed value + unit, the scale's own status and the provider-computed stable flag. Fails with unavailable before the first reading.", "scale",
            listOf(CommandExample("Example", Json.parseToJsonElement("{}").jsonObject,
                Json.parseToJsonElement("{\"grams\":1250,\"value\":1250,\"unit\":\"g\",\"status\":\"stable\",\"stable\":true}"))),
            inputs = Shape(),
            outputs = Shape(fields = listOf(
                Field("grams", "Weight in grams, independent of the display unit.", Shape(Kind.NUMBER)),
                Field("value", "Displayed weight.", Shape(Kind.NUMBER)),
                Field("unit", "Display unit (g or oz).", Shape(Kind.STRING)),
                Field("status", "Device status.", Shape(Kind.STRING)),
                Field("stable", "True when the weight has settled without a device error.", Shape(Kind.BOOLEAN))
            )))
    ),
    events = listOf(
        Event("scale.onWeight", "A new reading: the weight moved (by 1 g or more; stable=false), settled (stable=true) or the scale's status changed.", "scale",
            Shape(fields = listOf(
                Field("grams", "Weight in grams, independent of the display unit.", Shape(Kind.NUMBER)),
                Field("value", "Displayed weight.", Shape(Kind.NUMBER)),
                Field("unit", "Display unit (g or oz).", Shape(Kind.STRING)),
                Field("status", "Device status.", Shape(Kind.STRING)),
                Field("stable", "True when the weight has settled without a device error.", Shape(Kind.BOOLEAN))
            )),
            listOf(EventExample("Example", Json.parseToJsonElement("{\"grams\":1250,\"value\":1250,\"unit\":\"g\",\"status\":\"stable\",\"stable\":true}")))),
        Event("scale.onStatus", "The status reported by the scale changed, or became \"offline\" (no readings — getWeight is unavailable until they resume).", "scale",
            Shape(fields = listOf(
                Field("status", "Device status.", Shape(Kind.STRING)),
                Field("previous", "Previous device status.", Shape(Kind.STRING))
            )),
            listOf(EventExample("Example", Json.parseToJsonElement("{\"status\":\"stable\",\"previous\":\"inMotion\"}"))))
    ),
)
