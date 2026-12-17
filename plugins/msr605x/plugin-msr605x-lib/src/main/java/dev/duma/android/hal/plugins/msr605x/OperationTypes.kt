package dev.duma.android.hal.plugins.msr605x

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

internal object ReadInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("timeoutMs", "Maximum time to wait for a swipe, in milliseconds.", Shape(Kind.INTEGER, minimum = 1.0, maximum = 120000.0), required = false)
    ))
}

internal object ReadOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("status", "Device status.", Shape(Kind.STRING)),
        Field("track1", "Data for the first track.", Shape(Kind.STRING, nullable = true)),
        Field("track2", "Data for the second track.", Shape(Kind.STRING, nullable = true)),
        Field("track3", "Data for the third track.", Shape(Kind.STRING, nullable = true))
    ))
}

internal object ReadRawInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("timeoutMs", "Maximum time to wait for a swipe, in milliseconds.", Shape(Kind.INTEGER, minimum = 1.0, maximum = 120000.0), required = false)
    ))
}

internal object ReadRawOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("status", "Device status.", Shape(Kind.STRING)),
        Field("track1", "Data for the first track.", Shape(Kind.STRING, nullable = true)),
        Field("track2", "Data for the second track.", Shape(Kind.STRING, nullable = true)),
        Field("track3", "Data for the third track.", Shape(Kind.STRING, nullable = true))
    ))
}

internal object WriteInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("track1", "Data for the first track.", Shape(Kind.STRING), required = false),
        Field("track2", "Data for the second track.", Shape(Kind.STRING), required = false),
        Field("timeoutMs", "Maximum time to wait for a swipe, in milliseconds.", Shape(Kind.INTEGER, minimum = 1.0, maximum = 120000.0), required = false),
        Field("track3", "Data for the third track.", Shape(Kind.STRING), required = false)
    ))
}

internal object WriteOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("status", "Device status.", Shape(Kind.STRING))
    ))
}

internal object WriteRawInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("track1", "Data for the first track.", Shape(Kind.STRING), required = false),
        Field("timeoutMs", "Maximum time to wait for a swipe, in milliseconds.", Shape(Kind.INTEGER, minimum = 1.0, maximum = 120000.0), required = false),
        Field("track2", "Data for the second track.", Shape(Kind.STRING), required = false),
        Field("track3", "Data for the third track.", Shape(Kind.STRING), required = false)
    ))
}

internal object WriteRawOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("status", "Device status.", Shape(Kind.STRING))
    ))
}

internal object EraseInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("tracks", "Track numbers to erase.", Shape(Kind.ARRAY, items = Shape(Kind.INTEGER, minimum = 1.0, maximum = 3.0), minItems = 1)),
        Field("timeoutMs", "Maximum time to wait for a swipe, in milliseconds.", Shape(Kind.INTEGER, minimum = 1.0, maximum = 120000.0), required = false)
    ))
}

internal object EraseOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("status", "Device status.", Shape(Kind.STRING))
    ))
}

internal object CancelOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("cancelled", "Whether a pending operation was cancelled.", Shape(Kind.BOOLEAN))
    ))
}

internal object SwipePayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("status", "Device status.", Shape(Kind.STRING)),
        Field("track1", "Data for the first track.", Shape(Kind.STRING, nullable = true)),
        Field("track2", "Data for the second track.", Shape(Kind.STRING, nullable = true)),
        Field("track3", "Data for the third track.", Shape(Kind.STRING, nullable = true))
    ))
}

internal object SetCoercivityInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("mode", "Coercivity setting (hi or lo).", Shape(Kind.STRING, allowedValues = listOf(JsonPrimitive("hi"),JsonPrimitive("lo"))))
    ))
}

internal object SetCoercivityOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("mode", "Coercivity setting (hi or lo).", Shape(Kind.STRING))
    ))
}

internal object GetCoercivityOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("mode", "Coercivity setting (hi or lo).", Shape(Kind.STRING, nullable = true))
    ), nullable = true)
}

internal object SetBpiInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("track1", "Bits per inch (75 or 210) for track 1.", Shape(Kind.INTEGER), required = false),
        Field("track2", "Bits per inch (75 or 210) for track 2.", Shape(Kind.INTEGER), required = false),
        Field("track3", "Bits per inch (75 or 210) for track 3.", Shape(Kind.INTEGER), required = false)
    ))
}

internal object SetBpiOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("track1", "Bits per inch (75 or 210) for track 1.", Shape(Kind.INTEGER), required = false),
        Field("track2", "Bits per inch (75 or 210) for track 2.", Shape(Kind.INTEGER), required = false),
        Field("track3", "Bits per inch (75 or 210) for track 3.", Shape(Kind.INTEGER), required = false)
    ))
}

internal object SetBpcInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("track1", "Bits per character for track 1.", Shape(Kind.INTEGER)),
        Field("track2", "Bits per character for track 2.", Shape(Kind.INTEGER)),
        Field("track3", "Bits per character for track 3.", Shape(Kind.INTEGER))
    ))
}

internal object SetBpcOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("track1", "Bits per character for track 1.", Shape(Kind.INTEGER)),
        Field("track2", "Bits per character for track 2.", Shape(Kind.INTEGER)),
        Field("track3", "Bits per character for track 3.", Shape(Kind.INTEGER))
    ))
}

internal object SetLeadingZerosInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("track13", "Leading zeros for tracks 1 and 3.", Shape(Kind.INTEGER)),
        Field("track2", "Data for the second track.", Shape(Kind.INTEGER))
    ))
}

internal object SetLeadingZerosOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("track13", "Leading zeros for tracks 1 and 3.", Shape(Kind.INTEGER)),
        Field("track2", "Data for the second track.", Shape(Kind.INTEGER))
    ))
}

internal object GetLeadingZerosOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("track13", "Leading zeros for tracks 1 and 3.", Shape(Kind.INTEGER)),
        Field("track2", "Data for the second track.", Shape(Kind.INTEGER))
    ))
}

internal object GetInfoOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("connected", "Whether the device is connected.", Shape(Kind.BOOLEAN)),
        Field("permission", "Whether USB permission has been granted.", Shape(Kind.BOOLEAN)),
        Field("model", "Reader model identifier.", Shape(Kind.STRING, nullable = true), required = false),
        Field("firmware", "Reader firmware revision.", Shape(Kind.STRING, nullable = true), required = false),
        Field("listening", "Background listening is enabled.", Shape(Kind.BOOLEAN))
    ))
}

internal object SetListeningInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enabled", "Enable background listening.", Shape(Kind.BOOLEAN))
    ))
}

internal object SetListeningOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("listening", "Background listening is enabled.", Shape(Kind.BOOLEAN))
    ))
}

internal object SetLedInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("led", "Select an indicator, all indicators or off.", Shape(Kind.STRING, allowedValues = listOf(JsonPrimitive("off"),JsonPrimitive("all"),JsonPrimitive("green"),JsonPrimitive("yellow"),JsonPrimitive("red"))))
    ))
}

internal object CommTestOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("ok", "Communication test result.", Shape(Kind.BOOLEAN))
    ))
}

internal object ResetInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("hard", "Perform a hardware reset.", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object AttachedPayload : ShapeProvider {
    override fun shape() = Shape()
}

internal object DetachedPayload : ShapeProvider {
    override fun shape() = Shape()
}
