package dev.duma.android.hal.service.ui.shell

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.contract.DescriptorGroup
import dev.duma.android.hal.service.auth.TokenDatabase
import dev.duma.android.hal.service.config.ExperimentalConfig
import dev.duma.android.hal.service.service.HalService
import dev.duma.android.hal.service.ui.access.tokenEntity
import dev.duma.android.hal.service.ui.hardware.FakeHardware
import dev.duma.android.hal.service.ui.hardware.FakePlugin
import dev.duma.android.hal.service.ui.hardware.contract
import dev.duma.android.hal.service.ui.hardware.method
import dev.duma.android.hal.service.ui.onboarding.OnboardingPrefs
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A phone replaces the whole screen when a detail opens, so the list leaves composition. These drive the real
 * [HalApp] in [MainActivity] on a phone-size window: scroll a list down, open an item, press Back, and the list must
 * still show the item it was scrolled to (not be back at the top).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ListScrollRestoreTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        RuntimeEnvironment.setQualifiers("w411dp-h891dp-port-notnight-xxhdpi")
        OnboardingPrefs.markDone(context)
        val hw = FakeHardware(context)
        repeat(COUNT) { i ->
            val n = "%02d".format(i)
            hw.builtIn(FakePlugin("test.plugin$n", "Plugin $n", groups = listOf(DescriptorGroup(methods = listOf(method("test.plugin$n.run"))))))
            // An interface defined by its own plugin is listed as an interface of its own.
            hw.builtIn(FakePlugin("interface.if$n", "[Interface] Iface $n", defines = listOf(contract("if$n", listOf(method("if$n.run", "if$n")))), capabilities = emptyList()))
        }
        statics("pluginRegistry", hw.registry)
        statics("experimentalConfig", hw.experimental)
        statics("isServiceRunning", true)
        runBlocking {
            val dao = TokenDatabase.get(context).tokenDao()
            dao.getAll().forEach { dao.deleteByToken(it.token) }
            repeat(COUNT) { i -> dao.insert(tokenEntity(i + 1L, clientId = "client%02d".format(i))) }
        }
    }

    @After
    fun tearDown() {
        scenario?.close()
        statics("pluginRegistry", null)
        statics("experimentalConfig", null)
        statics("isServiceRunning", false)
    }

    private fun statics(name: String, value: Any?) {
        HalService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(null, value)
    }

    private fun launch(target: String, firstRow: String) {
        scenario = ActivityScenario.launch(Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_TARGET, target))
        rule.waitForIdle()
        // The lists are fed by view-model flows on a background dispatcher, which waitForIdle() does not wait for:
        // until the first row is composed there is no list to scroll, so wait for the data to be on screen.
        awaitDisplayed(firstRow)
    }

    /** Waits for [text] to be composed, then asserts it is displayed. */
    private fun awaitDisplayed(text: String, substring: Boolean = false) {
        rule.waitUntil(LOAD_TIMEOUT_MS) { rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(text, substring = substring).assertIsDisplayed()
    }

    private fun back() {
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    private fun scrollTo(text: String) {
        rule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(text))
        rule.waitForIdle()
        awaitDisplayed(text)
    }

    @Test fun `plugins list keeps its position after opening a plugin and going back`() {
        launch(ShortcutTarget.HARDWARE_PLUGINS, "Plugin 00")
        scrollTo("Plugin ${COUNT - 3}")
        rule.onNodeWithText("Plugin ${COUNT - 3}").performClick()
        rule.waitForIdle()
        awaitDisplayed("Plugin ${COUNT - 3}")
        back()
        awaitDisplayed("Plugin ${COUNT - 3}")
        rule.onNodeWithText("Plugin 00").assertDoesNotExist()
    }

    @Test fun `interfaces list keeps its position after opening an interface and going back`() {
        launch(ShortcutTarget.HARDWARE_INTERFACES, "if00")
        scrollTo("if${COUNT - 3}")
        rule.onNodeWithText("if${COUNT - 3}", substring = true).performClick()
        rule.waitForIdle()
        back()
        awaitDisplayed("if${COUNT - 3}", substring = true)
    }

    @Test fun `each Hardware tab keeps its own scroll position when switching tabs`() {
        launch(ShortcutTarget.HARDWARE_PLUGINS, "Plugin 00")
        scrollTo("Plugin ${COUNT - 3}")
        rule.onNodeWithText("Interfaces", substring = true).performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Plugin ${COUNT - 3}").assertDoesNotExist()
        rule.onNodeWithText("Plugins", substring = true).performClick()
        rule.waitForIdle()
        awaitDisplayed("Plugin ${COUNT - 3}")
    }

    @Test fun `tokens list keeps its position after opening a token and going back`() {
        launch(ShortcutTarget.ACCESS_TOKENS, "client00")
        scrollTo("client${COUNT - 3}")
        rule.onNodeWithText("client${COUNT - 3}").performClick()
        rule.waitForIdle()
        back()
        awaitDisplayed("client${COUNT - 3}")
        rule.onNodeWithText("client00").assertDoesNotExist()
    }

    @Test fun `a configuration change with a plugin open keeps the list position behind it`() {
        launch(ShortcutTarget.HARDWARE_PLUGINS, "Plugin 00")
        scrollTo("Plugin ${COUNT / 2}")
        rule.onNodeWithText("Plugin ${COUNT / 2}").performClick()
        rule.waitForIdle()
        // The activity is recreated (as by a rotation) with the detail open. The window stays as tall, so the same
        // rows fit; a shorter one would push the scrolled-to row off the bottom.
        RuntimeEnvironment.setQualifiers("w411dp-h891dp-port-night-xxhdpi")
        scenario!!.recreate()
        rule.waitForIdle()
        // The detail page names it too; its data is loaded in the background again by the recreated activity.
        awaitDisplayed("Plugin ${COUNT / 2}")
        back()
        awaitDisplayed("Plugin ${COUNT / 2}")
        rule.onNodeWithText("Plugin 00").assertDoesNotExist()
    }

    private companion object {
        const val COUNT = 30
        const val LOAD_TIMEOUT_MS = 10_000L
    }
}
