package dev.duma.android.hal.client.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.duma.android.hal.client.example.CatalogView
import dev.duma.android.hal.client.example.ConsoleOutcome
import dev.duma.android.hal.client.example.DemoController
import dev.duma.android.hal.client.example.DemoMode
import dev.duma.android.hal.client.example.DemoUiState
import dev.duma.android.hal.client.example.FlavorProfile
import dev.duma.android.hal.client.example.ImplementationInfo
import dev.duma.android.hal.client.example.R
import java.text.DateFormat
import java.util.Date

/** One scrollable screen of cards, one per demo feature (plan section 17). All state lives in [DemoController]. */
@Composable
fun DemoScreen(controller: DemoController, onOpenJava: () -> Unit) {
    val state by controller.state.collectAsStateWithLifecycle()
    Scaffold { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Header() }
            item { ModeCard(state, controller::selectMode) }
            item { ConnectionCard(state, controller::requestToken, onOpenJava) }
            item { CatalogCard(state, controller) }
            item { ConsoleCard(state, controller) }
            item { MonitorCard(state, controller) }
            item { LogCard(state, controller) }
        }
    }
}

@Composable
private fun Header() {
    val context = LocalContext.current
    Column {
        Text(context.applicationInfo.loadLabel(context.packageManager).toString(), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.header_package, context.packageName), style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.header_embeds, FlavorProfile.embeddedSummary), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun Mono(text: String) = SelectionContainer {
    Text(text, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
}

@Composable
private fun ModeCard(state: DemoUiState, onSelect: (DemoMode) -> Unit) {
    Section(stringResource(R.string.mode_title)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (mode in DemoMode.entries) {
                FilterChip(
                    selected = state.mode == mode,
                    onClick = { if (state.mode != mode) onSelect(mode) },
                    enabled = mode in state.availableModes,
                    label = {
                        Text(
                            stringResource(
                                when (mode) {
                                    DemoMode.REMOTE -> R.string.mode_remote
                                    DemoMode.STANDALONE -> R.string.mode_standalone
                                    DemoMode.HYBRID -> R.string.mode_hybrid
                                },
                            ),
                        )
                    },
                )
            }
        }
        Text(stringResource(R.string.mode_hint), style = MaterialTheme.typography.bodySmall)
        if (DemoMode.STANDALONE !in state.availableModes) {
            Text(stringResource(R.string.mode_unavailable), style = MaterialTheme.typography.bodySmall)
        }
        state.clientError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun ConnectionCard(state: DemoUiState, onRequestToken: () -> Unit, onOpenJava: () -> Unit) {
    Section(stringResource(R.string.conn_title)) {
        val none = stringResource(R.string.conn_none)
        Text(stringResource(R.string.conn_connection, state.connection?.name ?: none))
        Text(stringResource(R.string.conn_auth, state.auth?.name ?: none))
        val token = state.token
        Text(
            when {
                state.tokenBusy -> stringResource(R.string.token_busy)
                token != null -> stringResource(R.string.token_granted, token.permissions.joinToString())
                else -> stringResource(R.string.token_none)
            },
            style = MaterialTheme.typography.bodySmall,
        )
        state.tokenError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onRequestToken, enabled = state.connection != null && !state.tokenBusy) {
                Text(stringResource(R.string.token_request))
            }
            OutlinedButton(onClick = onOpenJava) { Text(stringResource(R.string.open_java)) }
        }
    }
}

@Composable
private fun CatalogCard(state: DemoUiState, controller: DemoController) {
    Section(stringResource(R.string.catalog_title)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = controller::refreshCatalog, enabled = state.connection != null && !state.catalogBusy) {
                Text(stringResource(R.string.catalog_refresh))
            }
        }
        state.catalogError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        val catalog = state.catalog
        if (catalog == null) {
            Text(stringResource(R.string.catalog_empty), style = MaterialTheme.typography.bodySmall)
            return@Section
        }
        catalog.online?.let {
            Text(stringResource(if (it) R.string.catalog_online else R.string.catalog_offline), style = MaterialTheme.typography.bodySmall)
        }
        PluginList(catalog)
        InterfaceProviders(catalog, controller)
        if (catalog.conflicts.isNotEmpty()) {
            HorizontalDivider()
            Text(stringResource(R.string.conflicts_title), style = MaterialTheme.typography.titleSmall)
            catalog.conflicts.forEach { Text(it.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun PluginList(catalog: CatalogView) {
    HorizontalDivider()
    Text(stringResource(R.string.plugins_title), style = MaterialTheme.typography.titleSmall)
    for (plugin in catalog.plugins) {
        Column {
            Text("${plugin.pluginId} v${plugin.version ?: "?"}" + if (plugin.local) " - ${stringResource(R.string.plugin_local_copy)}" else "")
            Text(
                plugin.implementation?.let { stringResource(R.string.plugin_active, implementationLabel(it)) }
                    ?: stringResource(R.string.plugin_active_none),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private fun implementationLabel(i: ImplementationInfo): String =
    listOfNotNull(i.source, i.sourceId, i.buildVersionCode?.let { "build $it" }, i.buildVersionName?.let { "v$it" }).joinToString(" | ")

@Composable
private fun InterfaceProviders(catalog: CatalogView, controller: DemoController) {
    if (catalog.interfaces.isEmpty()) return
    HorizontalDivider()
    Text(stringResource(R.string.interfaces_title), style = MaterialTheme.typography.titleSmall)
    Text(stringResource(R.string.provider_hint), style = MaterialTheme.typography.bodySmall)
    for (iface in catalog.interfaces) {
        Text(iface.interfaceId, style = MaterialTheme.typography.titleSmall)
        for (p in iface.providers) {
            val flags = listOfNotNull(
                if (p.isDefault) stringResource(R.string.provider_default) else null,
                if (!p.enabled) stringResource(R.string.provider_disabled) else null,
                if (!p.available) stringResource(R.string.provider_unavailable) else null,
                p.source,
            ).joinToString(", ")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text(p.pluginId)
                    Text(flags, style = MaterialTheme.typography.bodySmall)
                }
                // Only the demo interface has the echo method; other interfaces are listed for information.
                if (iface.interfaceId == "demo") {
                    FilledTonalButton(onClick = { controller.executeOnProvider("demo.echo", p.pluginId, """{"text":"Hello from ${p.pluginId}"}""") }) {
                        Text(stringResource(R.string.provider_run, "demo.echo@${p.pluginId}"))
                    }
                }
            }
        }
    }
}

@Composable
private fun ConsoleCard(state: DemoUiState, controller: DemoController) {
    var method by rememberSaveable { mutableStateOf("demo.echo") }
    var params by rememberSaveable { mutableStateOf("""{"text":"Hello"}""") }
    Section(stringResource(R.string.console_title)) {
        OutlinedTextField(
            value = method,
            onValueChange = { method = it },
            label = { Text(stringResource(R.string.console_method)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = params,
            onValueChange = { params = it },
            label = { Text(stringResource(R.string.console_params)) },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { controller.execute(method, params) }, enabled = state.connection != null) {
                Text(stringResource(R.string.console_run))
            }
            for ((m, p) in listOf("demo.ping" to "{}", "demo.emit" to """{"message":"ping"}""")) {
                OutlinedButton(onClick = {
                    method = m
                    params = p
                    controller.execute(m, p)
                }, enabled = state.connection != null) { Text(m) }
            }
        }
        when (val c = state.console) {
            null -> Unit
            ConsoleOutcome.Running -> Text(stringResource(R.string.console_running))
            is ConsoleOutcome.Rejected -> Text(stringResource(R.string.console_rejected, c.message), color = MaterialTheme.colorScheme.error)
            is ConsoleOutcome.Failure -> Text(stringResource(R.string.console_failed, c.request, c.message, c.code), color = MaterialTheme.colorScheme.error)
            is ConsoleOutcome.Success -> {
                Text(stringResource(R.string.console_ok, c.request))
                Mono(stringResource(R.string.console_body, c.body ?: "null"))
                Mono(stringResource(R.string.console_meta, c.provider ?: "-", c.sourceId ?: "-", c.executedLocally.toString()))
            }
        }
    }
}

@Composable
private fun MonitorCard(state: DemoUiState, controller: DemoController) {
    var pattern by rememberSaveable { mutableStateOf(state.monitor.pattern) }
    val timeFormat = remember { DateFormat.getTimeInstance(DateFormat.MEDIUM) }
    Section(stringResource(R.string.monitor_title)) {
        OutlinedTextField(
            value = pattern,
            onValueChange = { pattern = it },
            label = { Text(stringResource(R.string.monitor_pattern)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { controller.startMonitor(pattern) }, enabled = state.connection != null && !state.monitor.running) {
                Text(stringResource(R.string.monitor_start))
            }
            OutlinedButton(onClick = controller::stopMonitor, enabled = state.monitor.running) { Text(stringResource(R.string.monitor_stop)) }
            OutlinedButton(onClick = controller::clearEvents) { Text(stringResource(R.string.monitor_clear)) }
        }
        if (state.monitor.running) Text(stringResource(R.string.monitor_running), style = MaterialTheme.typography.bodySmall)
        state.monitor.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (state.monitor.events.isEmpty()) {
            Text(stringResource(R.string.monitor_empty), style = MaterialTheme.typography.bodySmall)
        }
        state.monitor.events.take(30).forEach {
            Mono(timeFormat.format(Date(it.at)) + " " + stringResource(R.string.monitor_event, it.name, it.source ?: "-", it.data))
        }
    }
}

@Composable
private fun LogCard(state: DemoUiState, controller: DemoController) {
    val timeFormat = remember { DateFormat.getTimeInstance(DateFormat.MEDIUM) }
    Section(stringResource(R.string.log_title)) {
        OutlinedButton(onClick = controller::clearLog) { Text(stringResource(R.string.log_clear)) }
        Text(stringResource(R.string.subs_title), style = MaterialTheme.typography.titleSmall)
        if (state.subscriptions.isEmpty()) {
            Text(stringResource(R.string.subs_none), style = MaterialTheme.typography.bodySmall)
        }
        state.subscriptions.forEach { (pattern, s) -> Mono("$pattern: ${DemoController.label(s)}") }
        HorizontalDivider()
        if (state.log.isEmpty()) Text(stringResource(R.string.log_empty), style = MaterialTheme.typography.bodySmall)
        state.log.take(60).forEach { Mono("${timeFormat.format(Date(it.at))} [${it.kind}] ${it.text}") }
    }
}
