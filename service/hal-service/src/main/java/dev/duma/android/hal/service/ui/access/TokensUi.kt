@file:OptIn(ExperimentalMaterial3Api::class)

package dev.duma.android.hal.service.ui.access

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AllInclusive
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.KeyOff
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.ui.components.Banner
import dev.duma.android.hal.service.ui.components.CopyableRow
import dev.duma.android.hal.service.ui.components.EmptyState
import dev.duma.android.hal.service.ui.components.IconCircle
import dev.duma.android.hal.service.ui.components.SectionHeader
import dev.duma.android.hal.service.ui.components.ServiceStoppedState
import dev.duma.android.hal.service.ui.components.Status
import dev.duma.android.hal.service.ui.components.StatusLabel
import dev.duma.android.hal.service.ui.components.rememberCopyWithMessage
import dev.duma.android.hal.service.ui.shell.LocalComfortable
import dev.duma.android.hal.service.ui.theme.HalType

private fun ClientTypeUi.icon(): ImageVector = when (this) {
    ClientTypeUi.Android -> Icons.Outlined.Android
    ClientTypeUi.Web -> Icons.Outlined.Language
    ClientTypeUi.Service -> Icons.Outlined.Dns
}

@Composable
private fun ClientTypeUi.label() = stringResource(
    when (this) {
        ClientTypeUi.Android -> R.string.access_type_android
        ClientTypeUi.Web -> R.string.access_type_web
        ClientTypeUi.Service -> R.string.access_type_service
    },
)

@Composable
private fun expiryText(t: TokenUi): String = when (val e = t.expiry) {
    ExpiryUi.Never -> stringResource(R.string.access_never_expires)
    is ExpiryUi.In -> stringResource(R.string.access_expires_in, durationText(e.unit, e.amount))
}

/** Second supporting line of a token row: "3 permissions · Expires in 21 h". */
@Composable
private fun summaryText(t: TokenUi): String {
    val expiry = expiryText(t)
    return when {
        t.fullAccess -> expiry
        t.serviceMethodsOnly -> stringResource(R.string.access_join, stringResource(R.string.access_service_only), expiry)
        else -> stringResource(R.string.access_join, pluralStringResource(R.plurals.access_permissions_count, t.permissions.size, t.permissions.size), expiry)
    }
}

/** The token list; [selected] is highlighted on wide windows ([inset] rounds the highlight). */
@Composable
fun TokenList(
    state: TokensUiState,
    selected: Long?,
    inset: Boolean,
    callbacks: AccessCallbacks,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize()) {
        when (state) {
            TokensUiState.Loading -> Unit
            TokensUiState.ServiceStopped -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                ServiceStoppedState(callbacks.onStart, body = stringResource(R.string.access_tokens_stopped_body))
            }
            is TokensUiState.Ready ->
                if (state.items.isEmpty()) Box(Modifier.fillMaxSize(), Alignment.Center) {
                    EmptyState(Icons.Outlined.Key, stringResource(R.string.access_tokens_empty_title), stringResource(R.string.access_tokens_empty_body))
                } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
                    items(state.items, key = { it.id }) { t ->
                        TokenRow(t, selected = t.id == selected, inset = inset, callbacks = callbacks)
                    }
                }
        }
    }
}

/**
 * One token. Swiping from the end opens the revoke confirmation and snaps back (it never revokes by
 * itself); the same action is a TalkBack custom action and the Revoke button of the detail (spec 6.7).
 */
@Composable
private fun TokenRow(t: TokenUi, selected: Boolean, inset: Boolean, callbacks: AccessCallbacks) {
    val onRevoke by rememberUpdatedState { callbacks.onRevoke(t.id) }
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = {
            if (it == SwipeToDismissBoxValue.EndToStart) onRevoke()
            false
        },
    )
    val revokeAction = stringResource(R.string.access_revoke)
    val shape = if (inset) MaterialTheme.shapes.large else androidx.compose.ui.graphics.RectangleShape
    val full = stringResource(R.string.access_full_access)
    val spoken = buildString {
        append(t.name).append(", ").append(t.type.label()).append(", ").append(t.identity.orEmpty()).append(", ").append(summaryText(t))
        if (t.fullAccess) append(", ").append(full)
    }
    SwipeToDismissBox(
        state = state,
        modifier = (if (inset) Modifier.padding(horizontal = 8.dp) else Modifier).clip(shape),
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            if (state.dismissDirection == SwipeToDismissBoxValue.EndToStart) Row(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.access_revoke_short), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.labelLarge)
                Icon(Icons.Outlined.KeyOff, null, tint = MaterialTheme.colorScheme.onErrorContainer)
            }
        },
    ) {
        Surface(color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface) {
            ListItem(
                modifier = Modifier
                    .defaultMinSize(minHeight = if (LocalComfortable.current) 72.dp else 56.dp)
                    .clickable(onClickLabel = stringResource(R.string.access_open_token)) { callbacks.onOpenToken(t.id) }
                    .semantics(mergeDescendants = true) {
                        contentDescription = spoken
                        customActions = listOf(CustomAccessibilityAction(revokeAction) { onRevoke(); true })
                    },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                leadingContent = {
                    IconCircle(
                        t.type.icon(),
                        container = if (selected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.secondaryContainer,
                    )
                },
                headlineContent = { Text(t.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                supportingContent = {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (t.identity != null) Text(t.identity, style = HalType.monoSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(summaryText(t))
                        if (t.fullAccess) {
                            StatusLabel(Status.Warning, full, icon = Icons.Outlined.AllInclusive, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                },
            )
        }
    }
}

@Composable
fun RevokeButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.defaultMinSize(minHeight = if (LocalComfortable.current) 56.dp else 40.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
    ) {
        Icon(Icons.Outlined.KeyOff, null, Modifier.padding(end = 8.dp))
        Text(stringResource(R.string.access_revoke))
    }
}

@Composable
private fun grantedByText(by: GrantedByUi): String = when (by) {
    GrantedByUi.Person -> stringResource(R.string.access_by_person)
    is GrantedByUi.ServiceKey ->
        if (by.subject != null) stringResource(R.string.access_by_service_key, by.subject) else stringResource(R.string.access_by_service_key_plain)
    is GrantedByUi.DeviceKey ->
        if (by.subject != null) stringResource(R.string.access_by_device_key_subject, by.subject) else stringResource(R.string.access_by_device_key)
    is GrantedByUi.Other -> stringResource(R.string.access_by_other, by.raw)
}

/**
 * Token detail (spec 6.7). In a pane ([titleInPane]) the name is a heading with the Revoke button beside it;
 * on its own screen the app bar has the name and Revoke is the last item.
 */
@Composable
fun TokenDetailContent(token: TokenUi, onRevoke: () -> Unit, modifier: Modifier = Modifier, titleInPane: Boolean) {
    val copy = rememberCopyWithMessage()
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        if (titleInPane) item {
            Row(Modifier.padding(16.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(token.name, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                RevokeButton(onRevoke, Modifier.padding(start = 16.dp))
            }
        }
        if (token.fullAccess) item {
            Banner(
                Status.Warning, stringResource(R.string.access_full_title), stringResource(R.string.access_full_body),
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp), icon = Icons.Outlined.AllInclusive,
            )
        }
        item { SectionHeader(stringResource(R.string.access_section_client)) }
        item { Field(stringResource(R.string.access_field_type), token.type.label()) }
        token.identity?.let { id ->
            item { CopyableRow(stringResource(if (token.identityIsOrigin) R.string.access_field_origin else R.string.access_field_package), id, onCopy = copy) }
        }
        token.certificate?.let { c -> item { Field(stringResource(R.string.access_field_certificate), c, mono = true) } }
        item { SectionHeader(stringResource(R.string.access_section_permissions)) }
        item { PermissionRows(token.permissionRows) }
        item { SectionHeader(stringResource(R.string.access_section_grant)) }
        item {
            Field(
                stringResource(R.string.access_field_granted),
                stringResource(R.string.access_granted_value, formatDateTime(token.grantedAt, DateTimeFlags), grantedByText(token.grantedBy)),
            )
        }
        item {
            val value = if (token.expiresAt == null) stringResource(R.string.access_never)
            else {
                val date = formatDateTime(token.expiresAt, DateTimeFlags)
                token.expiry.relative()?.let { stringResource(R.string.access_expires_relative, date, it) } ?: date
            }
            Field(stringResource(R.string.access_field_expires), value)
        }
        item { Field(stringResource(R.string.access_field_token), token.tokenPreview, mono = true) }
        if (!titleInPane) item { RevokeButton(onRevoke, Modifier.padding(16.dp).fillMaxWidth()) }
    }
}

/** The revoke confirmation (spec 6.11): the question names the app, the consequence is stated, the action is a verb. */
@Composable
fun RevokeDialog(name: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.KeyOff, null) },
        title = { Text(stringResource(R.string.access_revoke_title, name)) },
        text = { Text(stringResource(R.string.access_revoke_body)) },
        confirmButton = {
            TextButton(onConfirm, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Text(stringResource(R.string.access_revoke_short))
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.shell_cancel)) } },
    )
}

/** The dialog's visuals on a scrim, for screenshots (a real dialog lives in its own window). */
@Composable
fun RevokeDialogPreview(name: String) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)), Alignment.Center) {
        Surface(
            Modifier.padding(24.dp).defaultMinSize(minWidth = 280.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
        ) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Icon(Icons.Outlined.KeyOff, null, tint = MaterialTheme.colorScheme.secondary)
                Text(stringResource(R.string.access_revoke_title, name), style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.access_revoke_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    TextButton({}) { Text(stringResource(R.string.shell_cancel)) }
                    TextButton({}, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                        Text(stringResource(R.string.access_revoke_short))
                    }
                }
            }
        }
    }
}
