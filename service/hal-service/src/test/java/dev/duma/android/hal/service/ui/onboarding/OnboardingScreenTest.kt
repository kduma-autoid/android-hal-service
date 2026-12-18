package dev.duma.android.hal.service.ui.onboarding

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.service.ui.preview.PreviewHalState
import dev.duma.android.hal.service.ui.settings.SettingsViewModel
import dev.duma.android.hal.service.ui.theme.HalTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "pl-w411dp-h891dp-port")
class OnboardingScreenTest {
    @get:Rule val rule = createEmptyComposeRule()

    @Test fun temporaryCompletionRestoresUnfinishedSetupWithoutReplayingPrompts() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertTrue(OnboardingPrefs.claimPrompts(context))
        val restore = OnboardingPrefs.temporarilyDoneForTest(context)
        assertTrue(OnboardingPrefs.isDone(context))
        restore()
        assertFalse(OnboardingPrefs.isDone(context))
        assertFalse(OnboardingPrefs.claimPrompts(context))
        OnboardingPrefs.markDone(context)
        OnboardingPrefs.temporarilyDoneForTest(context).invoke()
        assertTrue(OnboardingPrefs.isDone(context))
    }

    @Test fun footerReflectsRequiredOptionalAndCompleteStatesWithoutChangingLabels() {
        val granted = PreviewHalState.allGood
        val sample = mutableStateOf(granted.copy(device = granted.device.copy(setupReady = false)))
        val actions = mutableListOf<String>()
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    HalTheme {
                        OnboardingScreen(
                            state = SettingsViewModel.map(sample.value, PreviewHalState.about),
                            onSetup = {},
                            onSkip = { actions += "skip" },
                            onDone = { actions += "done" },
                        )
                    }
                }
            }

            rule.onNodeWithText("Sprawdzanie urządzeń i uprawnień…").assertExists()
            rule.onNodeWithText("Pomiń").assertIsNotEnabled()
            rule.onNodeWithText("Gotowe").assertIsNotEnabled()

            rule.runOnIdle { sample.value = PreviewHalState.setupNeeded }
            rule.onNodeWithText("Sprawdzanie urządzeń i uprawnień…").assertDoesNotExist()
            rule.onNodeWithText("Dalej").assertDoesNotExist()
            rule.onNodeWithText("Pomiń").assertIsNotEnabled()
            rule.onNodeWithText("Gotowe").assertIsNotEnabled()

            rule.runOnIdle { sample.value = PreviewHalState.running }
            rule.onNodeWithText("Gotowe").assertIsNotEnabled()
            rule.onNodeWithText("Pomiń").assertIsEnabled().performClick()

            rule.runOnIdle { sample.value = PreviewHalState.allGood }
            rule.onNodeWithText("Pomiń").assertIsNotEnabled()
            rule.onNodeWithText("Gotowe").assertIsEnabled().performClick()
            assertEquals(listOf("skip", "done"), actions)
        }
    }
}
