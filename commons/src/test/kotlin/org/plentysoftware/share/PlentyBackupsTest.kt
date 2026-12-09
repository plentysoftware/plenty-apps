package org.plentysoftware.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.plentysoftware.share.PlentyBackups.Every

class PlentyBackupsTest {
    private val day = 24 * 60 * 60 * 1000L

    @Test
    fun offIsNeverDue() = assertFalse(PlentyBackups.due(Every.OFF, 0, 10 * day))

    @Test
    fun dailyIsDueAfterADay() {
        assertTrue(PlentyBackups.due(Every.DAILY, 0, day))
        assertFalse(PlentyBackups.due(Every.DAILY, 0, day / 2))
        // the twice-a-day check can run a little early: within the hour counts
        assertTrue(PlentyBackups.due(Every.DAILY, 0, day - 30 * 60 * 1000L))
    }

    @Test
    fun weeklyWaitsAWeek() {
        assertFalse(PlentyBackups.due(Every.WEEKLY, 0, 3 * day))
        assertTrue(PlentyBackups.due(Every.WEEKLY, 0, 7 * day))
    }

    @Test
    fun theFirstBackupIsDueStraightAway() = assertTrue(PlentyBackups.due(Every.WEEKLY, 0, System.currentTimeMillis()))

    @Test
    fun namesSortByTimeAndKeepTheExportsEnding() {
        val a = PlentyBackups.nameFor("budget", "plenty-budget-x.zip", 0)
        assertTrue(a.startsWith("plenty-budget-") && a.endsWith(".zip"))
        assertEquals(".json", PlentyBackups.nameFor("wallet", "w.json", 0).substringAfterLast('.').let { ".$it" })
        assertFalse(PlentyBackups.nameFor("clock", "noending", 0).contains('.'))
    }
}
