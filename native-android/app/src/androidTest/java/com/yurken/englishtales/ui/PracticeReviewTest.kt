package com.yurken.englishtales.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.yurken.englishtales.R
import com.yurken.englishtales.data.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class PracticeReviewTest {
    @get:Rule val compose=createComposeRule()
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    @Before fun catalog() { LearningContent.initialize(context) }

    @Test fun retryRestoresOnlyTheMistakeAndDoesNotWriteLearningCredit() {
        val words=(1..2).map {WordInfo("glossary:test$it","test$it","anlam$it","","")}
        val ids=words.map {it.id}
        val snapshot=LearningSnapshot(savedWordIds=ids.toSet(),personalWords=words.associateBy {it.id})
        val starts=mutableListOf<String>()
        val reviews=mutableListOf<Pair<String,Boolean>>()
        val completions=mutableListOf<Int>()
        val restoration=StateRestorationTester(compose)
        restoration.setContent {EnglishTalesTheme {
            PracticeScreen(snapshot,{score,_,_,_,_ ->completions+=score},{id,ok ->reviews+=id to ok},PaddingValues(),
                {key,_,_ ->starts+=key},{_,_ ->},{},launchId="review",launchWordIds=ids)
        }}
        compose.waitUntil(10_000) {starts.isNotEmpty()}
        val missed=words.first {compose.onAllNodesWithText(it.word).fetchSemanticsNodes().isNotEmpty()}
        val other=words.single {it!=missed}
        compose.onAllNodes(isSelectable() and !hasText(missed.translation)).onFirst().performClick()
        compose.onNodeWithText(context.getString(R.string.anladim_devam_et)).performScrollTo().performClick()
        compose.onNodeWithText(other.translation).performClick()
        compose.waitUntil(5_000) {completions.isNotEmpty()}
        restoration.emulateSavedInstanceStateRestore()
        val retry=context.resources.getQuantityString(R.plurals.retry_mistakes,1,1)
        compose.onNodeWithText(retry).performScrollTo().performClick()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText(missed.word).assertExists()
        compose.onNodeWithText(other.word).assertDoesNotExist()
        compose.onNodeWithText(missed.translation).performClick()
        compose.waitUntil(5_000) {compose.onAllNodesWithText("1 / 1 doğru").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText(retry).assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(1,starts.size)
            assertEquals(listOf(1),completions)
            assertEquals(listOf(missed.id to false,other.id to true),reviews)
        }
    }

    @Test fun aMatchingLaunchIsConsumedOnceAndAnActiveBoardSurvivesRestore() {
        val starts=mutableListOf<String>()
        val restoration=StateRestorationTester(compose)
        restoration.setContent {EnglishTalesTheme {
            PracticeScreen(LearningSnapshot(),{_,_,_,_,_ ->},{_,_ ->},PaddingValues(),
                {key,kind,_ ->assertEquals("match",kind);starts+=key},{_,_ ->},{},launchId="quick",launchMode="match")
        }}
        compose.onNodeWithText("Kelimeleri eşleştirin").assertExists()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Kelimeleri eşleştirin").assertExists()
        compose.runOnIdle {assertEquals(1,starts.distinct().size)}
    }

    @Test fun readingSelectionSurvivesRestoreAndCanBeCleared() {
        val story=LearningContent.stories.first {LearningContent.wordsForStory(it).size>=3}.copy(questions=emptyList())
        val words=LearningContent.wordsForStory(story).take(5)
        val snapshot=LearningSnapshot(savedWordIds=setOf(words.first().id))
        var selected: List<String>?=null
        var home=false
        val restoration=StateRestorationTester(compose)
        restoration.setContent {EnglishTalesTheme {ReadingResultScreen(story,snapshot,{selected=it},{home=true})}}
        fun row(i: Int)=compose.onNode(hasText(words[i].word) and isToggleable())
        row(0).assertIsOn().performScrollTo().performClick()
        row(1).assertIsOn().performScrollTo().performClick()
        restoration.emulateSavedInstanceStateRestore()
        row(1).assertIsOff()
        val count=words.size-2
        val label=context.resources.getQuantityString(R.plurals.save_and_practice,count,count)
        compose.onNodeWithText(label).performScrollTo().performClick()
        compose.runOnIdle {assertEquals(words.drop(2).map {it.id},selected);selected=null}
        for(i in 2..words.lastIndex) row(i).performScrollTo().performClick()
        compose.onNodeWithText(context.getString(R.string.gunluk_planima_don)).performScrollTo().performClick()
        compose.runOnIdle {assertTrue(home);assertNull(selected)}
    }

    @Test fun wordsSavedWhileReadingStillOfferPractice() {
        val story=LearningContent.stories.first {LearningContent.wordsForStory(it).size>=3}.copy(questions=emptyList())
        val ids=LearningContent.wordsForStory(story).take(5).map {it.id}
        var selected: List<String>?=null
        compose.setContent {EnglishTalesTheme {ReadingResultScreen(story,LearningSnapshot(savedWordIds=ids.toSet()),{selected=it},{})}}
        compose.onNodeWithText(context.resources.getQuantityString(R.plurals.practice_selected,ids.size,ids.size)).performScrollTo().performClick()
        compose.runOnIdle {assertEquals(ids,selected)}
    }
}
