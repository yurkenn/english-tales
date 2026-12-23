package com.yurken.englishtales.ui

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FestiveSeasonTest {
    private fun on(year: Int, month: Int, day: Int) = FestiveSeason(LocalDate.of(year, month, day))

    @Test fun runsFromMidDecemberToTheSeventhOfJanuary() {
        assertFalse(on(2026, 12, 14).on)
        assertTrue(on(2026, 12, 15).on)
        assertTrue(on(2027, 1, 7).on)
        assertFalse(on(2027, 1, 8).on)
        assertFalse(on(2027, 7, 1).on)
    }

    @Test fun countsDownToTheNewYear() {
        assertEquals(9, on(2026, 12, 23).daysToNewYear)
        assertEquals(2027, on(2026, 12, 23).newYear)
        assertEquals(1, on(2026, 12, 31).daysToNewYear)
        assertEquals(0, on(2027, 1, 1).daysToNewYear)
        assertEquals(2027, on(2027, 1, 1).newYear)
    }

    @Test fun celebratesOnlyTheFirstDaysOfTheYear() {
        assertTrue(on(2027, 1, 1).newYearDays)
        assertTrue(on(2027, 1, 3).newYearDays)
        assertFalse(on(2027, 1, 4).newYearDays)
        assertFalse(on(2026, 12, 31).newYearDays)
    }
}
