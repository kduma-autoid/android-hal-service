package dev.duma.android.hal.service.ui

import dev.duma.android.hal.service.ui.preview.GrantPreviewContent
import dev.duma.android.hal.service.ui.preview.GrantPreviewData
import org.junit.Test

/** Stage 1: the grant dialog content. Targets: screens/proposed/04..07 and screens/improvements/I-03. */
class GrantScreenshotTest : ComposeScreenshotTest("") {
    private val phone = ScreenshotDevice.Phone

    @Test fun app() {
        for (dark in listOf(false, true)) captureScreen("grant-app", phone, dark) { GrantPreviewContent(GrantPreviewData.app) }
    }

    @Test fun fullAccess() {
        for (dark in listOf(false, true)) captureScreen("grant-full-access", phone, dark) { GrantPreviewContent(GrantPreviewData.fullAccess) }
    }

    @Test fun unknownApp() {
        for (dark in listOf(false, true)) captureScreen("grant-unknown-app", phone, dark) { GrantPreviewContent(GrantPreviewData.unknown) }
    }

    /** Like mockup 07: web origin, two permissions, dark. */
    @Test fun overlayLike() {
        for (dark in listOf(true, false)) captureScreen("grant-overlay-like", phone, dark) { GrantPreviewContent(GrantPreviewData.web) }
    }

    @Test fun polish() {
        for (dark in listOf(false, true)) captureScreen("grant-app", phone, dark, locale = "pl") { GrantPreviewContent(GrantPreviewData.app) }
        captureScreen("grant-full-access", phone, locale = "pl") { GrantPreviewContent(GrantPreviewData.fullAccess) }
    }

    /** Longest labels: German, also at font scale 1.3 (fable-improvements.md #3). */
    @Test fun german() {
        captureScreen("grant-app", phone, locale = "de") { GrantPreviewContent(GrantPreviewData.app) }
        captureScreen("grant-app-fs13", phone, locale = "de", fontScale = 1.3f) { GrantPreviewContent(GrantPreviewData.app) }
        captureScreen("grant-full-access", phone, dark = true, locale = "de") { GrantPreviewContent(GrantPreviewData.fullAccess) }
        captureScreen("grant-unknown-app", phone, locale = "de") { GrantPreviewContent(GrantPreviewData.unknown) }
    }

    @Test fun otherLanguages() {
        for (l in listOf("es", "fr", "b+pt+BR")) captureScreen("grant-full-access", phone, locale = l) { GrantPreviewContent(GrantPreviewData.fullAccess) }
    }

    @Test fun shortLandscape() {
        captureScreen("grant-app", ScreenshotDevice.PhoneLandscape) { GrantPreviewContent(GrantPreviewData.app) }
        captureScreen("grant-full-access", ScreenshotDevice.PhoneLandscape, dark = true, locale = "de") { GrantPreviewContent(GrantPreviewData.fullAccess) }
    }

    @Test fun pos() {
        captureScreen("grant-app", ScreenshotDevice.Pos) { GrantPreviewContent(GrantPreviewData.app) }
        captureScreen("grant-full-access", ScreenshotDevice.Pos, dark = true) { GrantPreviewContent(GrantPreviewData.fullAccess) }
        captureScreen("grant-app", ScreenshotDevice.Pos, locale = "de") { GrantPreviewContent(GrantPreviewData.app) }
    }
}
