@file:OptIn(ExperimentalMaterial3Api::class)

package dev.duma.android.hal.service.ui.hardware

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Schema
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.contract.PluginNotice
import dev.duma.android.hal.contract.SetupCode
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.ui.components.Banner
import dev.duma.android.hal.service.ui.components.LabeledValue
import dev.duma.android.hal.service.ui.components.SectionHeader
import dev.duma.android.hal.service.ui.components.Status
import dev.duma.android.hal.service.ui.components.StatusLabel
import dev.duma.android.hal.service.ui.components.defaultStatusIcon
import dev.duma.android.hal.service.ui.components.statusColors
import dev.duma.android.hal.service.ui.theme.HalType

enum class PluginTab { Overview, Methods, Events, Interfaces, SetupCodes }

/** Width of readable text inside a detail page (spec 5.4/6.4). */
val DetailTextMaxWidth = 720.dp

/**
 * Plugin detail: header (kept above the tabs) and Overview / Methods / Events / Interfaces. [titleInPane]
 * draws the name in the page itself (wide windows, where there is no app bar over the pane).
 */
@Composable
fun PluginDetailContent(
    ui: PluginDetailUi,
    callbacks: HardwareCallbacks,
    modifier: Modifier = Modifier,
    titleInPane: Boolean = false,
) {
    val tabs = buildList {
        add(PluginTab.Overview)
        if (ui.methods.isNotEmpty()) add(PluginTab.Methods)
        if (ui.events.isNotEmpty()) add(PluginTab.Events)
        if (ui.interfaceCount > 0) add(PluginTab.Interfaces)
        if (ui.setupCodes.isNotEmpty()) add(PluginTab.SetupCodes)
    }
    val initialTab0 = LocalHardwareInitial.current.pluginTab
    var selected by rememberSaveable(ui.id) { mutableStateOf(initialTab0) }
    val tab = selected.takeIf { it in tabs } ?: PluginTab.Overview
    // The setup code shown full screen, by id; it closes by itself if the plugin stops offering it.
    var shownCode by rememberSaveable(ui.id) { mutableStateOf<String?>(null) }
    ui.setupCodes.firstOrNull { it.id == shownCode }?.let { SetupCodeDialog(it, onDismiss = { shownCode = null }) }

    Column(modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (titleInPane) Text(ui.name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 8.dp))
            ui.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = if (titleInPane) Modifier else Modifier.padding(top = 8.dp)) }
            val meta = stringResource(R.string.hw_row_meta, ui.version, sourceText(ui.source))
            val mono = HalType.monoBody.toSpanStyle()
            Text(
                buildAnnotatedString {
                    withStyle(mono) { append(ui.id) }
                    append("  ")
                    append(meta)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LabelRow {
                PluginStatusLabel(ui.status)
                NoticeCountLabels(ui.notices.count { it.level == PluginNotice.Level.WARNING }, ui.notices.count { it.level == PluginNotice.Level.ERROR })
            }
        }
        SecondaryScrollableTabRow(
            selectedTabIndex = tabs.indexOf(tab),
            modifier = Modifier.padding(top = 8.dp),
            edgePadding = 16.dp,
            containerColor = Color.Transparent,
        ) {
            tabs.forEach { t ->
                val label = when (t) {
                    PluginTab.Overview -> stringResource(R.string.hw_tab_overview)
                    PluginTab.Methods -> stringResource(R.string.hw_tab_methods, ui.methods.size)
                    PluginTab.Events -> stringResource(R.string.hw_tab_events, ui.events.size)
                    PluginTab.Interfaces -> stringResource(R.string.hw_tab_plugin_interfaces, ui.interfaceCount)
                    PluginTab.SetupCodes -> stringResource(R.string.hw_tab_setup_codes, ui.setupCodes.size)
                }
                Tab(selected = t == tab, onClick = { selected = t }, text = { Text(label, maxLines = 1) })
            }
        }
        when (tab) {
            PluginTab.Overview -> PluginOverview(ui, callbacks, { shownCode = it }, Modifier.weight(1f))
            PluginTab.Methods -> DocList(
                rows = remember(ui.methods) { methodRows(ui.methods, ui.methods.commonPermission()) },
                stateKey = "${ui.id}/methods",
                filterLabel = stringResource(R.string.hw_filter_methods),
                emptyText = stringResource(R.string.hw_no_methods),
                modifier = Modifier.weight(1f),
                commonPermission = ui.methods.commonPermission(),
            )
            PluginTab.Events -> DocList(
                rows = remember(ui.events) { eventRows(ui.events) },
                stateKey = "${ui.id}/events",
                filterLabel = stringResource(R.string.hw_filter_events),
                emptyText = stringResource(R.string.hw_no_events),
                modifier = Modifier.weight(1f),
            )
            PluginTab.Interfaces -> PluginInterfaces(ui, callbacks, Modifier.weight(1f))
            PluginTab.SetupCodes -> SetupCodeList(ui.setupCodes, onShow = { shownCode = it }, Modifier.weight(1f))
        }
    }
}

/** Same permission on every method of two or more: shown once above the list. */
fun List<MethodItem>.commonPermission(): String? =
    if (size >= 2) map { it.doc.permission }.distinct().singleOrNull() else null

// ------------------------------------------------------------------ Overview

@Composable
private fun PluginOverview(ui: PluginDetailUi, callbacks: HardwareCallbacks, onShowCode: (String) -> Unit, modifier: Modifier = Modifier) {
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
        // What the plugin itself says is wrong comes first: it is what the user has to act on.
        items(ui.notices.size, key = { "n-" + ui.notices[it].id }) { i ->
            Box16(top = if (i == 0) 0.dp else 8.dp) { NoticeCard(ui.notices[i], ui.setupCodes, onShowCode) }
        }
        if (ui.notices.isNotEmpty() && hasBanner(ui)) item(key = "banner-gap") { androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp)) }
        if (hasBanner(ui)) item(key = "banner") { Box16 { StatusBanner(ui) } }
        if (ui.settings.isNotEmpty()) {
            item(key = "settings-h") { SectionHeader(stringResource(R.string.hw_settings_title), top = 16.dp) }
            items(ui.settings.size, key = { "s-" + ui.settings[it].key }) { i ->
                val s = ui.settings[i]
                SwitchRow(
                    title = s.title, body = s.description.takeIf { it.isNotEmpty() }, checked = s.on,
                    onChange = { callbacks.onPluginSetting(ui.id, s.key, it) },
                )
            }
        } else if (ui.settingsUnavailable) {
            item(key = "settings-n") {
                SectionHeader(stringResource(R.string.hw_settings_title), top = 16.dp)
                Text(
                    stringResource(R.string.hw_settings_unavailable),
                    Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        ui.keyboardFilter?.let { kf ->
            item(key = "kf") { Box16(top = 16.dp) { KeyboardFilterCard(kf, callbacks.onKeyboardSettings) } }
        }
        ui.experimental?.let { exp ->
            item(key = "exp") {
                val body = experimentalBody(exp)
                androidx.compose.foundation.layout.Box(Modifier.padding(top = 8.dp)) {
                    SwitchRow(
                        title = stringResource(R.string.hw_exp_title), body = body, checked = exp.enabled,
                        leading = { Icon(Icons.Outlined.Science, null) },
                        onChange = { callbacks.onExperimental(ui.id, it) },
                    )
                }
            }
        }
        ui.implementation?.let { impl ->
            item(key = "impl") { ImplementationSection(ui.id, impl, callbacks.onImplementation) }
        }
        item(key = "about-h") { SectionHeader(stringResource(R.string.hw_about_title), top = 24.dp) }
        item(key = "source") {
            LabeledValue(stringResource(R.string.hw_about_source)) {
                if (ui.source == SourceKind.External || ui.source == SourceKind.AppEmbedded) {
                    Text(
                        stringResource(if (ui.source == SourceKind.AppEmbedded) R.string.hw_about_embedded_app else R.string.hw_about_external_app),
                        style = MaterialTheme.typography.bodyLarge)
                    ui.packageName?.let { Text(it, style = HalType.monoBody) }
                } else {
                    Text(sourceText(ui.source), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        ui.bundle?.let { app ->
            item(key = "bundle") {
                LabeledValue(stringResource(R.string.hw_about_app_status)) {
                    BundleAppStatusLabel(app, Modifier.padding(top = 4.dp))
                    bundleExplanation(app)?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    app.lastConnectedAtMillis?.let {
                        Text(lastConnectedText(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (ui.capabilities.isNotEmpty()) {
            item(key = "caps") {
                LabeledValue(stringResource(R.string.hw_about_capabilities)) {
                    LabelRow(Modifier.padding(top = 4.dp)) { ui.capabilities.forEach { StatusLabel(Status.Info, it, icon = null) } }
                }
            }
        }
    }
}

@Composable
private fun Box16(top: androidx.compose.ui.unit.Dp = 0.dp, content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Box(Modifier.padding(start = 16.dp, end = 16.dp, top = top)) { content() }
}

@Composable
private fun experimentalBody(exp: ExperimentalUi): String {
    val m = if (exp.methods > 0) pluralStringResource(R.plurals.hw_exp_methods_part, exp.methods, exp.methods) else null
    val e = if (exp.events > 0) pluralStringResource(R.plurals.hw_exp_events_part, exp.events, exp.events) else null
    return if (m != null && e != null) stringResource(R.string.hw_exp_body_two, m, e) else stringResource(R.string.hw_exp_body_one, m ?: e.orEmpty())
}

private fun hasBanner(ui: PluginDetailUi) = ui.status != PluginStatus.Active && ui.status != PluginStatus.ExperimentalOff || ui.wholePluginExperimental

/** Banner for the plugin's state; nothing for Active. */
@Composable
private fun StatusBanner(ui: PluginDetailUi) {
    when {
        ui.status == PluginStatus.NotSupported ->
            Banner(Status.Neutral, stringResource(R.string.hw_banner_not_supported_title), stringResource(R.string.hw_banner_not_supported_body))
        ui.status == PluginStatus.NotConnected ->
            Banner(Status.Neutral, stringResource(R.string.hw_banner_not_connected_title), stringResource(R.string.hw_banner_not_connected_body))
        ui.status == PluginStatus.ContractIgnored ->
            Banner(Status.Warning, stringResource(R.string.hw_banner_ignored_title), stringResource(R.string.hw_banner_ignored_body))
        // Only a plugin that is experimental as a whole gets the banner; partly experimental ones just have the opt-in row.
        ui.wholePluginExperimental -> {
            val on = ui.experimental?.enabled == true
            Banner(
                Status.Warning, stringResource(R.string.hw_banner_experimental_title),
                stringResource(if (on) R.string.hw_banner_experimental_on else R.string.hw_banner_experimental_off),
                icon = Icons.Outlined.Science,
            )
        }
    }
}

/** A notice of the plugin, styled by its level, with a button for each setup code that fixes it. */
@Composable
private fun NoticeCard(notice: PluginNotice, codes: List<SetupCode>, onShowCode: (String) -> Unit) {
    val status = when (notice.level) {
        PluginNotice.Level.INFO -> Status.Info
        PluginNotice.Level.WARNING -> Status.Warning
        PluginNotice.Level.ERROR -> Status.Error
    }
    val c = statusColors(status)
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = c.container, contentColor = c.content)) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(defaultStatusIcon(status), null, Modifier.size(24.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(notice.title, style = MaterialTheme.typography.titleSmall)
                if (notice.description.isNotEmpty()) {
                    Text(notice.description, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.widthIn(max = DetailTextMaxWidth))
                }
                notice.setupCodes.mapNotNull { id -> codes.firstOrNull { it.id == id } }.forEach { code ->
                    FilledTonalButton({ onShowCode(code.id) }, Modifier.padding(top = 4.dp)) {
                        Icon(Icons.Outlined.QrCode2, null, Modifier.padding(end = 8.dp))
                        Text(stringResource(R.string.hw_notice_show_code, code.title))
                    }
                }
            }
        }
    }
}

/** "2 warnings", "1 error": labels for a plugin's WARNING and ERROR notices; nothing when it has none. */
@Composable
fun NoticeCountLabels(warnings: Int, errors: Int) {
    if (errors > 0) StatusLabel(Status.Error, pluralStringResource(R.plurals.hw_notice_errors, errors, errors))
    if (warnings > 0) StatusLabel(Status.Warning, pluralStringResource(R.plurals.hw_notice_warnings, warnings, warnings))
}

/** A settings row: title, full description (no line limit), switch aligned to the top; the whole row toggles. */
@Composable
fun SwitchRow(
    title: String,
    body: String?,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
) {
    ListItem(
        modifier = modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = leading,
        headlineContent = { Text(title) },
        supportingContent = body?.let { { Text(it, Modifier.widthIn(max = DetailTextMaxWidth)) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
    )
}

@Composable
private fun KeyboardFilterCard(kf: KeyboardFilterUi, onOpenSettings: () -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        val rules = kf.rules.joinToString(" · ")
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            leadingContent = { Icon(Icons.Outlined.Keyboard, null) },
            headlineContent = { Text(stringResource(R.string.hw_kf_title)) },
            supportingContent = {
                if (kf.enabled) Text(rules, style = HalType.monoSmall) else Text(stringResource(R.string.hw_kf_body))
            },
            trailingContent = {
                if (kf.enabled) StatusLabel(Status.Ok, stringResource(R.string.hw_kf_on))
                else StatusLabel(Status.Warning, stringResource(R.string.hw_kf_off))
            },
        )
        if (kf.enabled) {
            TextButton(onOpenSettings, Modifier.padding(horizontal = 8.dp)) { Text(stringResource(R.string.hw_kf_settings)) }
        } else {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column {
                    Text(stringResource(R.string.hw_kf_matches), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(rules, style = HalType.monoBody)
                }
                FilledTonalButton(onOpenSettings) {
                    Icon(Icons.Outlined.OpenInNew, null, Modifier.padding(end = 8.dp))
                    Text(stringResource(R.string.hw_kf_open))
                }
                Text(stringResource(R.string.hw_kf_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

// ------------------------------------------------------------------ Interfaces tab

@Composable
private fun PluginInterfaces(ui: PluginDetailUi, callbacks: HardwareCallbacks, modifier: Modifier = Modifier) {
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (ui.provides.isNotEmpty()) {
            item(key = "provides-h") { SectionHeader(stringResource(R.string.hw_provides), top = 8.dp) }
            items(ui.provides.size, key = { "p-" + ui.provides[it].id }) { i ->
                Box16 { ProvidedCard(ui.provides[i]) { callbacks.onLink(HardwareRef.Interface(it)) } }
            }
        }
        if (ui.defines.isNotEmpty()) {
            item(key = "defines-h") { SectionHeader(stringResource(R.string.hw_defines), top = 12.dp) }
            items(ui.defines.size, key = { "d-" + ui.defines[it].id }) { i ->
                Box16 { DefinedCard(ui.defines[i], callbacks) }
            }
        }
    }
}

private fun idMeta(id: String, meta: String, mono: SpanStyle) = buildAnnotatedString {
    withStyle(mono) { append(id) }
    append(" · ")
    append(meta)
}

@Composable
private fun ProvidedCard(p: ProvidedInterfaceUi, onOpen: (String) -> Unit) {
    val meta = if (p.version != null) stringResource(R.string.hw_provided_meta, p.version, p.priority)
    else stringResource(R.string.hw_provided_meta_unregistered, p.priority)
    val content: @Composable () -> Unit = {
        Column {
            ListItem(
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                leadingContent = { Icon(Icons.Outlined.Schema, null) },
                headlineContent = { Text(p.name) },
                supportingContent = { Text(idMeta(p.id, meta, HalType.monoSmall.toSpanStyle())) },
                trailingContent = {
                    if (p.registered) Icon(Icons.Outlined.ChevronRight, null)
                    else StatusLabel(Status.Error, stringResource(R.string.hw_interface_not_registered))
                },
            )
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!p.registered) {
                    Text(stringResource(R.string.hw_interface_not_registered_body, p.id), style = MaterialTheme.typography.bodyMedium)
                } else {
                    if (p.features.isNotEmpty()) {
                        Text(stringResource(R.string.hw_advertised_features), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LabelRow { p.features.forEach { StatusLabel(Status.Info, it, icon = null) } }
                    }
                    Text(stringResource(R.string.hw_supports_methods, p.supportedMethods, p.totalMethods), style = MaterialTheme.typography.bodyMedium)
                    if (p.unsupported.isNotEmpty()) {
                        val context = androidx.compose.ui.platform.LocalContext.current
                        val list = p.unsupported.joinToString(", ") { (m, need) -> context.getString(R.string.hw_needs_item, m, need) }
                        Text(
                            stringResource(R.string.hw_not_supported_methods, list),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
    if (p.registered) OutlinedCard(onClick = { onOpen(p.id) }, Modifier.fillMaxWidth()) { content() }
    else OutlinedCard(Modifier.fillMaxWidth()) { content() }
}

@Composable
private fun DefinedCard(d: DefinedInterfaceUi, callbacks: HardwareCallbacks) {
    val ignored = d.ignored
    val content: @Composable () -> Unit = {
        Column {
            val methods = pluralStringResource(R.plurals.hw_methods_count, d.methodCount, d.methodCount)
            ListItem(
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                leadingContent = { Icon(Icons.Outlined.Schema, null) },
                headlineContent = { Text(d.name) },
                supportingContent = {
                    if (ignored != null) Text(buildAnnotatedString { withStyle(HalType.monoSmall.toSpanStyle()) { append(d.id) } })
                    else {
                        val meta = if (d.features.isEmpty()) stringResource(R.string.hw_defined_meta, d.version, methods)
                        else stringResource(R.string.hw_defined_meta_features, d.version, methods, d.features.joinToString(", "))
                        Text(idMeta(d.id, meta, HalType.monoSmall.toSpanStyle()))
                    }
                },
                trailingContent = {
                    if (ignored == null) Icon(Icons.Outlined.ChevronRight, null)
                    else StatusLabel(Status.Warning, stringResource(R.string.hw_status_contract_ignored))
                },
            )
            if (ignored != null) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        when (ignored) {
                            IgnoredReason.NotRegistered -> stringResource(R.string.hw_ignored_not_registered)
                            IgnoredReason.Displaced -> stringResource(R.string.hw_ignored_displaced, d.id)
                            is IgnoredReason.DefinedBy -> stringResource(R.string.hw_ignored_other, d.id, ignored.pluginName)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (ignored is IgnoredReason.DefinedBy) {
                        TextButton({ callbacks.onLink(HardwareRef.Plugin(ignored.pluginId)) }) {
                            Text(stringResource(R.string.hw_open_named, ignored.pluginName))
                        }
                    }
                }
            }
        }
    }
    if (ignored == null) OutlinedCard(onClick = { callbacks.onLink(HardwareRef.Interface(d.id)) }, Modifier.fillMaxWidth()) { content() }
    else OutlinedCard(Modifier.fillMaxWidth()) { content() }
}
