package com.yurken.englishtales.ui

import androidx.compose.runtime.saveable.SaverScope
import com.yurken.englishtales.data.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class PracticeLearningTest {
    private fun word(id: String, text: String, meaning: String) = WordInfo(id, text, meaning, "", "")

    @After fun reset() = LearningContent.resetForTest()

    @Test fun matchingSkipsAmbiguousFacesWithoutDiscardingUsableReplacements() {
        val pool = listOf(word("a","bakery","fırın"), word("b","oven","  fırın "),
            word("c"," BAKERY","pastane"), word("d","oven","horno"),
            word("e","dinner","Akşam  yemeği"), word("f","supper","akşam yemeği"),
            word("g","donkey","حمار"), word("h","ass","حمار"), word("i","smile","gülümseme"))
        assertEquals(listOf("a","d","e","g","i"), matchingBoard(pool).map { it.id })
        assertEquals(listOf(pool.first()), matchingBoard(pool.take(3)))
    }

    @Test fun previewUsesOnlyLinkedSensesInStoryOrderAndStopsAtEight() {
        val verb = word("verb","smile","gülümsemek")
        val noun = word("noun","smile","gülümseme")
        val more = (1..9).map { word("w$it","word$it","meaning$it") }
        val story = Story("morning","Morning","","A1","","","",listOf(
            StorySentence("s1","Mia gave him a smile.",""), StorySentence("s2","More words.","")),
            vocabulary = more + noun, sentenceWordIds = mapOf("s1" to listOf(noun.id), "s2" to more.map { it.id }))
        LearningContent.initializeForTest(listOf(verb) + more, listOf(story))
        assertTrue(storyPreviewWords(story.copy(sentences=emptyList())).isEmpty())
        assertEquals(listOf(noun) + more.take(7), storyPreviewWords(story))
    }

    @Test fun savedGlossaryWordsFollowTheActiveGlossaryAndKeepTheOriginalFallback() {
        val saved = word("glossary:tree","tree","ağaç")
        val snapshot = LearningSnapshot(savedWordIds=setOf(saved.id), personalWords=mapOf(saved.id to saved))
        LearningContent.initializeForTest(listOf(word("tree","tree","árbol")), emptyList())
        val translated = saved.copy(translation="árbol")
        assertEquals(translated, snapshot.wordFor(saved.id))
        assertEquals(listOf(translated), snapshot.savedWordList())
        LearningContent.initializeForTest(emptyList(), emptyList())
        assertEquals(saved, snapshot.wordFor(saved.id))
        assertEquals(listOf(saved), snapshot.savedWordList())
    }

    @Test fun retryKeepsOnlyAvailableMissesWithoutFillingFromDueWords() {
        val first = word("a","book","kitap")
        val due = word("b","door","kapı")
        val example = word("c","bus","otobüs")
        LearningContent.initializeForTest(listOf(first,due,example), emptyList())
        val snapshot = LearningSnapshot(savedWordIds=setOf("a","b"), dueWordIds=listOf("b"))
        assertEquals(listOf(example,first), ReviewFocus.retry(listOf("c","a","missing","a"),snapshot))
        assertTrue(ReviewFocus.retry(listOf("missing"),snapshot).isEmpty())
    }

    @Test fun restoredComboCannotEarnTodayCreditUntilANewAnswerStartsAFreshRun() {
        val records = mutableListOf<Pair<String,Int>>()
        val record: (String,Int)->Unit = { day, best -> records += day to best }
        val combo = ComboState(onBest=record)
        repeat(2) { combo.record(true,today="yesterday") }
        val saver = ComboState.saver(record)
        val saved = with(saver) { SaverScope { true }.save(combo) }
        val restored = checkNotNull(saver.restore(checkNotNull(saved)))
        assertEquals(2, restored.best)
        assertEquals(listOf("yesterday" to 1,"yesterday" to 2), records)
        restored.record(true,today="today")
        assertEquals(1, restored.current)
        assertEquals("today" to 1, records.last())
        restored.record(false,today="today")
        restored.record(true,today="today")
        restored.record(true,credit=false,today="today")
        assertEquals(3, records.size)
    }
}
