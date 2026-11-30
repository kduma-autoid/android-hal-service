package dev.duma.android.hal.service.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import dev.duma.android.hal.service.ui.access.AccessRef
import dev.duma.android.hal.service.ui.access.AccessTab
import dev.duma.android.hal.service.ui.access.RequestFilter
import dev.duma.android.hal.service.ui.access.RevokeDialogPreview
import dev.duma.android.hal.service.ui.connections.BroadcastCallbacks
import dev.duma.android.hal.service.ui.connections.BroadcastEventsScreen
import dev.duma.android.hal.service.ui.connections.ConnectionsMapper
import dev.duma.android.hal.service.ui.connections.HttpEndpointsSheetPreview
import dev.duma.android.hal.service.ui.connections.ServerSettingsCallbacks
import dev.duma.android.hal.service.ui.connections.ServerSettingsScreen
import dev.duma.android.hal.service.ui.overview.OverviewService
import dev.duma.android.hal.service.ui.preview.AccessDetailPreviewContent
import dev.duma.android.hal.service.ui.preview.AccessPreviewContent
import dev.duma.android.hal.service.ui.preview.ConnectionsPreviewContent
import dev.duma.android.hal.service.ui.preview.OverviewPreviewContent
import dev.duma.android.hal.service.ui.preview.PreviewAccess
import dev.duma.android.hal.service.ui.preview.PreviewConnections
import dev.duma.android.hal.service.ui.preview.PreviewHalState
import dev.duma.android.hal.service.ui.shell.ShellCallbacks
import dev.duma.android.hal.service.ui.shell.ShellUiState
import org.junit.Test

/** Stages 3 and 5: Connections (with its sub-screens) and Access (tokens, sign-in, requests), every state. */
class Stage35ScreenshotTest : ComposeScreenshotTest("") {
    private val phone = ScreenshotDevice.Phone
    private val shell = ShellUiState(OverviewService.Running, attentionBadge = true)
    private val wideDevices = listOf(ScreenshotDevice.Pos, ScreenshotDevice.Flex3)

    private fun both(name: String, device: ScreenshotDevice = phone, content: @Composable () -> Unit) {
        for (dark in listOf(false, true)) captureScreen(name, device, dark) { content() }
    }

    // ------------------------------------------------------------------ Connections

    @Test fun connections() {
        both("connections") { ConnectionsPreviewContent() }
        for (d in wideDevices) both("connections", d) { ConnectionsPreviewContent() }
    }

    @Test fun connectionsTall() = captureScreen("connections-tall", ScreenshotDevice.PhoneTall) { ConnectionsPreviewContent() }

    @Test fun connectionsBroadcastOnIntentOff() =
        both("connections-broadcast-on") { ConnectionsPreviewContent(PreviewConnections.state(broadcastOn = true, intentOn = false)) }

    @Test fun connectionsStopped() {
        both("connections-stopped") { ConnectionsPreviewContent(PreviewConnections.stopped) }
        captureScreen("connections-stopped", ScreenshotDevice.Flex3) { ConnectionsPreviewContent(PreviewConnections.stopped) }
    }

    @Test fun connectionsEmpty() = captureScreen("connections-empty", phone) { ConnectionsPreviewContent(PreviewConnections.empty) }

    @Test fun connectionsStableBuild() =
        captureScreen("connections-stable", phone) { ConnectionsPreviewContent(PreviewConnections.state(development = false)) }

    @Test fun httpEndpointsSheet() {
        for (dark in listOf(false, true)) captureScreen("http-endpoints-sheet", phone, dark) {
            Box(Modifier.fillMaxSize()) { ConnectionsPreviewContent(); HttpEndpointsSheetPreview(PreviewConnections.state().httpBaseUrl) }
        }
    }

    @Composable
    private fun Broadcast(master: Boolean, empty: Boolean = false) =
        BroadcastEventsScreen(
            if (empty) ConnectionsMapper.mapBroadcast(dev.duma.android.hal.service.ui.connections.BroadcastFacts(true, emptyList())) else PreviewConnections.broadcast(master),
            shell, ShellCallbacks(), BroadcastCallbacks(),
        )

    @Test fun broadcastEvents() {
        both("broadcast-events-off") { Broadcast(false) }
        both("broadcast-events-on") { Broadcast(true) }
        captureScreen("broadcast-events-on", ScreenshotDevice.Pos) { Broadcast(true) }
    }

    @Test fun broadcastEventsEmptyAndStopped() {
        captureScreen("broadcast-events-empty", phone) { Broadcast(true, empty = true) }
        captureScreen("broadcast-events-stopped", phone) {
            BroadcastEventsScreen(ConnectionsMapper.mapBroadcast(null), shell, ShellCallbacks(), BroadcastCallbacks())
        }
    }

    @Composable
    private fun Server(form: dev.duma.android.hal.service.ui.connections.ServerForm, saving: Boolean = false) =
        ServerSettingsScreen(
            ConnectionsMapper.serverState(form, PreviewConnections.serverSaved, saving), shell, ShellCallbacks(), ServerSettingsCallbacks(),
        )

    @Test fun serverSettings() {
        both("server-settings-default") { Server(PreviewConnections.formDefault) }
        both("server-settings-custom") { Server(PreviewConnections.formCustom) }
        both("server-settings-lan") { Server(PreviewConnections.formLan) }
        captureScreen("server-settings-invalid", phone) { Server(PreviewConnections.formInvalid) }
        captureScreen("server-settings-saving", phone) { Server(PreviewConnections.formLan, saving = true) }
        captureScreen("server-settings-lan", ScreenshotDevice.Pos) { Server(PreviewConnections.formLan) }
    }

    @Test fun overviewLanLinksToServerSettings() =
        captureScreen("overview-lan-and-requests", phone) {
            OverviewPreviewContent(PreviewHalState.lan.copy(requestsNotShown = 2, device = PreviewHalState.lan.device.copy(overlayGranted = false)))
        }

    // ------------------------------------------------------------------ Access: tokens

    @Test fun tokens() {
        both("tokens") { AccessPreviewContent() }
        for (d in wideDevices) both("tokens", d) { AccessPreviewContent(wide = true, selected = AccessRef.Token(1)) }
    }

    @Test fun tokensWideFullAccessSelected() =
        captureScreen("tokens-full-access", ScreenshotDevice.Flex3) { AccessPreviewContent(wide = true, selected = AccessRef.Token(3)) }

    @Test fun tokenDetail() {
        both("token-detail-full-access") { AccessDetailPreviewContent(AccessRef.Token(3)) }
        both("token-detail") { AccessDetailPreviewContent(AccessRef.Token(1)) }
        captureScreen("token-detail-service-only", phone) { AccessDetailPreviewContent(AccessRef.Token(2)) }
    }

    @Test fun tokenDetailTall() =
        captureScreen("token-detail-tall", ScreenshotDevice.PhoneTall) { AccessDetailPreviewContent(AccessRef.Token(1)) }

    @Test fun tokenGone() =
        captureScreen("token-gone", phone) { AccessDetailPreviewContent(AccessRef.Token(99)) }

    @Test fun tokensEmptyStoppedLoading() {
        both("tokens-empty") { AccessPreviewContent(tokens = PreviewAccess.noTokens) }
        captureScreen("tokens-stopped", phone) { AccessPreviewContent(tokens = PreviewAccess.stopped) }
        captureScreen("tokens-loading", phone) { AccessPreviewContent(tokens = dev.duma.android.hal.service.ui.access.TokensUiState.Loading) }
        captureScreen("tokens-empty", ScreenshotDevice.Flex3) { AccessPreviewContent(tokens = PreviewAccess.noTokens, wide = true) }
    }

    @Test fun revokeDialog() {
        for (dark in listOf(false, true)) captureScreen("revoke-dialog", phone, dark) {
            Box(Modifier.fillMaxSize()) { AccessDetailPreviewContent(AccessRef.Token(3)); RevokeDialogPreview("Acme Cashier") }
        }
    }

    // ------------------------------------------------------------------ Access: sign-in

    @Test fun signIn() {
        both("signin-key-hidden") { AccessPreviewContent(AccessTab.SignIn) }
        both("signin-key-shown") { AccessPreviewContent(AccessTab.SignIn, signIn = PreviewAccess.signInKeyShown) }
        both("signin-off") { AccessPreviewContent(AccessTab.SignIn, signIn = PreviewAccess.signInOff) }
        captureScreen("signin-key-shown", ScreenshotDevice.Pos) { AccessPreviewContent(AccessTab.SignIn, signIn = PreviewAccess.signInKeyShown, wide = true) }
    }

    @Test fun superDialog() {
        for (dark in listOf(false, true)) captureScreen("signin-super-dialog", phone, dark) {
            Box(Modifier.fillMaxSize()) {
                AccessPreviewContent(AccessTab.SignIn, signIn = PreviewAccess.signInOff)
                dev.duma.android.hal.service.ui.access.SuperPermissionsDialogPreview()
            }
        }
    }

    // ------------------------------------------------------------------ Access: requests

    @Test fun requests() {
        both("requests") { AccessPreviewContent(AccessTab.Requests) }
        for (d in wideDevices) both("requests", d) { AccessPreviewContent(AccessTab.Requests, wide = true) }
    }

    @Test fun requestsTall() =
        captureScreen("requests-tall", ScreenshotDevice.PhoneTall) { AccessPreviewContent(AccessTab.Requests) }

    @Test fun requestsFiltered() {
        captureScreen("requests-not-shown", phone) { AccessPreviewContent(AccessTab.Requests, filter = RequestFilter.NotShown) }
        captureScreen("requests-denied", phone) { AccessPreviewContent(AccessTab.Requests, filter = RequestFilter.Denied) }
        captureScreen("requests-timed-out", ScreenshotDevice.Flex3) {
            AccessPreviewContent(AccessTab.Requests, filter = RequestFilter.TimedOut, wide = true)
        }
    }

    @Test fun requestsEmpty() {
        both("requests-empty") { AccessPreviewContent(AccessTab.Requests, requests = PreviewAccess.noRequests) }
        captureScreen("requests-empty", ScreenshotDevice.Flex3) { AccessPreviewContent(AccessTab.Requests, requests = PreviewAccess.noRequests, wide = true) }
    }

    @Test fun requestDetails() {
        both("request-detail-not-shown") { AccessDetailPreviewContent(AccessRef.Request(4)) }
        both("request-detail-timed-out") { AccessDetailPreviewContent(AccessRef.Request(6)) }
        captureScreen("request-detail-allowed", phone) { AccessDetailPreviewContent(AccessRef.Request(8)) }
        captureScreen("request-detail-denied-web", phone) { AccessDetailPreviewContent(AccessRef.Request(7)) }
        captureScreen("request-detail-cancelled", phone) { AccessDetailPreviewContent(AccessRef.Request(3)) }
        captureScreen("request-detail-gone", phone) { AccessDetailPreviewContent(AccessRef.Request(99)) }
        captureScreen("requests-detail-not-shown", ScreenshotDevice.Flex3) {
            AccessPreviewContent(AccessTab.Requests, selected = AccessRef.Request(4), wide = true)
        }
    }
}
