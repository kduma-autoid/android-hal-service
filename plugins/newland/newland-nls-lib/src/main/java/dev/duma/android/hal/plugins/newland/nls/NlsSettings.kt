package dev.duma.android.hal.plugins.newland.nls

import dev.duma.android.hal.plugins.common.usbscanner.JsonParams
import dev.duma.android.hal.plugins.common.usbscanner.ScannerOption
import dev.duma.android.hal.plugins.common.usbscanner.ScannerOptionTable
import dev.duma.android.hal.plugins.common.usbscanner.factoryValues
import dev.duma.android.hal.plugins.common.usbscanner.parseOptions
import dev.duma.android.hal.plugins.newland.nls.NlsProtocol.Key
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Every setting HAL may write on one Newland model, and nothing else: its symbology switches, per-symbology options and
 * the [NlsControl] keys the driver itself uses ([control]). Writes are always temporary (`#`).
 */
open class NlsSettings(
    /** Symbology name of the `barcodeScanner` interface → its enable switch, and whether it is on from the factory. */
    val symbologies: Map<String, Pair<Key, Boolean>>,
    val options: ScannerOptionTable<Key>,
    /** The driver's own keys this model may write, with the values allowed. */
    val control: Map<Key, (Int) -> Boolean> = NlsControl.allowed,
) {
    /** What [parseSymbologies] takes and what reading returns, as a scanner with its factory settings has it. */
    val factorySymbologies: JsonObject get() = JsonObject(symbologies.mapValues { JsonPrimitive(it.value.second) })

    val factoryOptions: JsonObject get() = options.factoryValues()

    fun parseSymbologies(params: JsonObject): Map<Key, Int> {
        require(params.isNotEmpty()) { "At least one setting is required" }
        JsonParams.checkKeys(params, symbologies.keys)
        return params.keys.associate { symbologies.getValue(it).first to if (JsonParams.boolean(params, it)) 1 else 0 }
    }

    fun parseOptions(params: JsonObject): Map<Key, Int> = options.parseOptions(params)

    /** Throws [IllegalArgumentException] unless every value may be written; the same check guards every write path. */
    fun validateWrites(values: Map<Key, Int>): Map<Key, Int> {
        require(values.isNotEmpty()) { "At least one setting is required" }
        for ((key, value) in values) require(isAllowed(key, value)) { "Setting $key=$value is not writable" }
        return values
    }

    private fun isAllowed(key: Key, value: Int): Boolean {
        control[key]?.let { return it(value) }
        if (symbologies.values.any { it.first == key }) return value in 0..1
        val option = options.values.flatMap { it.values }.firstOrNull { it.id == key } ?: return false
        return value in option.wireValues
    }

    /** Every key HAL may write; for tests and for reading their values back. */
    val writableKeys: Set<Key>
        get() = control.keys + symbologies.values.map { it.first } + options.values.flatMap { it.values }.map { it.id }

    /** Option encodings Newland firmware shares across models. */
    companion object {
        /** A check digit stored as 1 (not sent) or 2 (sent). */
        fun transmitCheckDigit(name: String, factory: Boolean = true) = ScannerOption.switch(Key.of(name), factory, off = 1, on = 2)

        fun switch(name: String, factory: Boolean = false) = ScannerOption.switch(Key.of(name), factory)

        /** 0: not checked; 1: checked, then dropped; 2: checked and sent. */
        fun checkDigit(name: String, factory: String = "none") =
            ScannerOption.choice(Key.of(name), linkedMapOf("none" to 0, "verify" to 1, "verifyAndTransmit" to 2), factory)

        /** What precedes the digits of a UPC code: nothing, its number system, or country and system. */
        fun preamble(name: String, factory: String = "system") =
            ScannerOption.choice(Key.of(name), linkedMapOf("none" to 0, "system" to 1, "country" to 2), factory)
    }
}

/** Settings the driver writes itself, with the values it may write. */
object NlsControl {
    val SCAN_MODE = Key.of("SCNMOD")
    val TRIGGER = Key.of("SCNTRG")
    val SESSION_TIMEOUT = Key.of("ORTSET")
    val AIM_ID = Key.of("AIDENA")
    val GOOD_READ_BEEP = Key.of("GRBENA")
    /** Do not report the same code again while it stays in view (factory: on, 300 ms, renewed while seen). */
    val REREAD_TIMEOUT = Key.of("RRDENA")
    /**
     * Read Barcode On/Off: 0 keeps the scanner from reading at all, its own trigger button included. Not in [allowed]:
     * a model that uses it adds it to its [NlsSettings.control].
     */
    val READING = Key.of("SCNENA")

    const val MODE_LEVEL = 0
    const val MODE_SENSE = 2
    const val MODE_CONTINUOUS = 3

    /** Session time limit in ms; 0 is none. */
    const val NO_TIMEOUT = 0
    const val MAX_TIMEOUT = 3_600_000

    val allowed: Map<Key, (Int) -> Boolean> = mapOf(
        SCAN_MODE to { it in setOf(MODE_LEVEL, MODE_SENSE, MODE_CONTINUOUS) },
        TRIGGER to { it in 0..1 },
        SESSION_TIMEOUT to { it in 0..MAX_TIMEOUT },
        AIM_ID to { it in 0..1 },
        GOOD_READ_BEEP to { it in 0..1 },
        REREAD_TIMEOUT to { it in 0..1 },
    )
}
