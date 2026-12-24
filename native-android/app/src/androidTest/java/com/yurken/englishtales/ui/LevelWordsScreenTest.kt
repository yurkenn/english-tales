package com.yurken.englishtales.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yurken.englishtales.R
import com.yurken.englishtales.data.*
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LevelWordsScreenTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private var snapshot by mutableStateOf(LearningSnapshot(level = "A2"))
    private var practised = emptyList<String>()

    @Before fun load() = LearningContent.initialize(context)

    private fun open() = compose.setContent {
        EnglishTalesTheme {
            LevelWordsScreen(snapshot, {}, { words ->
                snapshot = snapshot.copy(savedWordIds = snapshot.savedWordIds + words.map { it.id },
                    personalWords = snapshot.personalWords + words.filter(Glossary::isLookupOnly).associateBy { it.id })
            }) { practised = it }
        }
    }

    @Test fun aSetIsAddedAndThenPractised() {
        open()
        compose.onNodeWithText("A2").assertIsSelected()
        val set = LearningContent.levelWords.sets.getValue("A2").first()
        compose.onAllNodesWithTag("word_set").onFirst().performClick()
        val first = LearningContent.levelWords.word(set.words.first())!!
        compose.onNodeWithText(first.example).assertIsDisplayed()
        compose.onNodeWithContentDescription(context.getString(R.string.level_words_add, first.word)).performClick()
        compose.onNodeWithContentDescription(context.getString(R.string.level_words_added, first.word)).assertExists()
        assertEquals(setOf(first.id), snapshot.savedWordIds)

        compose.onNodeWithText(context.getString(R.string.level_words_add_all)).performClick()
        assertEquals(set.words.size, snapshot.savedWordIds.size)
        compose.onNodeWithText(context.getString(R.string.level_words_practice, 5)).performClick()
        assertEquals(5, practised.size)
        // Practice finds every one of them in My Words.
        assertEquals(practised, practised.mapNotNull(snapshot::wordFor).map { it.id })
    }

    @Test fun anotherLevelShowsItsOwnSets() {
        open()
        compose.onNodeWithText("B2").performClick()
        compose.onNodeWithText("B2").assertIsSelected()
        val set = LearningContent.levelWords.sets.getValue("B2").first()
        compose.onNodeWithText(set.words.take(3).joinToString(", ") + "…").assertIsDisplayed()
    }
}
