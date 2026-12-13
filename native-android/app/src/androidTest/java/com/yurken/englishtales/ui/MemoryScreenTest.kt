package com.yurken.englishtales.ui

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.yurken.englishtales.R
import com.yurken.englishtales.data.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class MemoryScreenTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var f: MemoryFixture
    @Before fun setup() {
        LearningContent.initialize(context)
        f = MemoryFixture()
    }
    private fun tag(id: String) = compose.onNodeWithTag(id)
    private fun text(id: Int) = compose.onNodeWithText(context.getString(id))
    private fun click(id: Int) = text(id).performScrollTo().performClick()

    @Test fun entryCardsHaveSeparateDestinations() {
        var showWords by mutableStateOf(false)
        var opened = false
        compose.setContent { EnglishTalesTheme {
            if (showWords) SavedWordsScreen(f.snapshot, {}, {}, onTrail = { opened = true })
            else PracticeScreen(f.snapshot, { _,_,_,_,_ -> }, { _,_ -> },
                androidx.compose.foundation.layout.PaddingValues(), { _,_,_ -> }, { _,_ -> }, {},
                onMemoryCheck = { showWords = true })
        } }
        tag("check_card").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        tag("trail_card").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle { assertTrue(opened) }
    }

    @Test fun trailSampleCreatesOnlyOneListAndRowsOpenTheOriginalStory() {
        var book by mutableStateOf(f.empty)
        var opened: Story? = null
        var plans = false
        compose.setContent { EnglishTalesTheme {
            TrailScreen(book, f.selection, if (book.sampledTrail) MemoryAccess.Plans else MemoryAccess.Sample,
                MemoryActions(plans = { plans = true }, read = { story, _ -> opened = story }, edit = { book = it(book) }))
        } }
        text(R.string.memory_trail_sample).assertExists()
        tag("trail_make").performScrollTo().performClick()
        val first = f.selection.current(book.trail!!).first().scene
        compose.onNodeWithText(first.line.english).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(first.story, opened) }
        tag("trail_make").assertDoesNotExist()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("memory_plans"))
        tag("memory_plans").performClick()
        compose.runOnIdle { assertTrue(plans) }
    }

    @Test fun markedListOffersANewSelectionAndEmptyListOffersLibrary() {
        var view by mutableStateOf(f.selection)
        var browsed = false
        compose.setContent { EnglishTalesTheme {
            TrailScreen(f.listed, view, MemoryAccess.Open, MemoryActions(browse = { browsed = true }))
        } }
        text(R.string.okuma_tamamlandi).assertExists()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("trail_next"))
        tag("trail_next").performClick()
        tag("trail_make").assertExists()
        compose.runOnIdle { view = f.noWords }
        tag("memory_browse").performScrollTo().performClick()
        compose.runOnIdle { assertTrue(browsed) }
    }

    @Test fun waitingTooEarlyAndSampleReadyNeverChargeOnEntry() {
        var access by mutableStateOf(MemoryAccess.Waiting)
        var ready by mutableStateOf(false)
        var book = f.empty
        compose.setContent { EnglishTalesTheme {
            CheckScreen(f.empty, f.catalog, if (ready) f.questions else emptyList(), f.now, access,
                MemoryActions(edit = { book = it(book) }))
        } }
        tag("memory_plans").assertDoesNotExist()
        compose.runOnIdle { access = MemoryAccess.Sample }
        tag("memory_browse").assertHasClickAction()
        tag("check_start").assertDoesNotExist()
        compose.runOnIdle { ready = true; assertFalse(book.sampledCheck) }
        text(R.string.memory_check_sample).assertExists()
        tag("check_start").performScrollTo().performClick()
        compose.runOnIdle { assertTrue(book.sampledCheck); assertNotNull(book.run) }
    }

    @Test fun restoredFeedbackCannotChangeFirstAttemptAndMissingVoiceUsesFrozenGap() {
        var book by mutableStateOf(MemoryCodec.decode("guest", MemoryCodec.encode(f.feedback)))
        compose.setContent { EnglishTalesTheme {
            val run = book.run
            if (run != null) MemoryRound(run, MemoryActions(edit = { book = it(book) }), fixedMemoryVoice(false))
            else CheckScreen(book, f.catalog, null, f.now, MemoryAccess.Plans, f.actions)
        } }
        tag("check_option_0").assertIsNotEnabled()
        click(R.string.listen_next)
        for (i in 1..f.last) {
            val question = f.questions[i]
            compose.onNodeWithText(question.prompt.masked).assertExists()
            tag("check_option_${question.correct(false)}").performScrollTo().performClick()
            click(R.string.listen_check)
            click(if (i == f.last) R.string.listen_finish else R.string.listen_next)
        }
        tag("check_result").assertExists()
        tag("check_compare").assertDoesNotExist()
        tag("memory_plans").assertHasClickAction()
        compose.runOnIdle { assertEquals(1, book.history.single().answers.count { !it.right }) }
    }

    @Test fun listeningHidesEnglishUntilChecked() {
        var book by mutableStateOf(f.feedback.next(0,f.now))
        compose.setContent { EnglishTalesTheme {
            MemoryRound(book.run!!, MemoryActions(edit = { book = it(book) }), fixedMemoryVoice())
        } }
        val q = f.listening.question
        text(R.string.listen_instruction).assertExists()
        compose.onNodeWithText(q.prompt.sentence).assertDoesNotExist()
        tag("check_option_${q.correct(true)}").performScrollTo().performClick()
        click(R.string.listen_check)
        compose.onNodeWithText(q.prompt.sentence).assertExists()
        compose.runOnIdle { assertTrue(book.run!!.checked!!.audio) }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun narrowDarkRtlResultShowsOnlyComparableHistoryAndOpensMissedSentence() {
        var opened: Pair<String,String?>? = null
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(320.dp,640.dp)) then
                DeviceConfigurationOverride.FontScale(2f)) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    EnglishTalesTheme(dark=true) {
                        CheckScreen(f.compared, f.catalog, f.questions, f.now, MemoryAccess.Open,
                            MemoryActions(read = { story, line -> opened = story.id to line }))
                    }
                }
            }
        }
        tag("check_compare").assertExists()
        tag("check_due").assertExists()
        tag("check_start").assertDoesNotExist()
        tag("check_see").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        val missed = f.result.answers.single { !it.right }
        compose.runOnIdle { assertEquals(missed.story to missed.line, opened) }
        tag("check_history_0").performScrollTo().performClick()
        compose.onAllNodesWithTag("check_result").assertCountEquals(2)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun landscapeAtDoubleSizeCanSubmitAndLeave() {
        var book by mutableStateOf(f.started)
        var left = false
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(640.dp,320.dp)) then
                DeviceConfigurationOverride.FontScale(2f)) {
                EnglishTalesTheme {
                    MemoryRound(book.run!!, MemoryActions(back = { left = true }, edit = { book = it(book) }), fixedMemoryVoice())
                }
            }
        }
        tag("check_option_1").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        click(R.string.listen_check)
        compose.onNodeWithContentDescription(context.getString(R.string.geri)).performScrollTo().performClick()
        compose.runOnIdle { assertTrue(left); assertNotNull(book.run!!.checked) }
    }
}
