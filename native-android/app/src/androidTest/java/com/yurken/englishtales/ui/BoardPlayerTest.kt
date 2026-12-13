package com.yurken.englishtales.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.yurken.englishtales.AppLanguage
import com.yurken.englishtales.R
import com.yurken.englishtales.data.*
import java.util.UUID
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class BoardPlayerTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val lang get() = AppLanguage.languageCode(context.resources.configuration.locales[0])
    private val owner = LearningOwner.Account(UUID.randomUUID().toString())
    private val results by lazy { SceneResults(context, owner.id) }
    private var closed = 0
    private lateinit var game: BoardRound
    private lateinit var restore: StateRestorationTester

    @After fun erase() = DeletedAccountPreferences.erase(context, owner)

    private fun start(id: String, landscape: Boolean = false) {
        game = context.assets.boardRound(id)
        val art = context.assets.boardArt(game)
        results.sound = false
        restore = StateRestorationTester(compose)
        restore.setContent {
            val size = if (landscape) DpSize(640.dp, 320.dp) else DpSize(320.dp, 640.dp)
            DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(2f) then DeviceConfigurationOverride.ForcedSize(size)) {
                EnglishTalesTheme(dark = true) {
                    BoardPlayer(BoardRun(game), art, PaddingValues(), results, still = true) { closed++ }
                }
            }
        }
    }

    private fun action(text: String) {
        compose.onNode(hasText(text) and hasClickAction()).performScrollTo().assertIsEnabled()
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
            .performSemanticsAction(SemanticsActions.OnClick)
    }
    private fun tap(id: Int) = action(context.getString(id))
    private fun submit() = action(game.ui.getValue("submit")[lang])
    private fun enter(vararg ids: String) {
        if (game.board == Board.FILM) {
            val n = ids.single().toFloat()
            compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
                .performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(n) }
        } else ids.forEach { action(game.items.getValue(it).name[lang]) }
    }
    private fun back() {
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.runOnIdle { assertEquals(1, closed) }
    }

    private fun perfect(id: String, vararg answers: String) {
        start(id)
        answers.forEachIndexed { i, value ->
            val step = game.steps[i]
            compose.onNodeWithText(step.cue.text["en"]).assertExists()
            if (lang != "en") compose.onNodeWithText(step.cue.text[lang]).assertDoesNotExist()
            enter(*value.split(" ").toTypedArray())
            submit()
            compose.onNodeWithText(step.success[lang]).assertExists()
            if (lang != "en") compose.onNodeWithText(step.cue.text[lang]).assertExists()
            tap(if (i == 2) R.string.listen_finish else R.string.scene_continue)
        }
        compose.onNodeWithContentDescription(context.getString(R.string.result_stars, 3)).assertExists()
        assertEquals(3, results.best(game))
        assertTrue(requireNotNull(results.resume(game)).finished)
        tap(R.string.scene_again)
        assertEquals(0, results.resume(game)?.answered)
        assertEquals(3, results.best(game))
        back()
        erase()
        assertNull(results.best(game))
        assertNull(results.resume(game))
    }

    @Test fun perfectStack() = perfect("scoops", "berry lemon", "lemon choc lemon", "lemon choc berry")
    @Test fun perfectFilm() = perfect("shutter", "3", "4", "8")
    @Test fun perfectRoute() = perfect("airmail", "tent castle", "light castle tent", "light tent mill")

    private fun mistake(id: String, wrong: String, key: String, name: String? = null) {
        start(id, landscape = true)
        val step = game.steps.first()
        val answer = wrong.split(" ")
        enter(*answer.toTypedArray())
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithText(game.summary(answer, lang)).assertExists()
        val expected = if (game.board == Board.FILM) requireNotNull(step.reactions[6])[lang]
            else game.ui.getValue(key)[lang].replace("{name}", game.items.getValue(requireNotNull(name)).name[lang])
        val hint = context.getString(R.string.gap_hint, step.hint[lang])
        submit()
        compose.onNodeWithText(expected).assertExists()
        compose.onNodeWithText(hint).assertDoesNotExist()
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithText(expected).assertExists()
        tap(R.string.board_edit)
        submit()
        compose.onNodeWithText(hint).assertExists()
        tap(R.string.board_edit)
        if (game.board != Board.FILM) repeat(answer.size) { tap(R.string.board_undo) }
        enter(*step.accepted.first().toTypedArray())
        submit()
        assertEquals(0, results.resume(game)?.stars)
        assertEquals(1, results.resume(game)?.answered)
        back()
    }

    @Test fun wrongFlavour() = mistake("scoops", "choc berry", "swap", "lemon")
    @Test fun afterSunset() = mistake("shutter", "7", "sunGone")
    @Test fun extraIsland() = mistake("airmail", "castle light", "extra", "light")

    @Test fun drawAcrossIslandsAndTapAnother() {
        start("airmail")
        compose.onNodeWithTag("board-stage").performTouchInput {
            down(Offset(width * .24f, height * .24f))
            moveTo(Offset(width * .76f, height * .24f))
            up()
            click(Offset(width * .76f, height * .74f))
        }
        compose.waitForIdle()
        assertEquals(listOf("castle", "tent", "light"), results.resume(game)?.answer)
    }

    @Test fun scrubAndStepBothWays() {
        start("shutter")
        compose.onNodeWithTag("board-stage").performTouchInput { swipeRight() }
        compose.waitForIdle()
        assertEquals(10, results.resume(game)?.frame)
        fun button(key: String) = compose.onNodeWithContentDescription(game.ui.getValue(key)[lang]).performScrollTo().performClick()
        button("back")
        compose.waitForIdle()
        assertEquals(9, results.resume(game)?.frame)
        button("forward")
        compose.waitForIdle()
        assertEquals(10, results.resume(game)?.frame)
    }
}
