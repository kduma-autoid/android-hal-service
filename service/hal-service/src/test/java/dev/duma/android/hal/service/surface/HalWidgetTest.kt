package dev.duma.android.hal.service.surface

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.testing.unit.GlanceAppWidgetUnitTest
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import kotlin.time.Duration.Companion.minutes
import androidx.glance.testing.unit.hasText
import dev.duma.android.hal.service.auth.AccessDecision
import dev.duma.android.hal.service.ui.overview.AttentionKind
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** CI runners are much slower than a dev machine; the Glance test default (10 s) times out there. */
private val WIDGET_TEST_TIMEOUT = 2.minutes

/** Text of each widget layout per state, checked with Glance's unit-test framework (no launcher needed). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HalWidgetTest {
    private val running = SurfaceState(SurfaceStatus.Running)
    private val attention = SurfaceState(SurfaceStatus.NeedsAttention, attention = 2)
    private val stopped = SurfaceState(SurfaceStatus.Stopped)
    private val crashed = SurfaceState(SurfaceStatus.Crashed, stoppedAtMillis = 1_700_000_000_000L)

    private val data = WidgetData(
        attention = listOf(
            WidgetAttention(AttentionKind.KeyboardFilterOff, listOf("MSR605X"), 1, false, "settings/device-setup#KeyboardFilter"),
            WidgetAttention(AttentionKind.InterfaceProviderOff, listOf("Light", "Sunmi Status Light", "light"), 0, false, "hardware/interface/light"),
        ),
        devices = listOf(
            WidgetDevice("light", "Light", 0, 1), WidgetDevice("printer", "Printer", 3, 5), WidgetDevice("scale", "Scale", 1, 1),
        ),
        plugins = 17, pluginIssues = 4, tokens = 4, fullAccessTokens = 1,
        requests = listOf(
            WidgetRequest("pos-frontend", AccessDecision.TimedOut, 1_700_000_000_000L),
            WidgetRequest("unknown-client", AccessDecision.Denied, 1_700_000_000_000L - 1),
            WidgetRequest("kiosk", AccessDecision.AllowedToday, 1_700_000_000_000L - 2),
        ),
    )

    private fun render(
        state: SurfaceState,
        size: DpSize,
        widget: WidgetData,
        checks: GlanceAppWidgetUnitTest.() -> Unit,
    ) = runBlocking {
        runGlanceAppWidgetUnitTest(timeout = WIDGET_TEST_TIMEOUT) {
            setContext(androidx.test.core.app.ApplicationProvider.getApplicationContext())
            setAppWidgetSize(size)
            provideComposable { HalWidgetContent(state, widget) }
            checks()
        }
    }

    private fun render(state: SurfaceState, size: DpSize, checks: GlanceAppWidgetUnitTest.() -> Unit) =
        runBlocking {
            runGlanceAppWidgetUnitTest(timeout = WIDGET_TEST_TIMEOUT) {
                setContext(androidx.test.core.app.ApplicationProvider.getApplicationContext())
                setAppWidgetSize(size)
                provideComposable { HalWidgetContent(state) }
                checks()
            }
        }

    @Test fun `2x1 running`() = render(running, SMALL_SIZE) {
        onNode(hasText("HAL Service")).assertExists()
        onNode(hasText("Running")).assertExists()
    }

    @Test fun `2x1 needs attention counts the items`() = render(attention, SMALL_SIZE) {
        onNode(hasText("Running · 2 to check")).assertExists()
    }

    @Test fun `2x1 stopped invites a tap`() = render(stopped, SMALL_SIZE) {
        onNode(hasText("Stopped")).assertExists()
        onNode(hasText("Tap to start")).assertExists()
    }

    @Test fun `2x1 crashed says crashed and invites a tap`() = render(crashed, SMALL_SIZE) {
        onNode(hasText("Crashed")).assertExists()
        onNode(hasText("Tap to start")).assertExists()
    }

    @Test fun `1x1 shows only the icon when short, a label when tall enough`() {
        render(stopped, DpSize(72.dp, 56.dp)) { onNode(hasText("Start")).assertDoesNotExist() }
        render(stopped, DpSize(72.dp, 72.dp)) { onNode(hasText("Start")).assertExists() }
        render(running, DpSize(72.dp, 72.dp)) { onNode(hasText("Running")).assertExists() }
        render(attention, DpSize(72.dp, 72.dp)) { onNode(hasText("Check")).assertExists() }
        render(crashed, DpSize(72.dp, 72.dp)) { onNode(hasText("Crashed")).assertExists() }
    }

    @Test fun `2x1 on a wide-celled launcher has more text and no button`() = render(running, DpSize(260.dp, 110.dp)) {
        // The Small layout: the whole widget is the tap target.
        onNode(hasText("127.0.0.1:8400")).assertExists()
        onNode(hasText("Open")).assertDoesNotExist()
        onNode(hasText("Start service")).assertDoesNotExist()
    }

    @Test fun `starting is shown in every layout`() {
        val starting = SurfaceState(SurfaceStatus.Starting)
        render(starting, SMALL_SIZE) { onNode(hasText("Starting…")).assertExists() }
        render(starting, DpSize(72.dp, 72.dp)) { onNode(hasText("Starting…")).assertExists() }
    }

    // ------------------------------------------------------------ #13b

    private val attentionState = SurfaceState(SurfaceStatus.NeedsAttention, attention = 2)

    @Test fun `large running with attention shows every section`() = render(attentionState, LARGE_SIZE, data) {
        onNode(hasText("HAL Service")).assertExists()
        onNode(hasText("127.0.0.1:8400")).assertExists()
        onNode(hasText("Running")).assertExists()
        onNode(hasText("Open")).assertExists()
        onNode(hasText("Needs attention")).assertExists()
        onNode(hasText("Keyboard filter is off")).assertExists()
        onNode(hasText("Light: its provider is switched off")).assertExists()
        onNode(hasText("Hardware")).assertExists()
        onNode(hasText("Unavailable")).assertExists()
        onNode(hasText("3 of 5 ready")).assertExists()
        onNode(hasText("17 plugins · 4 with issues")).assertExists()
        onNode(hasText("Recent requests")).assertExists()
        onNode(hasText("pos-frontend")).assertExists()
        onNode(hasText("Timed out")).assertExists()
        onNode(hasText("Denied")).assertExists()
        onNode(hasText("4 tokens · 1 with full access")).assertExists()
    }

    @Test fun `large running without attention keeps the section with a check row`() = render(running, LARGE_SIZE, data.copy(attention = emptyList())) {
        onNode(hasText("Needs attention")).assertExists()
        onNode(hasText("Nothing needs attention")).assertExists()
    }

    @Test fun `large shows at most three attention rows and a more link`() {
        val many = data.copy(attention = List(5) { WidgetAttention(AttentionKind.LanReachable, emptyList(), 0, false, "connections/server") })
        render(attentionState, LARGE_SIZE, many) {
            onAllNodes(hasText("Service is reachable from the network")).assertCountEquals(3)
            onNode(hasText("+2 more")).assertExists()
        }
    }

    @Test fun `large caps the grid at six tiles and the last one says how many more`() {
        val devices = List(9) { WidgetDevice("i$it", "Device $it", 1, 1) }
        render(running, LARGE_SIZE, data.copy(attention = emptyList(), devices = devices)) {
            onNode(hasText("Device 4")).assertExists()
            onNode(hasText("Device 5")).assertDoesNotExist()
            onNode(hasText("+4 more")).assertExists()
        }
    }

    @Test fun `large stopped hides hardware and tokens but keeps requests`() = render(stopped, LARGE_SIZE, data.copy(attention = emptyList(), devices = emptyList(), tokens = 0, fullAccessTokens = 0, plugins = 0, pluginIssues = 0)) {
        onNode(hasText("Start service")).assertExists()
        onNode(hasText("Open")).assertDoesNotExist()
        onNode(hasText("Stopped")).assertExists()
        onNode(hasText("Start the service to see hardware.")).assertExists()
        onNode(hasText("Recent requests")).assertExists()
        onNode(hasText("pos-frontend")).assertExists()
        onNode(hasText("Needs attention")).assertDoesNotExist()
        onNode(hasText("4 tokens · 1 with full access")).assertDoesNotExist()
    }

    @Test fun `large crashed names the time and offers Start service`() = render(crashed, LARGE_SIZE, data.copy(attention = emptyList(), devices = emptyList())) {
        val at = android.text.format.DateFormat.getTimeFormat(androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>())
            .format(java.util.Date(crashed.stoppedAtMillis!!))
        onNode(hasText("Crashed")).assertExists()
        onNode(hasText("Stopped unexpectedly · $at")).assertExists()
        onNode(hasText("Start service")).assertExists()
        onNode(hasText("Start the service to see hardware.")).assertExists()
    }

    @Test fun `large starting has no button and says so`() = render(SurfaceState(SurfaceStatus.Starting), LARGE_SIZE, data.copy(attention = emptyList(), devices = emptyList())) {
        onNode(hasText("Starting…")).assertExists()
        onNode(hasText("Start service")).assertDoesNotExist()
        onNode(hasText("Open")).assertDoesNotExist()
    }

    @Test fun `large with the privacy switch off has no requests section`() = render(attentionState, LARGE_SIZE, data.copy(showRequests = false, requests = emptyList())) {
        onNode(hasText("Recent requests")).assertDoesNotExist()
        onNode(hasText("pos-frontend")).assertDoesNotExist()
        onNode(hasText("Hardware")).assertExists()
        onNode(hasText("3 of 5 ready")).assertExists()
    }

    @Test fun `large without any request says so`() = render(running, LARGE_SIZE, data.copy(requests = emptyList())) {
        onNode(hasText("No requests yet")).assertExists()
    }

    @Test fun `medium running shows two attention rows, the strip, requests and tokens`() = render(attentionState, DpSize(397.dp, 480.dp), data) {
        onNode(hasText("Open")).assertExists()
        onNode(hasText("Keyboard filter is off")).assertExists()
        onNode(hasText("Light: its provider is switched off")).assertExists()
        onNode(hasText("17 plugins · 4 with issues")).assertExists()
        onNode(hasText("Recent requests")).assertExists()
        onNode(hasText("pos-frontend")).assertExists()
        onNode(hasText("unknown-client")).assertExists()
        onNode(hasText("kiosk")).assertDoesNotExist() // two rows only
        onNode(hasText("4 tokens · 1 with full access")).assertExists()
    }

    @Test fun `medium at 365 dp drops the footer instead of cutting it`() = render(attentionState, MEDIUM_SIZE, data) {
        onNode(hasText("Keyboard filter is off")).assertExists()
        onNode(hasText("Light: its provider is switched off")).assertExists()
        onNode(hasText("4 tokens · 1 with full access")).assertDoesNotExist()
        onNode(hasText("17 plugins · 4 with issues")).assertDoesNotExist()
    }

    @Test fun `medium stopped says to start the service`() = render(stopped, MEDIUM_SIZE, data.copy(attention = emptyList(), devices = emptyList())) {
        onNode(hasText("Start service")).assertExists()
        onNode(hasText("Start the service to see hardware.")).assertExists()
        onNode(hasText("pos-frontend")).assertExists()
    }

    @Test fun `medium with the privacy switch off has no requests`() = render(running, MEDIUM_SIZE, data.copy(showRequests = false, requests = emptyList())) {
        onNode(hasText("Recent requests")).assertDoesNotExist()
    }

    @Test fun `tall narrow shows chip, address, attention count, devices and the action`() = render(attentionState, TALL_SIZE, data) {
        onNode(hasText("Running")).assertExists()
        onNode(hasText("127.0.0.1:8400")).assertExists()
        onNode(hasText("2 things need attention")).assertExists()
        onNode(hasText("Light")).assertExists()
        onNode(hasText("Printer")).assertExists()
        onNode(hasText("Open")).assertExists()
    }

    @Test fun `tall narrow caps devices at four with a more link`() {
        val devices = List(6) { WidgetDevice("i$it", "Device $it", 1, 1) }
        render(running, TALL_SIZE, data.copy(attention = emptyList(), devices = devices)) {
            onNode(hasText("Device 3")).assertExists()
            onNode(hasText("Device 4")).assertDoesNotExist()
            onNode(hasText("+2 more")).assertExists()
        }
    }

    @Test fun `tall narrow stopped offers Start service and no devices`() = render(stopped, TALL_SIZE, WidgetData.Empty) {
        onNode(hasText("Start service")).assertExists()
        onNode(hasText("Apps can't reach hardware.")).assertExists()
    }

    @Test fun `tall narrow crashed says when`() = render(crashed, TALL_SIZE, WidgetData.Empty) {
        onNode(hasText("Crashed")).assertExists()
        onNode(hasText("Start service")).assertExists()
    }

    @Test fun `wide short shows the first attention item with a count and Open`() = render(attentionState, WIDE_SHORT_SIZE, data) {
        onNode(hasText("Keyboard filter is off")).assertExists()
        onNode(hasText("+1")).assertExists()
        onNode(hasText("127.0.0.1:8400")).assertExists()
        onNode(hasText("Open")).assertExists()
    }

    @Test fun `wide short running without attention says so`() = render(running, WIDE_SHORT_SIZE, data.copy(attention = emptyList())) {
        onNode(hasText("Nothing needs attention")).assertExists()
    }

    @Test fun `wide short stopped and crashed offer Start service`() {
        render(stopped, WIDE_SHORT_SIZE, WidgetData.Empty) {
            onNode(hasText("Start service")).assertExists()
            onNode(hasText("Apps can't reach hardware.")).assertExists()
        }
        render(crashed, WIDE_SHORT_SIZE, WidgetData.Empty) {
            onNode(hasText("Crashed")).assertExists()
            onNode(hasText("Start service")).assertExists()
        }
    }

    @Test fun `a phone 4x1 has no device strip`() {
        // Not asserting images; the hint text of a stopped service is shown only when there is height for it.
        render(stopped, DpSize(330.dp, 90.dp), WidgetData.Empty) { onNode(hasText("Start the service to see hardware.")).assertDoesNotExist() }
        render(stopped, WIDE_SHORT_SIZE, WidgetData.Empty) { onNode(hasText("Start the service to see hardware.")).assertExists() }
    }

    @Test fun `starting is shown in every large layout`() {
        val starting = SurfaceState(SurfaceStatus.Starting)
        listOf(TALL_SIZE, WIDE_SHORT_SIZE, MEDIUM_SIZE, LARGE_SIZE).forEach { size ->
            render(starting, size, WidgetData.Empty) { onNode(hasText("Starting…")).assertExists() }
        }
    }

    private companion object {
        // Sunmi FLEX 3, measured on the launcher.
        val SMALL_SIZE = DpSize(177.dp, 133.dp)
        val WIDE_SHORT_SIZE = DpSize(397.dp, 133.dp)
        val TALL_SIZE = DpSize(177.dp, 365.dp)
        val MEDIUM_SIZE = DpSize(397.dp, 365.dp)
        val LARGE_SIZE = DpSize(616.dp, 598.dp)
    }
}
