package com.yurken.englishtales.data

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LevelWordsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun read(path: String) = context.assets.open(path).bufferedReader().use { it.readText() }
    private fun load(language: String) = LevelWords.parse(read("levels/words.json"), read("levels/$language.json"))
    private fun glossary(language: String) = Glossary.parse(read("glossary/$language.json"))

    @Before fun initialize() = LearningContent.initialize(context)
    @After fun restore() = LearningContent.initialize(context)

    @Test fun aboutTwoThousandWordsStandInSmallSets() {
        val sets = load("tr").sets
        assertEquals(listOf("A1", "A2", "B1", "B2"), sets.keys.sorted())
        val words = sets.values.flatten().flatMap { it.words }
        assertTrue("${words.size}", words.size >= 2000)
        assertEquals("a word stands in one set only", words.size, words.toSet().size)
        assertTrue(sets.values.flatten().all { it.words.size in 5..15 })
        // Sets of one theme are numbered from 1; a theme with a single set has no number.
        for (level in sets.values) for ((theme, same) in level.groupBy { it.theme })
            assertEquals("$theme", if (same.size == 1) listOf(0) else (1..same.size).toList(), same.map { it.number })
    }

    @Test fun everyWordHasItsMeaningAndExampleInEveryLanguage() {
        val catalog = org.json.JSONObject(read("catalog/v2.json")).getJSONArray("words")
        for (language in SupportLanguage.enabled) {
            val levels = load(language)
            val learning = (0 until catalog.length()).map { catalog.getJSONObject(it).getString("word").lowercase() }.toSet()
            val (entries, _) = glossary(language)
            for (word in levels.sets.values.flatten().flatMap { it.words }) {
                if (word in learning || word in entries) continue
                val info = levels.word(word)
                assertNotNull("$language $word", info)
                assertTrue("$language $word", info!!.translation.isNotBlank() && info.example.isNotBlank())
                assertEquals("${Glossary.ID_PREFIX}$word", info.id)
            }
        }
    }

    @Test fun storiesGetTheMissingWordsButKeepTheirOwnEntries() {
        val before = glossary("tr")
        val (entries, forms) = load("tr").extend(before)
        val glossary = Glossary(entries, forms, emptyList())
        assertEquals("start", glossary.lookup("started")?.lemma)
        assertEquals("üzgün", glossary.lookup("sad")?.gloss)
        // These were taken for forms of "even" and "but".
        assertEquals("evening", glossary.lookup("evening")?.lemma)
        assertEquals("butter", glossary.lookup("butter")?.lemma)
        assertEquals("rise", glossary.lookup("risen")?.lemma)
        // In a story this is nearly always the verb.
        assertEquals("read", glossary.lookup("reading")?.lemma)
        // And this one for "tub".
        assertEquals("tube", glossary.lookup("tubes")?.lemma)
        before.first.forEach { (lemma, gloss) -> assertEquals(lemma, gloss, entries[lemma]) }
    }

    @Test fun aLearningWordKeepsItsIdAndGetsTheExample() {
        val castle = WordInfo("castle-1", "castle", "şato", "", "")
        LearningContent.initializeForTest(listOf(castle), emptyList())
        val levels = load("tr")
        assertEquals("castle-1", levels.word("castle")?.id)
        assertFalse(levels.word("castle")!!.example.isBlank())
        assertNull(levels.word("qwerty"))
    }
}
