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
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.ui.components.BrandTile
import dev.duma.android.hal.service.ui.components.CenteredColumn
import dev.duma.android.hal.service.ui.permissions.SetupPermission
import dev.duma.android.hal.service.ui.components.SectionHeader
import dev.duma.android.hal.service.ui.permissions.PermissionList
import dev.duma.android.hal.service.ui.settings.SettingsUiState
import dev.duma.android.hal.service.ui.settings.SetupProgress
import dev.duma.android.hal.service.ui.state.SetupRow

/** Remembers that the user saw (and finished or skipped) the first-launch setup. New UI only. */
object OnboardingPrefs {
    private const val FILE = "hal_ui"
    private const val KEY = "onboarding_done"
    private const val PROMPTS_STARTED = "onboarding_prompts_started"

    fun isDone(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY, false)

    /** Called on Main when the setup window first gains focus. A restored UI must not replay prompts. */
    fun claimPrompts(context: Context): Boolean {
        val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY, false) || prefs.getBoolean(PROMPTS_STARTED, false)) return false
        prefs.edit().putBoolean(PROMPTS_STARTED, true).apply()
        return true
    }

    /** Suppress onboarding in a device test. Restore even an absent key and leave the prompt claim untouched. */
    internal fun temporarilyDoneForTest(context: Context): () -> Unit {
        val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val previous = if (prefs.contains(KEY)) prefs.getBoolean(KEY, false) else null
        markDone(context)
        return {
            val editor = prefs.edit()
            if (previous == null) editor.remove(KEY) else editor.putBoolean(KEY, previous)
            editor.apply()
        }
    }

    fun markDone(context: Context) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY, true).apply()
    }
}

/**
 * First-launch setup allows skipping only optional permissions. Uses the same rows and states as
 * Settings -> Device setup, so a step turns into "Allowed" when the user returns from Android settings.
 */
@Composable
fun OnboardingScreen(
    state: SettingsUiState,
    onSetup: (SetupRow) -> Unit,
    onSkip: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    onHowTo: ((SetupRow) -> Unit)? = null,
) {
    val progress = state.setupProgress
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
                    TextButton(
                        onClick = onSkip,
                        modifier = Modifier.heightIn(min = 48.dp),
                        enabled = progress == SetupProgress.OptionalMissing,
                    ) { Text(stringResource(R.string.permission_skip)) }
                    Box(Modifier.weight(1f))
                    Button(
                        onClick = onDone,
                        modifier = Modifier.heightIn(min = 48.dp),
                        enabled = progress == SetupProgress.Complete,
                    ) { Text(stringResource(R.string.onboarding_done)) }
                }
            }
        },
    ) { pad ->
        CenteredColumn(560.dp, Modifier.padding(pad)) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                BrandTile(size = 72.dp)
                Text(stringResource(R.string.onboarding_title), modifier = Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                Text(
                    stringResource(R.string.onboarding_intro),
                    modifier = Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                )
                if (progress == SetupProgress.Preparing) {
                    Text(
                        stringResource(R.string.onboarding_preparing),
                        Modifier.padding(horizontal = 24.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center,
                    )
                }
                Column {
                    SectionHeader(stringResource(R.string.app_name), top = 12.dp)
                    for (ui in state.rows) key(ui.row) {
                        SetupPermission(ui, state, onSetup, onHowTo)
                    }
                    PermissionList(state.permissions, hostSectionOpen = true)
                }
            }
        }
    }
}
