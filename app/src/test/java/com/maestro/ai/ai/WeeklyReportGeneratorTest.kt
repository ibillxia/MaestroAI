package com.maestro.ai.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class WeeklyReportGeneratorTest {

    @Test
    fun currentWeekStart_isMondayMidnight() {
        // A Wednesday in June 2026, 15:30 local time.
        val wednesday = Calendar.getInstance(TimeZone.getDefault()).apply {
            set(2026, Calendar.JUNE, 10, 15, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val start = WeeklyReportGenerator.currentWeekStart(wednesday)
        val cal = Calendar.getInstance(TimeZone.getDefault()).apply { timeInMillis = start }
        assertEquals(Calendar.MONDAY, cal.get(Calendar.DAY_OF_WEEK))
        assertEquals(0, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, cal.get(Calendar.MINUTE))
        assertEquals(8, cal.get(Calendar.DAY_OF_MONTH))
        assertTrue(start <= wednesday)
    }

    @Test
    fun currentWeekStart_mondayStaysOnSameDay() {
        val monday = Calendar.getInstance(TimeZone.getDefault()).apply {
            set(2026, Calendar.JUNE, 8, 9, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val start = WeeklyReportGenerator.currentWeekStart(monday)
        val cal = Calendar.getInstance(TimeZone.getDefault()).apply { timeInMillis = start }
        assertEquals(8, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(0, cal.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun availableWeekStarts_areSevenDaysApart() {
        val starts = WeeklyReportGenerator.availableWeekStarts(4)
        assertEquals(4, starts.size)
        val weekMs = 7L * 24L * 3600L * 1000L
        for (i in 0 until starts.size - 1) {
            assertEquals(weekMs, starts[i] - starts[i + 1])
        }
    }
}
