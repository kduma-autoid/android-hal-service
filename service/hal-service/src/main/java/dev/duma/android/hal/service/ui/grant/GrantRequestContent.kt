package dev.duma.android.hal.service.ui.grant

import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AllInclusive
import androidx.compose.material.icons.outlined.Help
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.NativeKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.auth.GrantDecision
import dev.duma.android.hal.service.ui.components.Banner
import dev.duma.android.hal.service.ui.components.IconCircle
import dev.duma.android.hal.service.ui.components.Status
import dev.duma.android.hal.service.ui.components.StatusLabel
import dev.duma.android.hal.service.ui.components.deviceIcon
import dev.duma.android.hal.service.ui.theme.HalTheme
import dev.duma.android.hal.service.ui.theme.HalType
import kotlinx.coroutines.delay

/** The allow buttons ignore taps for this long after the dialog appears (protects against a tap "in flight"). */
const val GRANT_ARM_DELAY_MS = 800L

/** M3 dialog scrim (scrim colour at 32%); the overlay window applies the same amount as window dim. */
const val GRANT_SCRIM_ALPHA = 0.32f

private val MaxDialogWidth = 560.dp
private val ShortScreenHeight = 480.dp

/**
 * The access request dialog (spec 6.10): who asks, for what, how long is left, and three actions.
 * Stateless: [state] in, [onDecision] out; the host (Activity today, overlay window later) owns the result.
 *
 * Keyboard (#6): initial focus is the title, hardware Enter/centre/Space is gated by [ConfirmKeyGate]
 * (never confirms without a deliberate navigation first). Back is the host's business (Activity: deny).
 *
 * @param nowMs clock for the countdown; tests and previews inject a fixed one.
 * @param live false freezes the countdown at [nowMs] (no per-frame loop), for deterministic screenshots.
 * @param armDelayMs how long the allow buttons stay disabled.
 * @param drawScrim false when the host window dims what is behind it itself (the overlay window, FLAG_DIM_BEHIND).
 */
@Composable
fun GrantRequestContent(
    state: GrantRequestUiState,
    onDecision: (GrantDecision) -> Unit,
    modifier: Modifier = Modifier,
    nowMs: () -> Long = System::currentTimeMillis,
    live: Boolean = true,
    armDelayMs: Long = GRANT_ARM_DELAY_MS,
    keyGate: ConfirmKeyGate = remember { ConfirmKeyGate() },
    drawScrim: Boolean = true,
) {
    var remainingMs by remember(state.deadlineMs) { mutableLongStateOf((state.deadlineMs - nowMs()).coerceAtLeast(0)) }
    val seconds by remember { derivedStateOf { ((remainingMs + 999) / 1000).toInt() } }
    if (live) {
        // Ticks only while the host is RESUMED (nothing runs for a paused Activity) and at ~5 Hz instead of once
        // per frame: the bar needs no more, and a per-frame loop keeps the window busy so UiAutomator never idles.
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(state.deadlineMs, lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    remainingMs = (state.deadlineMs - nowMs()).coerceAtLeast(0)
                    if (remainingMs <= 0) break
                    delay(COUNTDOWN_TICK_MS)
                }
            }
        }
    }

    var armed by remember { mutableStateOf(armDelayMs <= 0) }
    if (!armed) LaunchedEffect(Unit) { delay(armDelayMs); armed = true }

    // Announce the time left twice (30 s, 10 s) instead of every second (spec 6.10, accessibility).
    val view = LocalView.current
    val announcement = stringResource(R.string.grant_countdown, seconds)
    if (live) {
        LaunchedEffect(seconds) {
            @Suppress("DEPRECATION")
            if (seconds == 30 || seconds == 10) view.announceForAccessibility(announcement)
        }
    }

    val haptic = LocalHapticFeedback.current
    var decided by remember { mutableStateOf(false) }
    val decide: (GrantDecision) -> Unit = { decision ->
        if (!decided) {
            decided = true
            if (Build.VERSION.SDK_INT >= 34) {
                haptic.performHapticFeedback(if (decision == GrantDecision.Deny) HapticFeedbackType.Reject else HapticFeedbackType.Confirm)
            }
            onDecision(decision)
        }
    }

    val titleFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { titleFocus.requestFocus() } }

    val paneTitle = stringResource(R.string.grant_pane_title)
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .then(if (drawScrim) Modifier.background(Color.Black.copy(alpha = GRANT_SCRIM_ALPHA)) else Modifier)
            .onPreviewKeyEvent { event ->
                // Only hardware keys arrive here; touch is unaffected.
                val native: NativeKeyEvent = event.nativeKeyEvent
                keyGate.consume(
                    native.keyCode,
                    isDown = event.type == KeyEventType.KeyDown,
                    isRepeat = native.repeatCount > 0,
                    nowMs = native.eventTime.takeIf { it > 0 } ?: System.currentTimeMillis(),
                )
            }
            .safeDrawingPadding(),
        contentAlignment = Alignment.Center,
    ) {
        val shortScreen = maxHeight < ShortScreenHeight
        Surface(
            Modifier
                .padding(horizontal = 24.dp, vertical = 16.dp)
                .widthIn(min = 280.dp, max = MaxDialogWidth)
                .heightIn(max = maxHeight - 32.dp)
                .semantics { this.paneTitle = paneTitle },
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
        ) {
            Column {
                val urgent = seconds <= 10
                LinearProgressIndicator(
                    progress = { (remainingMs.toFloat() / state.totalMs).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    color = if (urgent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
                // Who and what scrolls on short screens; the countdown and the actions stay pinned below it.
                Column(
                    Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(start = 24.dp, end = 24.dp, top = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ClientIcon(state)
                    Text(
                        stringResource(R.string.grant_title, state.name),
                        Modifier.focusRequester(titleFocus).focusable().semantics { heading() },
                        style = MaterialTheme.typography.headlineSmall,
                        textAlign = TextAlign.Center,
                    )
                    state.identity?.let {
                        Text(it, style = HalType.monoBody, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    }
                    state.clientId?.let {
                        Text(
                            stringResource(R.string.grant_client_id, it),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                    RiskBanner(state.risk)
                    PermissionList(state)
                }
                Column(
                    Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        stringResource(R.string.grant_countdown, seconds),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (urgent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Actions(state, armed, shortScreen, decide)
                }
            }
        }
    }
}

@Composable
private fun ClientIcon(state: GrantRequestUiState) {
    when (state.kind) {
        ClientKind.Unknown -> IconCircle(
            Icons.Outlined.Help,
            container = MaterialTheme.colorScheme.errorContainer,
            content = MaterialTheme.colorScheme.onErrorContainer,
        )
        ClientKind.Web -> IconCircle(Icons.Outlined.Language)
        ClientKind.App -> if (state.appIcon != null) {
            Image(state.appIcon, null, Modifier.size(40.dp))
        } else {
            Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.tertiaryContainer, CircleShape), Alignment.Center) {
                Text(
                    state.name.firstOrNull()?.uppercase().orEmpty(),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
        }
    }
}

@Composable
private fun RiskBanner(risk: GrantRisk) {
    when (risk) {
        GrantRisk.Unknown -> Banner(Status.Error, stringResource(R.string.grant_unknown_title), stringResource(R.string.grant_unknown_body))
        GrantRisk.FullAccess -> Banner(Status.Warning, stringResource(R.string.grant_full_title), stringResource(R.string.grant_full_body))
        GrantRisk.Unencrypted -> Banner(Status.Warning, stringResource(R.string.grant_unencrypted_title), stringResource(R.string.grant_unencrypted_body))
        GrantRisk.None -> Unit
    }
}

@Composable
private fun PermissionList(state: GrantRequestUiState) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            stringResource(R.string.grant_list_label),
            Modifier.padding(bottom = 4.dp),
            style = MaterialTheme.typography.labelLarge,
        )
        if (state.rows.isEmpty()) {
            Text(
                stringResource(R.string.grant_basic_only),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState())) {
            state.rows.forEach { PermissionRow(it) }
        }
    }
}

@Composable
private fun PermissionRow(row: GrantPermissionRow) {
    val name = when {
        row.isEverything -> stringResource(R.string.grant_everything)
        row.nameRes != null -> stringResource(row.nameRes)
        else -> row.name.orEmpty()
    }
    var expanded by remember { mutableStateOf(false) }
    val collapsible = !row.isEverything && !row.allMethods && row.permissions.size > MAX_COLLAPSED
    val shown = if (collapsible && !expanded) row.permissions.take(MAX_COLLAPSED) else row.permissions
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = {
            Icon(
                if (row.isEverything) Icons.Outlined.AllInclusive else deviceIcon(row.interfaceId.orEmpty()),
                null,
                tint = if (row.isEverything) HalTheme.colors.warning else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        headlineContent = { Text(name) },
        supportingContent = {
            when {
                row.isEverything -> Text(stringResource(R.string.grant_everything_body))
                row.allMethods -> Text(stringResource(R.string.grant_all_methods))
                else -> Column {
                    Text(shown.joinToString(", "), style = HalType.monoSmall)
                    if (collapsible) {
                        TextButton(
                            onClick = { expanded = !expanded },
                            contentPadding = ButtonDefaults.TextButtonContentPadding,
                        ) {
                            Text(
                                if (expanded) stringResource(R.string.grant_less)
                                else stringResource(R.string.grant_more, row.permissions.size - MAX_COLLAPSED),
                            )
                        }
                    }
                }
            }
        },
        trailingContent = if (row.isSuper) {
            { StatusLabel(Status.Info, stringResource(R.string.grant_super)) }
        } else null,
    )
}

private const val MAX_COLLAPSED = 2
private const val COUNTDOWN_TICK_MS = 200L

@Composable
private fun Actions(
    state: GrantRequestUiState,
    armed: Boolean,
    shortScreen: Boolean,
    decide: (GrantDecision) -> Unit,
) {
    val today: @Composable (Modifier) -> Unit = { m ->
        FilledTonalButton({ decide(GrantDecision.AllowDay) }, m.heightIn(min = 48.dp), enabled = armed) {
            ButtonText(stringResource(R.string.grant_allow_today))
        }
    }
    val always: @Composable (Modifier) -> Unit = { m ->
        if (state.demoteAlways) {
            TextButton({ decide(GrantDecision.AllowPermanent) }, m.heightIn(min = 48.dp), enabled = armed) {
                ButtonText(stringResource(R.string.grant_allow_always))
            }
        } else {
            FilledTonalButton({ decide(GrantDecision.AllowPermanent) }, m.heightIn(min = 48.dp), enabled = armed) {
                ButtonText(stringResource(R.string.grant_allow_always))
            }
        }
    }
    val deny: @Composable (Modifier) -> Unit = { m ->
        OutlinedButton({ decide(GrantDecision.Deny) }, m.heightIn(min = 48.dp)) {
            ButtonText(stringResource(R.string.grant_deny))
        }
    }
    if (shortScreen) {
        // Landscape on a short screen (< 480dp): one row, refusal on the left, consent on the right.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            deny(Modifier.weight(1f))
            always(Modifier.weight(1f))
            today(Modifier.weight(1f))
        }
    } else {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            today(Modifier.fillMaxWidth())
            // Demoted: a plain text button, not full width (spec 6.10).
            always(if (state.demoteAlways) Modifier else Modifier.fillMaxWidth())
            deny(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun ButtonText(text: String) = Text(text, maxLines = 2, textAlign = TextAlign.Center)
