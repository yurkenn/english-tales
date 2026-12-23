package com.yurken.englishtales.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Calendar
import java.util.GregorianCalendar

class SnowLadderTest {
    private val ladders = SnowLadders.parse(File("src/main/assets/ladders/snow.json").readText())
    private val steps = ladders.stages.flatMap { (level, stages) -> stages.flatMap { path -> path.zipWithNext { a, b -> level to SnowStep(a, b) } } }

    @Test fun everyBundledStepIsSolvableWithOneLetter() {
        assertEquals(SnowLevel.entries.toSet(), ladders.stages.keys)
        for ((level, step) in steps) {
            assertEquals("$step", step.to, step.attempt(step.at, step.letter))
            assertTrue("$step", !ladders.clues[step.to].isNullOrBlank())
            val letters = SnowLadders.letters(step, level.letters)
            if (step.move == SnowMove.Drop) assertTrue(letters.isEmpty())
            else {
                assertEquals("$step", level.letters, letters.toSet().size)
                assertTrue("$step", step.letter in letters)
                assertEquals("the rack must not reshuffle", letters, SnowLadders.letters(step, level.letters))
            }
        }
    }

    @Test fun everyLevelHasTwelveClimbsWithoutRepeatedWords() {
        for ((level, stages) in ladders.stages) {
            assertEquals(level.name, 12, stages.size)
            for (path in stages) assertEquals("$path", path.size, path.toSet().size)
        }
    }

    @Test fun movesAreFoundInTheRightPlace() {
        assertEquals(SnowMove.Change to 0, SnowStep("cold", "hold").let { it.move to it.at })
        assertEquals(SnowMove.Add to 3, SnowStep("tea", "tear").let { it.move to it.at })
        assertEquals(SnowMove.Drop to 0, SnowStep("wall", "all").let { it.move to it.at })
        // Either O may be dropped.
        assertEquals("son", SnowStep("soon", "son").attempt(1, null))
        assertEquals("son", SnowStep("soon", "son").attempt(2, null))
    }

    @Test fun comboMultipliesOnlyUnaidedAnswers() {
        val run = SnowRun(listOf("cold", "hold", "old", "gold"))
        assertEquals(125, run.right(1, quick = true).score)
        assertEquals(200, run.right(3, quick = false).score)
        assertEquals(300, run.right(5, quick = false).score)
        assertEquals(400, run.right(8, quick = false).score)
        assertEquals(50, run.wrong().right(8, quick = true).score)
        assertEquals(50, run.hint().right(8, quick = true).score)
    }

    @Test fun threeMissesEndTheClimbUntilItIsRevived() {
        val start = SnowRun(listOf("cold", "hold", "old")).right(1, false)
        val last = start.wrong().wrong()
        assertEquals(1, last.lives)
        val out = last.wrong()
        assertTrue(out.out)
        assertEquals(0, out.wrong().lives)
        val revived = out.revive()
        assertEquals(SnowRun.LIVES, revived.lives)
        assertEquals("the place and the points are kept", 1 to 100, revived.step to revived.score)
        assertEquals(1, revived.stars)
        assertTrue(revived.right(1, false).finished)
    }

    @Test fun unlimitedLivesNeverRunOut() {
        val run = (1..10).fold(SnowRun(listOf("cold", "hold", "old"))) { it, _ -> it.wrong(unlimited = true) }
        assertEquals(SnowRun.LIVES, run.lives)
        assertEquals(10, run.misses)
    }

    @Test fun aSavedClimbComesBackOnlyForItsOwnWords() {
        val run = SnowRun(listOf("cold", "hold", "old")).right(3, true).wrong().hint()
        assertEquals(run, SnowRun.decode(run.encode()))
        assertEquals(run, SnowRun.decode(run.encode(), run.words))
        assertNull(SnowRun.decode(run.encode(), listOf("cold", "hold", "gold")))
        assertNull(SnowRun.decode("cold,hold|9|0|0|0|0|0|3"))
        assertNull(SnowRun.decode("broken"))
    }

    @Test fun climbsAreLongEnoughForThreeLives() {
        val expected = mapOf(SnowLevel.A1 to (8 to 10), SnowLevel.A2 to (10 to 12), SnowLevel.B1 to (12 to 14), SnowLevel.B2 to (14 to 16))
        for ((level, climbs) in expected) assertEquals(climbs, ladders.stages.getValue(level).let { it.first().size - 1 to it.last().size - 1 })
    }

    @Test fun starsCountHelpAndMisses() {
        val run = SnowRun(listOf("cold", "hold"))
        assertEquals(3, run.stars)
        assertEquals(2, run.hint().wrong().stars)
        assertEquals(1, run.hint().hint().hint().stars)
    }

    @Test fun hintsFollowTheLevel() {
        val change = SnowStep("cold", "hold"); val drop = SnowStep("hold", "old")
        assertEquals(listOf(SnowHint.Letter), SnowLevel.A1.hints(change, true))
        assertEquals(listOf(SnowHint.Place), SnowLevel.A2.hints(drop, true))
        assertEquals(listOf(SnowHint.Meaning, SnowHint.Place, SnowHint.Letter), SnowLevel.B1.hints(change, true))
        assertEquals(listOf(SnowHint.Place), SnowLevel.B2.hints(drop, false))
    }

    @Test fun newYearRunsFromTheLastDayOfDecember() {
        assertNull(SnowSeason.newYear(GregorianCalendar(2026, Calendar.DECEMBER, 30)))
        assertEquals(2027, SnowSeason.newYear(GregorianCalendar(2026, Calendar.DECEMBER, 31)))
        assertEquals(2027, SnowSeason.newYear(GregorianCalendar(2027, Calendar.JANUARY, 7)))
        assertNull(SnowSeason.newYear(GregorianCalendar(2027, Calendar.JANUARY, 8)))
    }
}
