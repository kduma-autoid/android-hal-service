package dev.duma.android.hal.service.surface

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.testing.unit.GlanceAppWidgetUnitTest
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.testing.unit.hasText
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Text of each widget layout per state, checked with Glance's unit-test framework (no launcher needed). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HalWidgetTest {
    private val running = SurfaceState(SurfaceStatus.Running)
    private val attention = SurfaceState(SurfaceStatus.NeedsAttention, attention = 2)
    private val stopped = SurfaceState(SurfaceStatus.Stopped)
    private val crashed = SurfaceState(SurfaceStatus.Crashed, stoppedAtMillis = 1_700_000_000_000L)

    private fun render(state: SurfaceState, size: DpSize, checks: GlanceAppWidgetUnitTest.() -> Unit) =
        runBlocking {
            runGlanceAppWidgetUnitTest {
                setContext(androidx.test.core.app.ApplicationProvider.getApplicationContext())
                setAppWidgetSize(size)
                provideComposable { HalWidgetContent(state) }
                checks()
            }
        }

    @Test fun `2x1 running`() = render(running, HalWidget.SMALL) {
        onNode(hasText("HAL Service")).assertExists()
        onNode(hasText("Running")).assertExists()
    }

    @Test fun `2x1 needs attention counts the items`() = render(attention, HalWidget.SMALL) {
        onNode(hasText("Running · 2 to check")).assertExists()
    }

    @Test fun `2x1 stopped invites a tap`() = render(stopped, HalWidget.SMALL) {
        onNode(hasText("Stopped")).assertExists()
        onNode(hasText("Tap to start")).assertExists()
    }

    @Test fun `2x1 crashed says crashed and invites a tap`() = render(crashed, HalWidget.SMALL) {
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

    @Test fun `4x2 running shows address, attention row and Open`() = render(attention, DpSize(250.dp, 160.dp)) {
        onNode(hasText("127.0.0.1:8400")).assertExists()
        onNode(hasText("2 things need attention")).assertExists()
        onNode(hasText("Open")).assertExists()
        onNode(hasText("Start service")).assertDoesNotExist()
    }

    @Test fun `4x2 running without attention has no attention row`() = render(running, HalWidget.MEDIUM) {
        onNode(hasText("1 thing needs attention")).assertDoesNotExist()
        onNode(hasText("Open")).assertExists()
    }

    @Test fun `4x2 stopped offers Start service and no address`() = render(stopped, HalWidget.MEDIUM) {
        onNode(hasText("Start service")).assertExists()
        onNode(hasText("Apps can't reach hardware.")).assertExists()
        onNode(hasText("127.0.0.1:8400")).assertDoesNotExist()
    }

    @Test fun `4x2 crashed says stopped unexpectedly and offers Start service`() = render(crashed, HalWidget.MEDIUM) {
        val at = android.text.format.DateFormat.getTimeFormat(androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>())
            .format(java.util.Date(crashed.stoppedAtMillis!!))
        onNode(hasText("Stopped unexpectedly · $at")).assertExists()
        onNode(hasText("Start service")).assertExists()
    }

    @Test fun `4x2 at the minimum height keeps one detail line, attention before the address`() = render(attention, HalWidget.MEDIUM) {
        onNode(hasText("2 things need attention")).assertExists()
        onNode(hasText("127.0.0.1:8400")).assertDoesNotExist()
        onNode(hasText("Open")).assertExists()
    }

    @Test fun `2x1 on a wide-celled launcher has more text and no button`() = render(running, DpSize(480.dp, 110.dp)) {
        // The Small layout: the whole widget is the tap target.
        onNode(hasText("127.0.0.1:8400")).assertExists()
        onNode(hasText("Open")).assertDoesNotExist()
        onNode(hasText("Start service")).assertDoesNotExist()
    }

    @Test fun `starting is shown in every layout`() {
        val starting = SurfaceState(SurfaceStatus.Starting)
        render(starting, HalWidget.SMALL) { onNode(hasText("Starting…")).assertExists() }
        render(starting, DpSize(72.dp, 72.dp)) { onNode(hasText("Starting…")).assertExists() }
        render(starting, DpSize(250.dp, 160.dp)) {
            onAllNodes(hasText("Starting…")).assertCountEquals(2) // status and the disabled button
            onNode(hasText("Start service")).assertDoesNotExist()
        }
    }
}
