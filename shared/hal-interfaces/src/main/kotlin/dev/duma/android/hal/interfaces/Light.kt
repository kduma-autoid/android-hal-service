package dev.duma.android.hal.interfaces

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

private val color = Shape(Kind.STRING, allowedValues =
    listOf("red", "green", "blue", "yellow", "cyan", "magenta", "white").map(::JsonPrimitive))
private val colorField = Field("color", "Light color.", color)
private val interval = Shape(Kind.INTEGER, minimum = 0.0, unit = "ms")
private val timing = listOf(Field("onMs", "Duration of each pulse.", interval),
    Field("offMs", "Delay between pulses.", interval))
private val timeout = Field("timeoutMs", "Release automatically after this duration. Zero disables auto-release.",
    interval, required = false, defaultValue = JsonPrimitive(0), feature = "timeout", featureAbove = 0.0)

object Steady : ShapeProvider { override fun shape() = Shape(fields = listOf(colorField, timeout)) }
object Flash : ShapeProvider { override fun shape() = Shape(fields = listOf(colorField, timeout) + timing) }
object ExternalSteady : ShapeProvider { override fun shape() = Shape(fields = listOf(colorField)) }
object ExternalFlash : ShapeProvider { override fun shape() = Shape(fields = listOf(colorField) + timing) }
private val rgb = colorField.copy(shape = Shape(oneOf = listOf(
    color.copy(allowedValues = color.allowedValues + (1..7).map { JsonPrimitive(it.toString()) }),
    Shape(Kind.INTEGER, minimum = 1.0, maximum = 7.0))))
object RgbSteady : ShapeProvider { override fun shape() = Shape(fields = listOf(rgb, timeout.copy(feature = null, featureAbove = null))) }
object RgbFlash : ShapeProvider { override fun shape() = Shape(fields = RgbSteady.shape().fields + timing) }

object MultiFlash : ShapeProvider {
    override fun shape() = Shape(oneOf = listOf(
        Shape(fields = listOf(Field("steps", "Individual pulse timings.",
            Shape(Kind.ARRAY, items = ExternalFlash.shape(), minItems = 1)))),
        Shape(fields = listOf(Field("colors", "Sequence with common timings.",
            Shape(Kind.ARRAY, items = color, minItems = 1))) + timing)
    ))
}

object FlashExamples : ExampleProvider {
    override fun examples() = listOf(
        example("Individual timings", """{"steps":[{"color":"red","onMs":500,"offMs":300},{"color":"green","onMs":500,"offMs":300}]}"""),
        example("Shared timings", """{"colors":["red","green"],"onMs":500,"offMs":300}""")
    )
}

private fun example(title: String, json: String) = CommandExample(title, Json.parseToJsonElement(json).jsonObject)

val light = Contract(
    id = "light", name = "Light", version = 1, isInterface = true,
    description = "Control a status light using the selected provider.",
    features = mapOf("multiFlash" to "Cycle through multiple colors.", "timeout" to "Automatic release after a delay."),
    methods = listOf(
        Command("light.on", "Turn the light on.", "light",
            listOf(example("Steady green", """{"color":"green","timeoutMs":0}""")), Steady.shape()),
        Command("light.off", "Turn the light off.", "light", listOf(example("Off", "{}"))),
        Command("light.flash", "Blink a single color.", "light",
            listOf(example("Green pulse", """{"color":"green","onMs":500,"offMs":500,"timeoutMs":0}""")), Flash.shape()),
        Command("light.multiFlash", "Cycle through a sequence of colors.", "light",
            FlashExamples.examples(), MultiFlash.shape(), feature = "multiFlash")
    )
)
