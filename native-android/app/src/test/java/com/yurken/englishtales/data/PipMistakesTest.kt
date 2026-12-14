package com.yurken.englishtales.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class PipMistakesTest {
    @Test fun everyLineHasOneRightFixAndADistinctMistake() {
        assertEquals(PipMistakes.all.size, PipMistakes.all.map { it.id }.toSet().size)
        for (line in PipMistakes.all) {
            assertEquals(line.id, 3, line.options.toSet().size)
            assertEquals(line.id, 1, line.options.count { it == line.right })
            assertFalse(line.id, line.wrong in line.options)
            assertTrue(line.id, line.sentence.contains(line.wrong))
            assertTrue(line.id, line.corrected != line.sentence)
        }
    }

    @Test fun theMistakeIsExactlyOneTappableChip() {
        for (line in PipMistakes.all) {
            val chips = PipMistakes.chips(line)
            assertEquals(line.id, listOf(line.wrong), chips.filter { it.mistake }.map { it.text })
            assertTrue(line.id, chips.single { it.mistake }.tappable)
            // A word that looks the same as the mistake elsewhere in the sentence would make the tap ambiguous.
            assertFalse(line.id, chips.any { !it.mistake && it.text == line.wrong })
        }
    }

    @Test fun aRoundIsSixDifferentLines() {
        val round = PipMistakes.round(Random(7))
        assertEquals(PipMistakes.ROUND, round.size)
        assertEquals(PipMistakes.ROUND, round.toSet().size)
    }
}
