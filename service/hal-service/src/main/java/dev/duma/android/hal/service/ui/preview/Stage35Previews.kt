package dev.duma.android.hal.service.ui.preview

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import dev.duma.android.hal.service.auth.AccessDecision
import dev.duma.android.hal.service.auth.AccessRequestEntity
import dev.duma.android.hal.service.auth.GrantChannel
import dev.duma.android.hal.service.auth.TokenEntity
import dev.duma.android.hal.service.ui.access.AccessCallbacks
import dev.duma.android.hal.service.ui.access.AccessDetailScreen
import dev.duma.android.hal.service.ui.access.AccessRef
import dev.duma.android.hal.service.ui.access.AccessScreen
import dev.duma.android.hal.service.ui.access.AccessTab
import dev.duma.android.hal.service.ui.access.RequestFilter
import dev.duma.android.hal.service.ui.access.RequestMapper
import dev.duma.android.hal.service.ui.access.RequestsUiState
import dev.duma.android.hal.service.ui.access.SignInUiState
import dev.duma.android.hal.service.ui.access.TokenMapper
import dev.duma.android.hal.service.ui.access.TokensUiState
import dev.duma.android.hal.service.ui.access.effectiveAccessRef
import dev.duma.android.hal.service.ui.connections.BroadcastCallbacks
import dev.duma.android.hal.service.ui.connections.BroadcastEventFact
import dev.duma.android.hal.service.ui.connections.BroadcastEventsScreen
import dev.duma.android.hal.service.ui.connections.BroadcastFacts
import dev.duma.android.hal.service.ui.connections.BroadcastUiState
import dev.duma.android.hal.service.ui.connections.ConnectionsCallbacks
import dev.duma.android.hal.service.ui.connections.ConnectionsMapper
import dev.duma.android.hal.service.ui.connections.ConnectionsScreen
import dev.duma.android.hal.service.ui.connections.ConnectionsUiState
import dev.duma.android.hal.service.ui.connections.ServerFacts
import dev.duma.android.hal.service.ui.connections.ServerForm
import dev.duma.android.hal.service.ui.connections.ServerSettingsCallbacks
import dev.duma.android.hal.service.ui.connections.ServerSettingsScreen
import dev.duma.android.hal.service.ui.connections.TransportFact
import dev.duma.android.hal.service.ui.connections.TransportFacts
import dev.duma.android.hal.service.ui.overview.OverviewService
import dev.duma.android.hal.service.ui.shell.HalMainScaffold
import dev.duma.android.hal.service.ui.shell.MainDestination
import dev.duma.android.hal.service.ui.shell.ShellCallbacks
import dev.duma.android.hal.service.ui.shell.ShellUiState
import dev.duma.android.hal.service.ui.theme.HalTheme
import java.util.Calendar

/** Fake Connections data for previews and screenshot tests (the spec 10.1 data set). */
object PreviewConnections {
    private fun transports(broadcastOn: Boolean, intentOn: Boolean = true) = TransportFacts(
        commands = listOf(
            TransportFact("aidl", "AIDL", true, false, true),
            TransportFact("ws", "WebSocket", true, false, true),
            TransportFact("http", "HTTP REST", true, false, true),
            TransportFact("intent", "Android Intent", true, true, intentOn),
        ),
        events = listOf(
            TransportFact("aidl", "AIDL", true, false, true),
            TransportFact("ws", "WebSocket", true, false, true),
            TransportFact("broadcast", "Android Broadcast", true, true, broadcastOn),
        ),
        host = "127.0.0.1", port = 8400, broadcastEvents = 3,
    )

    fun state(broadcastOn: Boolean = false, intentOn: Boolean = true, development: Boolean = true, lan: Boolean = false): ConnectionsUiState =
        ConnectionsMapper.map(transports(broadcastOn, intentOn), ServerFacts(false, 8400, lan), development)

    val stopped: ConnectionsUiState = ConnectionsMapper.map(null, ServerFacts(false, 8400, false), true)

    val empty: ConnectionsUiState = ConnectionsMapper.map(transports(false).copy(commands = emptyList(), events = emptyList()), ServerFacts(false, 8400, false), true)

    fun broadcast(masterOn: Boolean): BroadcastUiState = ConnectionsMapper.mapBroadcast(
        BroadcastFacts(
            masterOn,
            listOf(
                "Dymo M10 Postal Scale" to listOf(BroadcastEventFact("dymo.m10.weightChanged", "The weight on the scale changed.", false, false)),
                "MSR605X Card Reader/Writer" to listOf(BroadcastEventFact("msr605x.swiped", "A card was swiped through the reader.", false, false)),
                "Sunmi Card Reader" to listOf(
                    BroadcastEventFact("sunmi.card.swiped", "A card was swiped through the stripe reader.", false, true),
                    BroadcastEventFact("sunmi.card.nfcDetected", "An NFC tag entered the field (preview).", true, false),
                ),
                "Sunmi Printer" to listOf(
                    BroadcastEventFact("sunmi.printer.statusChanged", "Paper, cover or temperature state changed.", false, true),
                    BroadcastEventFact("sunmi.printer.jobFinished", "A print job finished.", false, false),
                ),
                "Sunmi Scanner" to listOf(BroadcastEventFact("sunmi.scanner.scanned", "A code was scanned.", false, true)),
            ),
        ),
    )

    val serverSaved = ServerFacts(false, 8400, false)
    val formDefault = ServerForm(false, "8400", false)
    val formCustom = ServerForm(true, "9000", false)
    val formInvalid = ServerForm(true, "70000", false)
    val formLan = ServerForm(true, "9000", true)
}

/** Fake Access data for previews and screenshot tests. */
object PreviewAccess {
    val NOW = PreviewHalState.NOW
    private const val H = 60 * 60 * 1000L
    private const val D = 24 * H

    private fun token(
        id: Long, clientId: String, type: String, permissions: String, grantedBy: String, expiresIn: Long?, pkg: String?, origin: String?, cert: String? = null,
    ) = TokenEntity(
        id, "hal${id}c4e2a09b7d3f1658a0c1e2d3f4a5b6c7d8e9f0a1b2c3d4e5f60718293a4b5c${id}", clientId, type, permissions, grantedBy,
        grantedAt = NOW - (7 - id) * D - 2 * H, expiresAt = expiresIn?.let { NOW + it }, boundPackageName = pkg, boundCertHash = cert, boundOrigin = origin,
    )

    val tokenEntities = listOf(
        token(4, "pos-frontend", "web", "printer.print,printer.cut,scale.read", "user", 21 * H + 20 * 60_000, null, "https://pos.example-shop.com"),
        token(3, "Acme Cashier", "android", "*", "user", null, "com.acme.cashier", null, "3fa91c0b7de4a1b2c3d4e5f60718293a"),
        token(2, "dev-portal-test", "web", "", "developer_key:dev-42", 1 * H + 20 * 60_000, null, "http://localhost:5173"),
        token(1, "label-printer-bridge", "unrestricted", "printer.print,printer.printEscPos,printer.printTspl,printer.printZpl,printer.printImage,printer.cut,scale.read,light.on", "device_key", 23 * D + H, "dev.duma.labelbridge", null, "a1b2c3d4e5f60718293a4b5c6d7e8f90"),
    )

    val tokens: TokensUiState = TokensUiState.Ready(TokenMapper.list(tokenEntities, NOW))
    val stopped: TokensUiState = TokensUiState.ServiceStopped
    val noTokens: TokensUiState = TokensUiState.Ready(emptyList())

    private fun yesterdayAt(hour: Int, minute: Int): Long = Calendar.getInstance().apply {
        timeInMillis = NOW
        add(Calendar.DAY_OF_YEAR, -1)
        set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute)
    }.timeInMillis

    private fun request(id: Long, at: Long, client: String, decision: AccessDecision, channel: GrantChannel, perms: String, pkg: String? = null, origin: String? = null, waited: Long = 8_000) =
        AccessRequestEntity(id, at, client, pkg, origin, perms, decision.name, channel.name, waited)

    val requestEntities = listOf(
        request(8, NOW - 4 * 60_000, "Acme Cashier", AccessDecision.AllowedToday, GrantChannel.Overlay, "printer.print,printer.cut,scale.read", pkg = "com.acme.cashier", waited = 12_000),
        request(7, NOW - 2 * H, "pos-frontend", AccessDecision.Denied, GrantChannel.Overlay, "printer.print,scale.read", origin = "https://pos.example-shop.com", waited = 7_000),
        request(6, NOW - 3 * H, "label-printer-bridge", AccessDecision.TimedOut, GrantChannel.Notification, "printer.print,printer.printZpl", pkg = "dev.duma.labelbridge", waited = 60_000),
        request(5, yesterdayAt(17, 40), "Acme Cashier", AccessDecision.AllowedAlways, GrantChannel.Activity, "printer.print,printer.cut,scale.read", pkg = "com.acme.cashier", waited = 21_000),
        request(4, yesterdayAt(9, 2), "dev-portal-test", AccessDecision.NotShown, GrantChannel.None, "*", origin = "http://localhost:5173", waited = 60_000),
        request(3, NOW - 5 * D, "mobile-scanner", AccessDecision.Cancelled, GrantChannel.Overlay, "barcodeScanner.scan", pkg = "com.example.scanner", waited = 14_000),
        request(2, NOW - 6 * D, "light-demo", AccessDecision.NotShown, GrantChannel.None, "light", pkg = "com.example.light", waited = 60_000),
    )

    val requests = RequestsUiState(true, RequestMapper.list(requestEntities))
    val noRequests = RequestsUiState(true, emptyList())

    val signInOff = SignInUiState(superAllowed = false, deviceKeyEnabled = false)
    val signInKeyHidden = SignInUiState(superAllowed = true, deviceKeyEnabled = true)
    val signInKeyShown = SignInUiState(superAllowed = true, deviceKeyEnabled = true, keyShown = true, deviceKey = PreviewData.DEVICE_KEY)
}

private val previewShell = ShellUiState(OverviewService.Running, attentionBadge = true)

@Composable
internal fun ConnectionsPreviewContent(state: ConnectionsUiState = PreviewConnections.state()) {
    HalMainScaffold(MainDestination.Connections, previewShell, ShellCallbacks()) { pad -> ConnectionsScreen(state, ConnectionsCallbacks(), pad) }
}

/** Access inside the main scaffold. On wide windows the pane shows [selected] (default: the first entry of the tab). */
@Composable
internal fun AccessPreviewContent(
    tab: AccessTab = AccessTab.Tokens,
    tokens: TokensUiState = PreviewAccess.tokens,
    requests: RequestsUiState = PreviewAccess.requests,
    signIn: SignInUiState = PreviewAccess.signInKeyHidden,
    filter: RequestFilter = RequestFilter.All,
    selected: AccessRef? = null,
    wide: Boolean = false,
) {
    val effective = effectiveAccessRef(tab, selected, tokens, requests, filter)
    HalMainScaffold(MainDestination.Access, previewShell, ShellCallbacks()) { pad ->
        AccessScreen(tab, tokens, requests, signIn, filter, effective.takeIf { wide }, wide, PreviewAccess.NOW, AccessCallbacks(), pad)
    }
}

@Composable
internal fun AccessDetailPreviewContent(ref: AccessRef, tokens: TokensUiState = PreviewAccess.tokens, requests: RequestsUiState = PreviewAccess.requests) {
    AccessDetailScreen(ref, tokens, requests, previewShell, ShellCallbacks(), AccessCallbacks())
}

@Preview(name = "Connections", widthDp = 411, heightDp = 891)
@Composable
private fun ConnectionsPreview() = HalTheme { ConnectionsPreviewContent() }

@Preview(name = "Connections flex3", widthDp = 1506, heightDp = 847)
@Composable
private fun ConnectionsWidePreview() = HalTheme { ConnectionsPreviewContent() }

@Preview(name = "Broadcast events", widthDp = 411, heightDp = 891)
@Composable
private fun BroadcastPreview() = HalTheme {
    BroadcastEventsScreen(PreviewConnections.broadcast(true), previewShell, ShellCallbacks(), BroadcastCallbacks())
}

@Preview(name = "Server settings", widthDp = 411, heightDp = 891)
@Composable
private fun ServerSettingsPreview() = HalTheme {
    ServerSettingsScreen(
        ConnectionsMapper.serverState(PreviewConnections.formLan, PreviewConnections.serverSaved), previewShell, ShellCallbacks(), ServerSettingsCallbacks(),
    )
}

@Preview(name = "Tokens", widthDp = 411, heightDp = 891)
@Composable
private fun TokensPreview() = HalTheme { AccessPreviewContent() }

@Preview(name = "Token detail", widthDp = 411, heightDp = 891)
@Composable
private fun TokenDetailPreview() = HalTheme { AccessDetailPreviewContent(AccessRef.Token(3)) }

@Preview(name = "Sign-in", widthDp = 411, heightDp = 891)
@Composable
private fun SignInPreview() = HalTheme { AccessPreviewContent(AccessTab.SignIn) }

@Preview(name = "Requests", widthDp = 411, heightDp = 891)
@Composable
private fun RequestsPreview() = HalTheme { AccessPreviewContent(AccessTab.Requests) }

@Preview(name = "Request detail", widthDp = 411, heightDp = 891)
@Composable
private fun RequestDetailPreview() = HalTheme { AccessDetailPreviewContent(AccessRef.Request(4)) }

@Preview(name = "Tokens flex3", widthDp = 1506, heightDp = 847)
@Composable
private fun TokensWidePreview() = HalTheme { AccessPreviewContent(wide = true) }
