@file:OptIn(ExperimentalMaterial3Api::class)

package dev.duma.android.hal.service.ui.access

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Error
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.ui.components.EmptyState
import dev.duma.android.hal.service.ui.components.ServiceStoppedState
import dev.duma.android.hal.service.ui.shell.HalTopBar
import dev.duma.android.hal.service.ui.shell.LocalComfortable
import dev.duma.android.hal.service.ui.shell.ShellCallbacks
import dev.duma.android.hal.service.ui.shell.ShellUiState
import dev.duma.android.hal.service.ui.shell.isComfortable

/** Width of the list pane next to the detail pane (spec 5.4), as in Hardware. */
val AccessListPaneWidth = 360.dp

/** Widest the content of a detail pane gets (spec 5.4). */
val AccessDetailMaxWidth = 840.dp

/**
 * What a wide window shows in the detail pane for the tab: the page the user opened if it is still
 * there, else the entry now in its place ([TokenMapper.nextSelection] after a revoke), else the first one.
 */
fun effectiveAccessRef(tab: AccessTab, opened: AccessRef?, tokens: TokensUiState, requests: RequestsUiState, filter: RequestFilter, previousTokens: List<TokenUi>? = null): AccessRef? =
    when (tab) {
        AccessTab.Tokens -> {
            val items = (tokens as? TokensUiState.Ready)?.items.orEmpty()
            val open = (opened as? AccessRef.Token)?.id
            when {
                open != null && items.any { it.id == open } -> opened
                open != null && previousTokens != null -> TokenMapper.nextSelection(previousTokens, items, open)?.let { AccessRef.Token(it) }
                else -> items.firstOrNull()?.let { AccessRef.Token(it.id) }
            }
        }
        AccessTab.Requests -> {
            val open = (opened as? AccessRef.Request)?.id
            val shown = requests.items.filter { RequestMapper.matches(filter, it.decision) }
            when {
                open != null && requests.items.any { it.id == open } -> opened
                else -> shown.firstOrNull()?.let { AccessRef.Request(it.id) }
            }
        }
    }

@Composable
private fun AccessTabs(tab: AccessTab, tokens: TokensUiState, callbacks: AccessCallbacks) {
    PrimaryTabRow(
        selectedTabIndex = tab.ordinal,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        val count = (tokens as? TokensUiState.Ready)?.items?.size
        Tab(
            selected = tab == AccessTab.Tokens,
            onClick = { callbacks.onSelectTab(AccessTab.Tokens) },
            text = { Text(if (count != null) stringResource(R.string.access_tab_tokens, count) else stringResource(R.string.access_tab_tokens_plain)) },
        )
        Tab(selected = tab == AccessTab.Requests, onClick = { callbacks.onSelectTab(AccessTab.Requests) }, text = { Text(stringResource(R.string.access_tab_requests)) })
    }
}

/**
 * The Access destination inside the main scaffold: Tokens | Requests tabs. Narrow windows show the list only (a
 * detail page is a screen of its own, see [AccessDetailScreen]); wide ones put both tabs in the same list-detail,
 * a 360dp list and a detail pane of at most 840dp, so the layout never jumps between tabs. A link row at the top
 * of the list leads to the access policies in Settings -> Security.
 */
@Composable
fun AccessScreen(
    tab: AccessTab,
    tokens: TokensUiState,
    requests: RequestsUiState,
    filter: RequestFilter,
    selected: AccessRef?,
    wide: Boolean,
    now: Long,
    callbacks: AccessCallbacks,
    padding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    // One saved state per tab, so switching Tokens <-> Requests keeps each list's scroll position.
    val tabStates = rememberSaveableStateHolder()

    @Composable
    fun ListContent(inset: Boolean, mod: Modifier) = Column(mod) {
        PoliciesLink(callbacks.onOpenPolicies)
        tabStates.SaveableStateProvider(tab.name) {
          when (tab) {
            AccessTab.Tokens -> TokenList(tokens, (selected as? AccessRef.Token)?.id.takeIf { wide }, inset, callbacks, Modifier.weight(1f))
            AccessTab.Requests -> RequestList(requests, filter, (selected as? AccessRef.Request)?.id.takeIf { wide }, inset, now, callbacks, Modifier.weight(1f))
          }
        }
    }

    @Composable
    fun Loading() {
        if (tab == AccessTab.Tokens && tokens == TokensUiState.Loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    }

    if (!wide) {
        Column(modifier.fillMaxSize().padding(padding)) {
            AccessTabs(tab, tokens, callbacks)
            Loading()
            ListContent(false, Modifier.weight(1f))
        }
        return
    }
    Row(modifier.fillMaxSize().padding(padding)) {
        Column(Modifier.width(AccessListPaneWidth).fillMaxHeight()) {
            AccessTabs(tab, tokens, callbacks)
            Loading()
            ListContent(true, Modifier.weight(1f))
        }
        VerticalDivider()
        Box(Modifier.weight(1f).fillMaxHeight().padding(start = 8.dp)) {
            AccessDetailPage(selected, tab, tokens, requests, callbacks, Modifier.widthIn(max = AccessDetailMaxWidth), titleInPane = true)
        }
    }
}

/** "Access policies": a link row (chevron only) to Settings -> Security, where super permissions and the device key live. */
@Composable
private fun PoliciesLink(onClick: () -> Unit) {
    val title = stringResource(R.string.access_policies_title)
    Column {
        ListItem(
            modifier = Modifier
                .defaultMinSize(minHeight = if (LocalComfortable.current) 72.dp else 56.dp)
                .clickable(onClickLabel = stringResource(R.string.access_policies_open), onClick = onClick),
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            leadingContent = { Icon(Icons.Outlined.Shield, null) },
            headlineContent = { Text(title) },
            trailingContent = { Icon(Icons.Outlined.ChevronRight, null) },
        )
        HorizontalDivider()
    }
}

/** A detail page for [ref], or what explains why there is none. */
@Composable
fun AccessDetailPage(
    ref: AccessRef?,
    tab: AccessTab,
    tokens: TokensUiState,
    requests: RequestsUiState,
    callbacks: AccessCallbacks,
    modifier: Modifier = Modifier,
    titleInPane: Boolean,
) {
    when {
        tokens == TokensUiState.ServiceStopped && (ref == null || ref is AccessRef.Token) && tab == AccessTab.Tokens ->
            Centered(modifier) { ServiceStoppedState(callbacks.onStart, body = stringResource(R.string.access_tokens_stopped_body)) }
        ref == null -> Centered(modifier) {
            if (tab == AccessTab.Requests) {
                EmptyState(Icons.Outlined.History, stringResource(R.string.access_rq_select_title), stringResource(R.string.access_rq_select_body))
            } else {
                EmptyState(Icons.Outlined.Key, stringResource(R.string.access_tokens_select_title), stringResource(R.string.access_tokens_select_body))
            }
        }
        ref is AccessRef.Token -> when (tokens) {
            TokensUiState.Loading -> Box(modifier.fillMaxSize())
            TokensUiState.ServiceStopped -> Centered(modifier) { ServiceStoppedState(callbacks.onStart, body = stringResource(R.string.access_tokens_stopped_body)) }
            is TokensUiState.Ready -> {
                val token = tokens.items.firstOrNull { it.id == ref.id }
                if (token != null) TokenDetailContent(token, onRevoke = { callbacks.onRevoke(token.id) }, modifier = modifier, titleInPane = titleInPane)
                else Centered(modifier) {
                    EmptyState(
                        Icons.Outlined.Error, stringResource(R.string.access_token_gone_title), stringResource(R.string.access_token_gone_body),
                        action = { Button(callbacks.onCloseDetail) { Text(stringResource(R.string.access_back_to_tokens)) } },
                    )
                }
            }
        }
        else -> {
            val request = requests.items.firstOrNull { it.id == (ref as AccessRef.Request).id }
            if (!requests.loaded) Box(modifier.fillMaxSize())
            else if (request != null) RequestDetailContent(request, callbacks.onOpenDeviceSetup, modifier, titleInPane)
            else Centered(modifier) {
                EmptyState(
                    Icons.Outlined.Error, stringResource(R.string.access_rq_gone_title), stringResource(R.string.access_rq_gone_body),
                    action = { Button(callbacks.onCloseDetail) { Text(stringResource(R.string.access_back_to_requests)) } },
                )
            }
        }
    }
}

@Composable
private fun Centered(modifier: Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxSize(), Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) { content() }
    }
}

/** A detail page on its own screen (narrow windows): app bar with the back arrow and the page's name. */
@Composable
fun AccessDetailScreen(
    ref: AccessRef,
    tokens: TokensUiState,
    requests: RequestsUiState,
    shell: ShellUiState,
    shellCallbacks: ShellCallbacks,
    callbacks: AccessCallbacks,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    val title = when (ref) {
        is AccessRef.Token -> (tokens as? TokensUiState.Ready)?.items?.firstOrNull { it.id == ref.id }?.name ?: stringResource(R.string.access_token_title)
        is AccessRef.Request -> requests.items.firstOrNull { it.id == ref.id }?.clientId ?: stringResource(R.string.access_rq_detail_title)
    }
    CompositionLocalProvider(LocalComfortable provides isComfortable()) {
        Scaffold(
            modifier = modifier,
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = { HalTopBar(title, shell, shellCallbacks, back = callbacks.onBack) },
            snackbarHost = { SnackbarHost(snackbarHostState) },
        ) { pad ->
            AccessDetailPage(ref, ref.tab, tokens, requests, callbacks, Modifier.padding(pad), titleInPane = false)
        }
    }
}
