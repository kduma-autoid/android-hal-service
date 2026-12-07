package dev.duma.android.hal.service.ui.preview

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import dev.duma.android.hal.service.ui.grant.GrantRequestContent
import dev.duma.android.hal.service.ui.grant.GrantRequestInput
import dev.duma.android.hal.service.ui.grant.GrantRequestMapper
import dev.duma.android.hal.service.ui.grant.GrantRequestUiState
import dev.duma.android.hal.service.ui.theme.HalTheme

/** Fake requests for previews and screenshots (the same three as the mockups). */
internal object GrantPreviewData {
    const val NOW = 1_800_000_000_000L
    private const val DEADLINE = NOW + 42_000

    /** Acme Cashier, installed, three permissions. */
    val app: GrantRequestUiState = GrantRequestMapper.map(
        GrantRequestInput(
            clientId = "acme-cashier", packageName = "com.acme.cashier", origin = null,
            requestedPermissions = listOf("printer.print", "barcodeScanner.read", "magneticCardReader.read"),
            deadlineMs = DEADLINE, appLabel = "Acme Cashier",
        ),
    )

    /** Web origin asking for everything. */
    val fullAccess: GrantRequestUiState = GrantRequestMapper.map(
        GrantRequestInput(
            clientId = "pos-frontend", packageName = null, origin = "https://pos.example-shop.com",
            requestedPermissions = null, deadlineMs = DEADLINE,
        ),
    )

    /** Package that is not installed (cannot be verified). */
    val unknown: GrantRequestUiState = GrantRequestMapper.map(
        GrantRequestInput(
            clientId = "unknown-client", packageName = "com.unknown.app", origin = null,
            requestedPermissions = listOf("scale.read"), deadlineMs = DEADLINE,
        ),
    )

    /** Web origin with two permissions (the overlay mockup). */
    val web: GrantRequestUiState = GrantRequestMapper.map(
        GrantRequestInput(
            clientId = "pos-frontend", packageName = null, origin = "https://pos.example-shop.com",
            requestedPermissions = listOf("printer.print", "barcodeScanner.read"), deadlineMs = DEADLINE,
        ),
    )
}

/** Frozen countdown, buttons armed: what the screenshot tests and previews render. */
@Composable
internal fun GrantPreviewContent(state: GrantRequestUiState) =
    GrantRequestContent(state, onDecision = {}, nowMs = { GrantPreviewData.NOW }, live = false, armDelayMs = 0)

@Preview(name = "Grant app", widthDp = 411, heightDp = 891)
@Composable
private fun GrantAppPreview() = HalTheme { GrantPreviewContent(GrantPreviewData.app) }

@Preview(name = "Grant full access", widthDp = 411, heightDp = 891)
@Composable
private fun GrantFullPreview() = HalTheme { GrantPreviewContent(GrantPreviewData.fullAccess) }

@Preview(name = "Grant unknown app", widthDp = 411, heightDp = 891)
@Composable
private fun GrantUnknownPreview() = HalTheme { GrantPreviewContent(GrantPreviewData.unknown) }
