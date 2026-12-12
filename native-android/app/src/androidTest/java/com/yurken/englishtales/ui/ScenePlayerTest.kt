package com.yurken.englishtales.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.yurken.englishtales.R
import com.yurken.englishtales.data.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ScenePlayerTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val episode by lazy { context.assets.sceneEpisode("the_magic_box") }
    private val art by lazy { context.assets.sceneArt(episode) }
    private val first by lazy { SceneRun(episode, 42).advance().advance().advance() }
    private val steps = mutableListOf<SceneRun>()

    @Composable private fun Player(start: SceneRun = SceneRun(episode, 42), still: Boolean = true) {
        EnglishTalesTheme {
            ScenePlayer(start, art, PaddingValues(), false, { steps += it }, {}, still) {}
        }
    }

    private fun click(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()
    private fun tap(id: Int) = click(context.getString(id))
    private fun progress(count: Int) = compose.onNodeWithText(context.getString(R.string.quest_progress, count, 3)).assertExists()
    private fun order() = compose.onAllNodes(isSelectable()).fetchSemanticsNodes()
        .map { it.config[SemanticsProperties.Text].single().text }

    @Test fun perfectRunRecapAndRestart() {
        compose.setContent { Player() }
        progress(0)
        repeat(3) { tap(R.string.scene_continue) }
        click("Get in the box!")
        progress(1)
        repeat(4) { tap(R.string.scene_continue) }
        click("Get on the box!")
        progress(2)
        repeat(3) { tap(R.string.scene_continue) }
        click("Get under the box!")
        progress(3)
        repeat(3) { tap(R.string.scene_continue) }
        compose.onNodeWithContentDescription(context.getString(R.string.result_stars, 3)).assertExists()
        first.options.forEach { compose.onNodeWithText(it.line.text["en"]).assertExists() }
        compose.runOnIdle { assertTrue(steps.last().finished) }
        tap(R.string.scene_again)
        progress(0)
        compose.onNodeWithText("Welcome to our magic show!").assertExists()
    }

    @Test fun wrongReactionReturnsToDisabledCardAndCostsOneStar() {
        compose.setContent { Player(first) }
        val before = order()
        click("Get on the box!")
        compose.onNodeWithText("I’m on the box. Hi, everyone!").assertExists()
        tap(R.string.tekrar_dene)
        assertEquals(before, order())
        compose.onNodeWithText("Get on the box!").assertIsNotEnabled()
        progress(0)
        click("Get in the box!")
        progress(1)
        compose.runOnIdle { assertEquals(0, steps.last().stars) }
    }

    @Test fun recreationPreservesAttemptsOrderAndCueReplay() {
        val restore = StateRestorationTester(compose)
        restore.setContent { Player(first) }
        val before = order()
        click("Get under the box!")
        restore.emulateSavedInstanceStateRestore()
        tap(R.string.tekrar_dene)
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithContentDescription(context.getString(R.string.scene_replay)).performClick()
        compose.onNodeWithText("First, make me disappear!").assertExists()
        tap(R.string.scene_continue)
        assertEquals(before, order())
        compose.onNodeWithText("Get under the box!").assertIsNotEnabled()
    }

    @Test fun doubleTextOnNarrowPhoneCanScrollToLastOptionAndContinue() {
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(2f) then
                DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 640.dp))) { Player(first) }
        }
        val option = first.options.last()
        compose.onNodeWithText(option.line.text["en"]).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        tap(if (option.correct) R.string.scene_continue else R.string.tekrar_dene)
        compose.runOnIdle { assertEquals(2, steps.size) }
    }

    @Test fun playCardHidesNavigationAndResumesWithoutWordOrSessionWrites() {
        LearningContent.initialize(context)
        val owner = java.util.UUID.randomUUID().toString()
        val local = SceneResults(context, owner)
        local.sound = false
        local.save(first)
        var active = false
        try {
            compose.setContent { EnglishTalesTheme {
                PracticeScreen(LearningSnapshot(ownerId = owner), { _,_,_,_,_ -> fail() }, { _,_ -> fail() },
                    PaddingValues(), { _,_,_ -> fail() }, { _,_ -> fail() }, { fail() }, onSessionActive = { active = it })
            } }
            fun openCard() {
                val title = context.getString(R.string.scene_story)
                compose.waitUntil(10_000) { compose.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty() }
                click(title)
                compose.waitUntil(10_000) { compose.onAllNodesWithText("Get in the box!").fetchSemanticsNodes().isNotEmpty() }
                compose.runOnIdle { assertTrue(active) }
            }
            openCard()
            click("Get on the box!")
            tap(R.string.tekrar_dene)
            compose.onNodeWithContentDescription(context.getString(R.string.alistirmadan_cik)).performClick()
            compose.runOnIdle { assertFalse(active) }
            openCard()
            compose.onNodeWithText("Get on the box!").assertIsNotEnabled()
        } finally {
            DeletedAccountPreferences.erase(context, LearningOwner.Account(owner))
        }
    }

    @Test fun restoredResultCanRestartOnceTheHostResumes() {
        val owner = object : LifecycleOwner { override val lifecycle = LifecycleRegistry(this) }
        compose.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.STARTED }
        val end = requireNotNull(SceneRun.restore(episode, "42||hide_in|dance_on|hat_under"))
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) { Player(end) }
        }
        compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        tap(R.string.scene_again)
        progress(0)
        compose.onNodeWithText("Welcome to our magic show!").assertExists()
    }

    @Test fun backgroundSuspendsTheLineUntilResume() {
        val owner = object : LifecycleOwner { override val lifecycle = LifecycleRegistry(this) }
        compose.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) { Player(still = false) }
        }
        compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.CREATED }
        compose.mainClock.advanceTimeBy(10_000)
        compose.onNodeWithText("Welcome to our magic show!").assertExists()
        compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        compose.mainClock.advanceTimeBy(3000)
        compose.onNodeWithText("Mimo does exactly what you say.").assertExists()
    }

    @Test fun animationsOffWaitsForManualAdvance() {
        compose.setContent { Player(still = true) }
        compose.mainClock.advanceTimeBy(30_000)
        compose.onNodeWithText("Welcome to our magic show!").assertExists()
        tap(R.string.scene_continue)
        compose.onNodeWithText("Mimo does exactly what you say.").assertExists()
    }

    @Test fun pauseStopsAutomaticAdvanceAndResumeContinues() {
        compose.setContent { Player(still = false) }
        compose.onNodeWithContentDescription(context.getString(R.string.scene_pause)).performScrollTo().performClick()
        compose.mainClock.advanceTimeBy(10_000)
        compose.onNodeWithText("Welcome to our magic show!").assertExists()
        compose.onNodeWithContentDescription(context.getString(R.string.scene_resume)).performScrollTo().performClick()
        compose.mainClock.advanceTimeBy(3000)
        compose.onNodeWithText("Mimo does exactly what you say.").assertExists()
    }
}
