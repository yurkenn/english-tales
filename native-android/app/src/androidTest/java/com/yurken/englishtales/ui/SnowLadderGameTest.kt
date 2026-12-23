package com.yurken.englishtales.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.yurken.englishtales.R
import com.yurken.englishtales.ads.*
import com.yurken.englishtales.data.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class SnowLadderGameTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val owner = "snow-test-" + UUID.randomUUID()
    private val ladders by lazy { SnowLadders.parse(context.assets.open("ladders/snow.json").bufferedReader().use { it.readText() }) }

    @Before fun content() = LearningContent.initialize(context)

    private fun open(level: SnowLevel, fontScale: Float = 1f, premium: Boolean = false, ads: CompletionAds = CompletionAds.None) {
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(fontScale) then DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 640.dp))) {
                EnglishTalesTheme { CompositionLocalProvider(LocalCombo provides remember { ComboState() }, LocalPremium provides premium, LocalCompletionAds provides ads) { SnowLadderGame(owner, level.name, PaddingValues()) {} } }
            }
        }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("snow_stage_1").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("snow_stage_2").assertIsNotEnabled()
        compose.onNodeWithTag("snow_stage_1").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("snow_clue").fetchSemanticsNodes().isNotEmpty() }
    }

    /** Plays one step the way a learner does: place first when the level asks for it, then the letter. */
    private fun climb(level: SnowLevel, step: SnowStep) {
        if (step.move == SnowMove.Drop) compose.onNodeWithTag("snow_tile_${step.at}").performScrollTo().performClick()
        else {
            if (!level.guided) {
                // The gap starts after the last letter; a tap on a letter moves it to that letter's near side.
                if (step.move == SnowMove.Change || step.at < step.from.length) compose.onNodeWithTag("snow_tile_${step.at}").performScrollTo().performClick()
            }
            compose.onNodeWithTag("snow_letter_${step.letter}").performScrollTo().performClick()
        }
        compose.waitForIdle()
    }

    private fun play(level: SnowLevel, fontScale: Float = 1f) {
        open(level, fontScale)
        val words = ladders.stages.getValue(level).first()
        words.zipWithNext { a, b -> climb(level, SnowStep(a, b)) }
        compose.waitUntil(10_000) { compose.onAllNodesWithText(context.getString(R.string.snow_summit)).fetchSemanticsNodes().isNotEmpty() }
        val results = SnowResults(context, owner)
        assertEquals(3, results.stars(level, 0))
        assertTrue(results.open(level, 1))
        // One flake for the climb, one for each new star and one from each present on the way.
        val climbs = words.size - 1
        assertEquals(SnowResults.START_FLAKES + 4 + (1..climbs).count { SnowRun.hasGift(it, climbs) }, results.flakes)
        assertTrue(results.record(level, 0) >= climbs * SnowRun.CLIMB)
    }

    @Test fun aGuidedClimbReachesTheTop() = play(SnowLevel.A1)
    @Test fun aFreeClimbReachesTheTop() = play(SnowLevel.B1)
    @Test fun theLongestLevelFitsASmallPhoneWithLargeText() = play(SnowLevel.B2, 2f)

    private fun miss(step: SnowStep, times: Int) {
        SnowLadders.letters(step, SnowLevel.A1.letters).filter { it != step.letter }.take(times).forEach { wrong ->
            compose.onNodeWithTag("snow_letter_$wrong").performScrollTo().performClick()
            compose.mainClock.advanceTimeBy(1_000)
            compose.waitForIdle()
            // The same wrong letter cannot cost a second life.
            if (compose.onAllNodesWithTag("snow_out").fetchSemanticsNodes().isEmpty()) compose.onNodeWithTag("snow_letter_$wrong").assertIsNotEnabled()
        }
    }

    /** Two misses on the first step and one on the second, so there is a place to keep or to lose. */
    private fun missThreeTimes() {
        val words = ladders.stages.getValue(SnowLevel.A1).first()
        miss(SnowStep(words[0], words[1]), 2)
        climb(SnowLevel.A1, SnowStep(words[0], words[1]))
        miss(SnowStep(words[1], words[2]), 1)
    }

    /** The word the learner stands on: 0 at the bottom. */
    private fun assertStep(step: Int) = compose.onNodeWithContentDescription(context.getString(R.string.quest_progress, step, ladders.stages.getValue(SnowLevel.A1).first().size - 1)).assertExists()

    private fun lives(id: Int, vararg args: Any) = compose.onNodeWithTag("snow_lives").assertContentDescriptionEquals(context.getString(id, *args))

    @Test fun aHintCostsAFlakeAndAWrongLetterOneLife() {
        open(SnowLevel.A1)
        val words = ladders.stages.getValue(SnowLevel.A1).first()
        val step = SnowStep(words[0], words[1])
        compose.onNodeWithTag("snow_hint").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(SnowResults.START_FLAKES - 1, SnowResults(context, owner).flakes)
        lives(R.string.snow_lives, 3)
        miss(step, 1)
        lives(R.string.snow_lives, 2)
    }

    @Test fun withoutLivesTheClimbStartsOver() {
        open(SnowLevel.A1)
        missThreeTimes()
        compose.onNodeWithTag("snow_out").assertExists()
        assertStep(1)
        compose.onNodeWithTag("snow_restart").performScrollTo().performClick()
        compose.waitForIdle()
        assertStep(0)
        lives(R.string.snow_lives, 3)
    }

    @Test fun aWatchedAdKeepsThePlaceAndAMissingAdSaysSo() {
        var earned = false
        open(SnowLevel.A1, ads = object : CompletionAds by CompletionAds.None {
            override fun rewardLocal(isCurrent: () -> Boolean, onFinished: (Boolean) -> Unit) = onFinished(earned)
        })
        missThreeTimes()
        // Leaving does not bring the lives back.
        assertTrue(SnowResults(context, owner).resume(SnowLevel.A1, 0, ladders.stages.getValue(SnowLevel.A1).first())!!.out)
        compose.onNodeWithTag("snow_revive").performScrollTo().performClick()
        compose.onNodeWithText(context.getString(R.string.snow_ad_failed)).assertExists()
        earned = true
        compose.onNodeWithTag("snow_revive").performScrollTo().performClick()
        compose.waitForIdle()
        assertStep(1)
        lives(R.string.snow_lives, 3)
    }

    @Test fun aWrongPlaceIsNamedAndSwitchedOff() {
        open(SnowLevel.B1)
        val words = ladders.stages.getValue(SnowLevel.B1).first()
        val step = SnowStep(words[0], words[1])
        assertEquals("the first B1 step changes a letter", SnowMove.Change, step.move)
        val place = step.from.indices.first { it != step.at }
        compose.onNodeWithTag("snow_tile_$place").performScrollTo().performClick()
        compose.onNodeWithTag("snow_letter_${step.letter}").performScrollTo().performClick()
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
        compose.onNodeWithText(context.getString(R.string.snow_wrong_place), substring = true).assertExists()
        climb(SnowLevel.B1, step)
        lives(R.string.snow_lives, 2)
    }

    @Test fun aPresentGivesItsSnowflakeOnce() {
        val results = SnowResults(context, owner)
        assertTrue(results.openGift(SnowLevel.A1, 0, 3))
        assertTrue(!results.openGift(SnowLevel.A1, 0, 3))
        assertEquals(SnowResults.START_FLAKES + 1, results.flakes)
    }

    @Test fun premiumNeverRunsOutOfLives() {
        open(SnowLevel.A1, premium = true)
        missThreeTimes()
        lives(R.string.snow_lives_free)
        compose.onNodeWithTag("snow_out").assertDoesNotExist()
        compose.onNodeWithTag("snow_clue").assertExists()
        compose.onNodeWithText(context.getString(R.string.snow_life_lost), substring = true).assertDoesNotExist()
    }
}
