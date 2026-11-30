package dev.duma.android.hal.service.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Scale
import androidx.compose.material.icons.outlined.Schema
import androidx.compose.material.icons.outlined.Science
import androidx.compose.ui.graphics.vector.ImageVector

/** interfaceId -> device icon (fable-v2.md 0.2); unknown interfaces get `schema`. */
fun deviceIcon(interfaceId: String): ImageVector = when (interfaceId) {
    "printer" -> Icons.Outlined.Print
    "barcodeScanner" -> Icons.Outlined.QrCodeScanner
    "magneticCardReader" -> Icons.Outlined.CreditCard
    "scale" -> Icons.Outlined.Scale
    "light" -> Icons.Outlined.Lightbulb
    "demo" -> Icons.Outlined.Science
    else -> Icons.Outlined.Schema
}
