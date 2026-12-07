package dev.duma.android.hal.service.ui.hardware

import android.content.Context
import dev.duma.android.hal.service.R

/**
 * Display name of an interface ("printer" -> "Printer"). Known interfaces have translatable names; others
 * fall back to the definer plugin's name without its "[Interface]" prefix, then to the raw id.
 */
fun interface InterfaceNamer {
    fun name(interfaceId: String, definerName: String?): String

    /**
     * Short summary of an interface. Known interfaces have translatable summaries; others use the
     * contract's own [contractDescription] (English, as the definer wrote it), or none.
     */
    fun description(interfaceId: String, contractDescription: String?): String? = contractDescription

    companion object {
        /** No resources: the definer's name or the id. For tests and previews without Android. */
        val Raw = InterfaceNamer { id, definer -> fallback(id, definer) }

        internal fun fallback(interfaceId: String, definerName: String?): String =
            definerName?.removePrefix("[Interface]")?.trim()?.takeIf { it.isNotEmpty() } ?: interfaceId

        /** Resource id of the name of a known interface, or null. */
        fun knownNameRes(interfaceId: String): Int? = when (interfaceId) {
            "printer" -> R.string.hw_interface_printer
            "barcodeScanner" -> R.string.hw_interface_barcode_scanner
            "magneticCardReader" -> R.string.hw_interface_magnetic_card_reader
            "scale" -> R.string.hw_interface_scale
            "light" -> R.string.hw_interface_light
            "demo" -> R.string.hw_interface_demo
            else -> null
        }

        /** Resource id of the summary of a known interface, or null. */
        fun knownDescriptionRes(interfaceId: String): Int? = when (interfaceId) {
            "printer" -> R.string.hw_interface_printer_description
            "barcodeScanner" -> R.string.hw_interface_barcode_scanner_description
            "magneticCardReader" -> R.string.hw_interface_magnetic_card_reader_description
            "scale" -> R.string.hw_interface_scale_description
            "light" -> R.string.hw_interface_light_description
            "demo" -> R.string.hw_interface_demo_description
            else -> null
        }
    }
}

/** [InterfaceNamer] over string resources; resolves on each call so it follows the current locale. */
class ResourceInterfaceNamer(private val context: Context) : InterfaceNamer {
    override fun name(interfaceId: String, definerName: String?): String =
        InterfaceNamer.knownNameRes(interfaceId)?.let(context::getString) ?: InterfaceNamer.fallback(interfaceId, definerName)

    override fun description(interfaceId: String, contractDescription: String?): String? =
        InterfaceNamer.knownDescriptionRes(interfaceId)?.let(context::getString) ?: contractDescription
}
