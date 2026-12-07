@file:OptIn(ExperimentalMaterial3Api::class)

package dev.duma.android.hal.service.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.contract.KeyboardFilter
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.ui.components.CodeBlock
import dev.duma.android.hal.service.ui.components.CopyableRow
import dev.duma.android.hal.service.ui.components.rememberCopyWithMessage
import dev.duma.android.hal.service.ui.state.SetupRow

/** The adb command that grants [row] without the Android settings screen (improvement #4). Unverified on target devices. */
fun adbCommand(row: SetupRow, pkg: String): String = when (row) {
    SetupRow.Overlay -> "adb shell appops set $pkg SYSTEM_ALERT_WINDOW allow"
    SetupRow.Notifications -> "adb shell pm grant $pkg android.permission.POST_NOTIFICATIONS"
    SetupRow.KeyboardFilter ->
        "adb shell settings put secure enabled_accessibility_services $pkg/${KeyboardFilter.SERVICE_CLASS_NAME}\n" +
            "adb shell settings put secure accessibility_enabled 1"
}

/** "How to turn it on" as a bottom sheet (max 640dp wide). */
@Composable
fun HowToSheet(row: SetupRow, packageName: String, onDismiss: () -> Unit, onTryAgain: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetMaxWidth = 640.dp) {
        HowToContent(row, packageName, onTryAgain)
    }
}

@Composable
fun HowToContent(row: SetupRow, packageName: String, onTryAgain: () -> Unit, modifier: Modifier = Modifier) {
    val copy = rememberCopyWithMessage()
    val title = when (row) {
        SetupRow.Overlay -> R.string.help_overlay_title
        SetupRow.Notifications -> R.string.help_notifications_title
        SetupRow.KeyboardFilter -> R.string.help_keyboard_title
    }
    Column(
        modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(top = 12.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(title), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.help_intro), style = MaterialTheme.typography.bodyMedium)
        CodeBlock(stringResource(R.string.help_command), adbCommand(row, packageName), onCopy = copy)
        if (row == SetupRow.KeyboardFilter) {
            Text(
                stringResource(R.string.help_keyboard_note),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        CopyableRow(stringResource(R.string.help_package), packageName, Modifier.widthIn(max = 640.dp), onCopy = copy)
        TextButton(onClick = onTryAgain) { Text(stringResource(R.string.help_try_again)) }
    }
}
