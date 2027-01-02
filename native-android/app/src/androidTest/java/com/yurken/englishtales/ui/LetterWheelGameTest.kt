package com.yurken.englishtales.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.yurken.englishtales.data.LearningContent
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class LetterWheelGameTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val owner = "wheel-test-" + UUID.randomUUID()
    private var size by mutableStateOf(DpSize(360.dp, 720.dp))

    @Before fun content() = LearningContent.initialize(context)

    /**
     * Release 61 scan: with the phone on its side the ring got no height, its inner space went below zero
     * and the negative padding closed the app. The wheel must stay playable in a short or tiny window.
     */
    @Test fun theWheelSurvivesAPhoneOnItsSideAndATinyWindow() {
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(size)) {
                EnglishTalesTheme { CompositionLocalProvider(LocalCombo provides remember { ComboState() }) { LetterWheelGame(owner, "A1", PaddingValues()) {} } }
            }
        }
        compose.onNodeWithTag("wheel_start").performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("wheel_game").fetchSemanticsNodes().isNotEmpty() }
        for (next in listOf(DpSize(720.dp, 330.dp), DpSize(360.dp, 250.dp), DpSize(120.dp, 90.dp), DpSize(24.dp, 24.dp), DpSize(720.dp, 330.dp))) {
            compose.runOnIdle { size = next }
            compose.waitForIdle()
            compose.onNodeWithTag("wheel_game").assertExists()
        }
        // On its side the page scrolls, so the buttons and the keys can still be reached.
        compose.onNodeWithTag("wheel_pass").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithTag("wheel_key_A").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { size = DpSize(360.dp, 720.dp) }
        compose.onNodeWithTag("wheel_answer").assertIsDisplayed()
    }
}
