package dev.duma.android.hal.service.surface

import android.content.Context
import android.util.Log
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.ExperimentalGlanceApi
import androidx.glance.GlanceId
import androidx.glance.appwidget.AppWidgetId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.compose
import androidx.glance.appwidget.provideContent
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.service.auth.AccessDecision
import dev.duma.android.hal.service.ui.overview.AttentionKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

/**
 * Guard against RemoteViews limits: translates every layout x state x maximal data to real RemoteViews with
 * [GlanceAppWidget.compose]. Glance throws "Column/Row container cannot have more than 10 elements" during that
 * translation (spacers count), which the Glance unit-test tree (no translation) does not notice.
 */
@OptIn(ExperimentalGlanceApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HalWidgetTranslationTest {

    private class TestWidget(private val state: SurfaceState, private val data: WidgetData) : GlanceAppWidget() {
        override val sizeMode: SizeMode = SizeMode.Exact
        override suspend fun provideGlance(context: Context, id: GlanceId) {
            provideContent { HalWidgetContent(state, data) }
        }

        // The default handler logs the error and shows the error layout; the test must see it.
        override fun onCompositionError(context: Context, glanceId: GlanceId, appWidgetId: Int, throwable: Throwable) {
            throw throwable
        }
    }

    private val sizes = listOf(
        DpSize(72.dp, 56.dp), DpSize(72.dp, 72.dp), // 1x1
        DpSize(177.dp, 133.dp), DpSize(397.dp, 133.dp), DpSize(177.dp, 365.dp), DpSize(397.dp, 365.dp), DpSize(616.dp, 598.dp), // FLEX 3
        DpSize(110.dp, 110.dp), DpSize(250.dp, 110.dp), DpSize(250.dp, 250.dp), DpSize(320.dp, 200.dp), // phones
        DpSize(110.dp, 250.dp), DpSize(250.dp, 400.dp), DpSize(360.dp, 600.dp), DpSize(412.dp, 300.dp), DpSize(412.dp, 500.dp),
    )

    private val states = mapOf(
        "running" to SurfaceState(SurfaceStatus.Running),
        "attention" to SurfaceState(SurfaceStatus.NeedsAttention, attention = 5),
        "stopped" to SurfaceState(SurfaceStatus.Stopped),
        "crashed" to SurfaceState(SurfaceStatus.Crashed, stoppedAtMillis = 1_700_000_000_000L),
        "starting" to SurfaceState(SurfaceStatus.Starting),
    )

    private fun maxData(showRequests: Boolean = true, devices: Int = 8) = WidgetData(
        attention = List(5) { WidgetAttention(AttentionKind.LanReachable, emptyList(), 0, false, "connections/server") },
        devices = List(devices) { WidgetDevice("i$it", "Device $it", if (it % 3 == 0) 0 else 1, 2) },
        plugins = 17, pluginIssues = 4, tokens = 4, fullAccessTokens = 1,
        requests = List(5) { WidgetRequest("client-$it", AccessDecision.TimedOut, 1_700_000_000_000L - it) },
        showRequests = showRequests,
    )

    private val datasets = mapOf(
        "max" to maxData(),
        "max-no-requests" to maxData(showRequests = false),
        "max-7-devices" to maxData(devices = 7),
        "one" to maxData(devices = 1).copy(attention = maxData().attention.take(1), requests = maxData().requests.take(1)),
        // The Sunmi FLEX 3 as seen on the device: 25 plugins, 6 interfaces, 1 attention item, 3 requests.
        "device" to maxData(devices = 6).copy(
            attention = maxData().attention.take(1), plugins = 25, pluginIssues = 3, requests = maxData().requests.take(3),
        ),
        "empty" to WidgetData.Empty,
    )

    @Test fun `every layout translates to RemoteViews in every state with maximal data`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val failures = mutableListOf<String>()
        for ((stateName, state) in states) for ((dataName, data) in datasets) for (size in sizes) {
            try {
                ShadowLog.clear()
                val views = runBlocking { TestWidget(state, data).compose(context, AppWidgetId(1), size = size) }
                assertNotNull(views)
                // Glance logs a translation error and drops the broken subtree instead of throwing.
                ShadowLog.getLogs().filter { it.type >= Log.ERROR }.forEach { failures += "$stateName/$dataName/${size.width.value.toInt()}x${size.height.value.toInt()}: ${it.tag}: ${it.msg} ${it.throwable?.message ?: ""}" }
            } catch (e: Throwable) {
                var root: Throwable = e
                while (root.cause != null) root = root.cause!!
                failures += "$stateName/$dataName/${size.width.value.toInt()}x${size.height.value.toInt()}: ${root.message}"
            }
        }
        if (failures.isNotEmpty()) throw AssertionError("${failures.size} failures:\n" + failures.joinToString("\n"))
    }
}
