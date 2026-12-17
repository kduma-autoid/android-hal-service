package dev.duma.android.hal.interfaces

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

val magneticCardReader = Contract(
    "magneticCardReader", "Magnetic Card Reader", "Magnetic stripe card reading, and writing where the reader supports it.", 1,
    isInterface = true,
    features = mapOf(
        "read" to "On-demand reads: the reader can be asked to wait for a swipe (passive readers only emit onSwipe).",
        "write" to "The device can encode magnetic stripe cards."
    ),
    methods = listOf(
        Command("magneticCardReader.getInfo", "Reader name and connection state.", "magneticCardReader",
            listOf(CommandExample("Example", Json.parseToJsonElement("{}").jsonObject,
                Json.parseToJsonElement("{\"name\":\"MSR605X\",\"connected\":true}"))),
            inputs = Shape(),
            outputs = Shape(fields = listOf(
                Field("name", "Device name.", Shape(Kind.STRING)),
                Field("connected", "Whether the device is connected.", Shape(Kind.BOOLEAN)),
                Field("model", "Reader model identifier.", Shape(Kind.STRING, nullable = true), required = false),
                Field("firmware", "Reader firmware revision.", Shape(Kind.STRING, nullable = true), required = false)
            ))),
        Command("magneticCardReader.read", "Wait (up to timeoutMs) for a card swipe and return its tracks. Also emitted as magneticCardReader.onSwipe.", "magneticCardReader",
            listOf(CommandExample("Example", Json.parseToJsonElement("{\"timeoutMs\":15000}").jsonObject,
                Json.parseToJsonElement("{\"track1\":\"B4111111111111111^DOE/JOHN^2512101123400001\",\"track2\":\"4111111111111111=25121011234000010001\",\"track3\":\"\"}"))),
            inputs = Shape(fields = listOf(
                Field("timeoutMs", "Maximum time to wait for a swipe, in milliseconds.", Shape(Kind.INTEGER, minimum = 1.0, maximum = 120000.0), required = false)
            )),
            outputs = Shape(fields = listOf(
                Field("track1", "Data for the first track.", Shape(Kind.STRING, nullable = true)),
                Field("track2", "Data for the second track.", Shape(Kind.STRING, nullable = true)),
                Field("track3", "Data for the third track.", Shape(Kind.STRING, nullable = true))
            )), feature = "read"),
        Command("magneticCardReader.cancel", "Abort a pending magneticCardReader.read / write.", "magneticCardReader",
            listOf(CommandExample("Example", Json.parseToJsonElement("{}").jsonObject,
                Json.parseToJsonElement("{\"cancelled\":true}"))),
            inputs = Shape(),
            outputs = Shape(fields = listOf(
                Field("cancelled", "Whether a pending operation was cancelled.", Shape(Kind.BOOLEAN))
            )), feature = "read"),
        Command("magneticCardReader.write", "Wait (up to timeoutMs) for a card swipe and encode the given tracks (data without sentinels).", "magneticCardReader",
            listOf(CommandExample("Example", Json.parseToJsonElement("{\"track1\":\"B4111111111111111^DOE/JOHN^2512101123400001\",\"track2\":\"4111111111111111=2512101\",\"timeoutMs\":15000}").jsonObject,
                Json.parseToJsonElement("{\"status\":\"ok\"}"))),
            inputs = Shape(fields = listOf(
                Field("track1", "Data for the first track.", Shape(Kind.STRING), required = false),
                Field("track2", "Data for the second track.", Shape(Kind.STRING), required = false),
                Field("timeoutMs", "Maximum time to wait for a swipe, in milliseconds.", Shape(Kind.INTEGER, minimum = 1.0, maximum = 120000.0), required = false),
                Field("track3", "Data for the third track.", Shape(Kind.STRING), required = false)
            )),
            outputs = Shape(fields = listOf(
                Field("status", "Device status.", Shape(Kind.STRING))
            )), feature = "write")
    ),
    events = listOf(
        Event("magneticCardReader.onSwipe", "A card was swiped and read. The emitting reader is carried in the event header (source), so clients can filter with magneticCardReader.onSwipe@<providerId>.", "magneticCardReader",
            Shape(fields = listOf(
                Field("track1", "Data for the first track.", Shape(Kind.STRING, nullable = true)),
                Field("track2", "Data for the second track.", Shape(Kind.STRING, nullable = true)),
                Field("track3", "Data for the third track.", Shape(Kind.STRING, nullable = true))
            )),
            listOf(EventExample("Example", Json.parseToJsonElement("{\"track1\":\"B4111111111111111^DOE/JOHN^2512101123400001\",\"track2\":\"4111111111111111=25121011234000010001\",\"track3\":\"\"}"))))
    ),
)
