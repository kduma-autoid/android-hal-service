package dev.duma.android.hal.service.ui.onboarding

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.ui.components.BrandTile
import dev.duma.android.hal.service.ui.components.CenteredColumn
import dev.duma.android.hal.service.ui.components.Status
import dev.duma.android.hal.service.ui.components.StatusLabel
import dev.duma.android.hal.service.ui.settings.SettingsUiState
import dev.duma.android.hal.service.ui.settings.SetupStatus
import dev.duma.android.hal.service.ui.state.SetupRow

/** Remembers that the user saw (and finished or skipped) the first-launch setup. New UI only. */
object OnboardingPrefs {
    private const val FILE = "hal_ui"
    private const val KEY = "onboarding_done"

    fun isDone(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun markDone(context: Context) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY, true).apply()
    }
}

/**
 * First-launch setup (spec 6.13): one list of steps, skippable. Uses the same rows and states as
 * Settings -> Device setup, so a step turns into "Allowed" when the user returns from Android settings.
 */
@Composable
fun OnboardingScreen(
    state: SettingsUiState,
    onSetup: (SetupRow) -> Unit,
    onSkip: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val anyMissing = listOfNotNull(state.notifications, state.overlay).any { it.status != SetupStatus.Granted }
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surface,
        bottomBar = {
            // The Sunmi taskbar is a window of its own over the bottom strip: keep the buttons above it.
            CenteredColumn(560.dp, Modifier.navigationBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onSkip, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.onboarding_skip)) }
                    Box(Modifier.weight(1f))
                    Button(onClick = onDone, Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(if (anyMissing) R.string.onboarding_continue else R.string.onboarding_done))
                    }
                }
            }
        },
    ) { pad ->
        CenteredColumn(560.dp, Modifier.padding(pad)) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                BrandTile(size = 72.dp)
                Text(stringResource(R.string.onboarding_title), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                Text(
                    stringResource(R.string.onboarding_intro),
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                )
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column {
                        state.notifications?.let {
                            Step(Icons.Outlined.Notifications, stringResource(R.string.settings_notifications_title), stringResource(R.string.onboarding_notifications_body), it.status, R.string.settings_state_allowed, R.string.settings_action_allow, true) { onSetup(SetupRow.Notifications) }
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        }
                        Step(Icons.Outlined.Layers, stringResource(R.string.settings_overlay_title), stringResource(R.string.onboarding_overlay_body), state.overlay.status, R.string.settings_state_allowed, R.string.settings_action_allow, true) { onSetup(SetupRow.Overlay) }
                        state.keyboardFilter?.let {
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                            Step(Icons.Outlined.Keyboard, stringResource(R.string.onboarding_keyboard_title), stringResource(R.string.onboarding_keyboard_body), it.status, R.string.settings_state_on, R.string.onboarding_action_set_up, false) { onSetup(SetupRow.KeyboardFilter) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Step(
    icon: ImageVector,
    title: String,
    body: String,
    status: SetupStatus,
    okText: Int,
    action: Int,
    tonal: Boolean,
    onClick: () -> Unit,
) {
    val label = stringResource(action)
    // Compact width: the button goes under the text so the text keeps the full width (spec 6.13 wireframe).
    val button = @Composable {
        val m = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "$label: $title" }
        if (tonal) FilledTonalButton(onClick, m) { Text(label) } else OutlinedButton(onClick, m) { Text(label) }
    }
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { Icon(icon, null) },
        headlineContent = { Text(title) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(body)
                if (status != SetupStatus.Granted) button()
            }
        },
        trailingContent = { if (status == SetupStatus.Granted) StatusLabel(Status.Ok, stringResource(okText)) },
    )
}
