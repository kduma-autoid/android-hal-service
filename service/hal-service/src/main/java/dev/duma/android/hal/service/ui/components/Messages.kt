package dev.duma.android.hal.service.ui.components

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import dev.duma.android.hal.service.R

/** Shows a one-off message (snackbar) from anywhere below the shell. A no-op outside it, e.g. in previews. */
val LocalShowMessage = compositionLocalOf<(String) -> Unit> { {} }

/**
 * Clipboard copy for [CopyableRow]/[CodeBlock]: Android 13+ shows its own confirmation, so only older
 * versions get a "Copied" snackbar (spec 6.1).
 */
@Composable
fun rememberCopyWithMessage(): (String) -> Unit {
    val copy = rememberCopyToClipboard()
    val show = LocalShowMessage.current
    val copied = stringResource(R.string.shell_copied)
    return remember(copy, show, copied) {
        { text: String ->
            copy(text)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) show(copied)
        }
    }
}
