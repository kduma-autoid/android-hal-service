package dev.duma.android.hal.service.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Error
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import dev.duma.android.hal.service.ui.theme.HalTheme

/** Semantic state of a label or banner. Colour is never the only carrier: each status has its own icon. */
enum class Status { Ok, Warning, Error, Neutral, Info }

data class StatusColors(val container: Color, val content: Color)

@Composable
fun statusColors(status: Status): StatusColors {
    val hal = HalTheme.colors
    val scheme = MaterialTheme.colorScheme
    return when (status) {
        Status.Ok -> StatusColors(hal.successContainer, hal.onSuccessContainer)
        Status.Warning -> StatusColors(hal.warningContainer, hal.onWarningContainer)
        Status.Error -> StatusColors(scheme.errorContainer, scheme.onErrorContainer)
        Status.Neutral -> StatusColors(scheme.surfaceContainerHighest, scheme.onSurfaceVariant)
        Status.Info -> StatusColors(scheme.secondaryContainer, scheme.onSecondaryContainer)
    }
}

fun defaultStatusIcon(status: Status): ImageVector = when (status) {
    Status.Ok -> Icons.Outlined.CheckCircle
    Status.Warning -> Icons.Outlined.Warning
    Status.Error -> Icons.Outlined.Error
    Status.Neutral -> Icons.Outlined.StopCircle
    Status.Info -> Icons.Outlined.Info
}
