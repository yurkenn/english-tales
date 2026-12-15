package com.yurken.englishtales.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

/** The animated games row: every card, Pip's game included, has one width and one height. */
class GameTilesTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun row(fontScale: Float, name: String) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                EnglishTalesTheme { Column { SceneCards("tiles-test", {}) { PipGameCard("tiles-test") {} } } }
            }
        }
        // The episode and board cards load off the main thread.
        val deadline = System.currentTimeMillis() + 30_000
        while (compose.onAllNodesWithTag("game_tile", useUnmergedTree = true).fetchSemanticsNodes().size <= 4 && System.currentTimeMillis() < deadline) {
            compose.mainClock.advanceTimeBy(500); Thread.sleep(200)
        }
        compose.waitForIdle()
        val tiles = compose.onAllNodesWithTag("game_tile", useUnmergedTree = true).fetchSemanticsNodes()
        val expected = context.assets.list("scenes").orEmpty().count { "episode.json" in context.assets.list("scenes/$it").orEmpty() } +
            context.assets.list("boards").orEmpty().size + 1
        assertEquals(expected, tiles.size)
        val sizes = tiles.map { it.size }
        assertTrue("card sizes at font scale $fontScale: $sizes", sizes.distinct().size == 1)
        // A picture of the row for a person to look at; it is not compared.
        save(compose.onRoot().captureToImage().asAndroidBitmap(), name)
    }

    private fun save(bitmap: Bitmap, name: String) {
        val dir = File(context.getExternalFilesDir(null), "tiles").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun cardsShareOneSize() = row(1f, "normal")
    @Test fun cardsShareOneSizeWithLargeText() = row(1.3f, "large")
}
