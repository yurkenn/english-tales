package com.yurken.englishtales.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

class LetterWheelTest {
    // The bundled file is written one value per line, so the unit test reads it without the Android JSON classes.
    private val lines = File("src/main/assets/levels/words.json").readLines()
    private val pool = HashMap<String, MutableList<String>>().also { pool ->
        var level = ""
        for (line in lines.takeWhile { !it.startsWith(" \"examples\"") }) {
            Regex("^  \"(\\w\\d)\": \\[").find(line)?.let { level = it.groupValues[1] }
            Regex("^     \"(.+)\",?$").find(line)?.let { pool.getOrPut(level) { mutableListOf() } += it.groupValues[1] }
        }
    }
    private val examples = lines.dropWhile { !it.startsWith(" \"examples\"") }.drop(1).takeWhile { it.startsWith("  ") }
        .mapNotNull { Regex("^  \"(.+?)\": \"(.+)\",?$").find(it)?.destructured?.let { (word, text) -> word to text } }.toMap()
    private fun meaning(word: String): Pair<String, String?>? = "anlam: ${word.length}" to examples[word]

    @Test fun everyLevelFillsTheWholeAlphabetInOrder() {
        for (level in LetterWheel.LEVELS) repeat(20) { seed ->
            val clues = LetterWheel.round(pool, level, Random(seed), ::meaning)
            assertEquals(LetterWheel.LEVELS.toSet(), pool.keys)
            assertTrue(examples.size > 1_500)
            assertEquals("$level/$seed", ('a'..'z').toList(), clues.map { it.letter })
            assertEquals(clues.size, clues.map { it.word }.distinct().size)
            for (clue in clues) {
                assertTrue(clue.word, LetterWheel.playable(clue.word))
                assertTrue(clue.word, if (clue.starts) clue.word[0] == clue.letter else clue.letter in clue.word)
                assertFalse("${clue.word}: ${clue.example}", clue.example?.contains(Regex("\\b${clue.word}\\b", RegexOption.IGNORE_CASE)) == true)
            }
        }
    }

    @Test fun theChosenLevelLeadsAndOtherLevelsFillItsGaps() {
        val clues = LetterWheel.round(pool, "A1", Random(1), ::meaning)
        val own = pool.getValue("A1").toSet()
        assertTrue(clues.count { it.word in own } >= 24)
        // No English word of the list starts with X, so that letter asks for a word that has it inside.
        assertFalse(clues.first { it.letter == 'x' }.starts)
    }

    @Test fun wordsWithoutAMeaningOrSpeltLikeTheirMeaningAreLeftOut() {
        val clues = LetterWheel.round(mapOf("A1" to listOf("apple", "ant", "bus", "banana")), "A1", Random(1)) {
            when (it) { "apple" -> null; "bus" -> "Bus" to null; else -> "x" to null }
        }
        assertEquals(listOf("ant", "banana"), clues.map { it.word })
    }

    @Test fun passedLettersComeRoundAgainUntilEveryLetterHasAVerdict() {
        val marks = mutableListOf(WheelMark.Right, WheelMark.Passed, WheelMark.Open, WheelMark.Wrong)
        assertEquals(2, LetterWheel.next(marks, 1))
        marks[2] = WheelMark.Right
        assertEquals(1, LetterWheel.next(marks, 2))
        // The only letter left stays in front of the learner when it is passed again.
        assertEquals(1, LetterWheel.next(marks, 1))
        marks[1] = WheelMark.Wrong
        assertNull(LetterWheel.next(marks, 1))
    }

    @Test fun answersIgnoreCaseAndTheGapHidesOnlyTheWholeWord() {
        val clue = WheelClue('a', "age", "yaş", null, true)
        assertTrue(LetterWheel.correct(clue, "AGE "))
        assertFalse(LetterWheel.correct(clue, "ago"))
        assertEquals("What is your _____? _____ matters.", LetterWheel.gap("What is your age? Age matters.", "age"))
        assertNull(LetterWheel.gap("The pages are old.", "age"))
    }

    @Test fun starsAndTheSavedWheel() {
        assertEquals(listOf(0, 1, 2, 2, 3, 3), listOf(0, 5, 13, 22, 23, 26).map { LetterWheel.stars(it, 26) })
        val clues = LetterWheel.round(pool, "B1", Random(3), ::meaning)
        assertEquals(clues, LetterWheel.decode(LetterWheel.encode(clues), ::meaning))
        assertTrue(LetterWheel.decode("", ::meaning).isEmpty())
    }
}
