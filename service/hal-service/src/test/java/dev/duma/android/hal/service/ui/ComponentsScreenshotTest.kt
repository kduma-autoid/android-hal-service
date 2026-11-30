package dev.duma.android.hal.service.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Search
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.service.ui.components.Banner
import dev.duma.android.hal.service.ui.components.BrandTile
import dev.duma.android.hal.service.ui.components.CodeBlock
import dev.duma.android.hal.service.ui.components.CopyableRow
import dev.duma.android.hal.service.ui.components.DevBadge
import dev.duma.android.hal.service.ui.components.EmptyState
import dev.duma.android.hal.service.ui.components.EventCard
import dev.duma.android.hal.service.ui.components.IconCircle
import dev.duma.android.hal.service.ui.components.MethodCard
import dev.duma.android.hal.service.ui.components.SectionHeader
import dev.duma.android.hal.service.ui.components.ServiceStoppedState
import dev.duma.android.hal.service.ui.components.Status
import dev.duma.android.hal.service.ui.components.StatusLabel
import dev.duma.android.hal.service.ui.preview.PreviewData
import org.junit.Test

/** Sample screenshot test: every shared component, phone light/dark and a wide layout. */
class ComponentsScreenshotTest : ComposeScreenshotTest("stage0") {

    @Composable
    private fun Gallery() {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SectionHeader("Status labels", top = 16.dp, trailing = { DevBadge() })
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusLabel(Status.Ok, "Running")
                StatusLabel(Status.Warning, "Needs attention")
                StatusLabel(Status.Error, "Failed")
            }
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusLabel(Status.Neutral, "Stopped")
                StatusLabel(Status.Info, "Built-in", icon = Icons.Outlined.Memory)
                StatusLabel(Status.Info, "Selected", primary = true)
                BrandTile()
                IconCircle(Icons.Outlined.Memory)
            }
            SectionHeader("Banners")
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Banner(Status.Warning, "Overlay permission missing", "Grant requests cannot appear over other apps.", actionLabel = "Open settings")
                Banner(Status.Error, "Service stopped unexpectedly", "The system ended the service. Start it again.", actionLabel = "Start service")
                Banner(Status.Ok, "All set", "Every required permission is granted.")
            }
            SectionHeader("Copyable rows")
            CopyableRow("Local address", PreviewData.LOCAL_ADDRESS, onCopy = {})
            CopyableRow("Device key", PreviewData.DEVICE_KEY, onCopy = {})
            SectionHeader("Code blocks")
            Column(Modifier.padding(horizontal = 16.dp)) {
                CodeBlock("Parameters", PreviewData.printMethod.params, onCopy = {})
            }
            SectionHeader("Method and event cards")
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MethodCard(PreviewData.escPosMethod, expanded = true)
                MethodCard(PreviewData.nfcMethod, expanded = false)
                EventCard(PreviewData.statusChangedEvent, expanded = true)
            }
            SectionHeader("Empty states")
            EmptyState(Icons.Outlined.Search, "No tokens yet", "Clients appear here after you approve their first request.")
            ServiceStoppedState(onStart = {})
        }
    }

    @Test fun componentsPhoneLight() = captureScreen("components", ScreenshotDevice.PhoneTall, dark = false) { Gallery() }
    @Test fun componentsPhoneDark() = captureScreen("components", ScreenshotDevice.PhoneTall, dark = true) { Gallery() }
    @Test fun componentsPosLight() = captureScreen("components", ScreenshotDevice.Pos, dark = false) { Gallery() }
}
