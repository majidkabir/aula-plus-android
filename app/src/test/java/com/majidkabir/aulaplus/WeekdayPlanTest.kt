package com.majidkabir.aulaplus

import com.majidkabir.aulaplus.data.DayPlan
import com.majidkabir.aulaplus.data.WeekdayPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** Aula keeps drop-off/pick-up per weekday for every week; the screen shows Monday–Friday with the next date. */
class WeekdayPlanTest {
    private fun plan(d: String, entry: String, repeats: Boolean) =
        DayPlan(1, 7, d, entry, "16:00", 1, repeats = repeats)

    @Test fun pastWeekdaysMoveToNextWeekAndKeepWeeklyTimes() {
        val week = WeekdayPlan.week(listOf(plan("2026-11-30", "08:00", true), plan("2026-12-02", "07:30", true)),
            7, LocalDate.parse("2026-12-02"))
        assertEquals(5, week.size)
        assertEquals(LocalDate.parse("2026-12-07"), week[0].next)
        assertEquals("08:00", week[0].plan?.entry)
        assertEquals("2026-12-07", week[0].plan?.date)
        assertEquals("07:30", week[2].plan?.entry)
        assertNull(week[4].plan)
    }

    @Test fun oneOffDayShowsAsException() {
        val week = WeekdayPlan.week(listOf(plan("2026-12-04", "08:00", true), plan("2026-12-11", "09:00", false)),
            7, LocalDate.parse("2026-12-02"))
        assertEquals("08:00", week[4].plan?.entry)
        assertEquals("09:00", week[4].exception?.entry)
    }
}
