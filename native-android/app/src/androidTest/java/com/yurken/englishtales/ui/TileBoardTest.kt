package com.yurken.englishtales.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test

class TileBoardTest {
    @get:Rule val compose = createComposeRule()
    private var width by mutableStateOf(0.dp)
    private var uniform by mutableStateOf(false)

    /** Crashlytics, 2.5.0: a board measured narrower than its own gap asked its tiles for a negative width. */
    @Test fun aBoardNarrowerThanItsGapDoesNotCrashAndRecovers() {
        compose.setContent {
            EnglishTalesTheme {
                Box(Modifier.width(width)) {
                    TileBoard(2, uniform = uniform) { Text("Bir"); Text("İki"); Text("Üç") }
                }
            }
        }
        for (next in listOf(false, true)) {
            compose.runOnIdle { uniform = next; width = 0.dp }
            compose.waitForIdle()
            compose.runOnIdle { width = 4.dp }
            compose.waitForIdle()
            compose.runOnIdle { width = 240.dp }
            compose.onNodeWithText("Üç").assertIsDisplayed()
        }
    }
}
