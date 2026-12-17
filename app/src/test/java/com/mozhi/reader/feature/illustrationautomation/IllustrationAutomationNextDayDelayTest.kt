package com.mozhi.reader.feature.illustrationautomation

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class IllustrationAutomationNextDayDelayTest {
    @Test
    fun delayRunsUntilStartOfNextLocalDay() {
        val now = Instant.parse("2026-12-16T10:00:00Z")

        assertEquals(
            Duration.ofHours(6),
            delayUntilNextLocalDay(now, ZoneId.of("Asia/Shanghai"))
        )
    }

    @Test
    fun exactLocalMidnightSchedulesForTheFollowingDay() {
        val now = Instant.parse("2026-12-16T16:00:00Z")

        assertEquals(
            Duration.ofDays(1),
            delayUntilNextLocalDay(now, ZoneId.of("Asia/Shanghai"))
        )
    }

    @Test
    fun delayUsesNextCalendarDayAcrossDaylightSavingChanges() {
        val now = Instant.parse("2024-03-10T06:30:00Z")

        assertEquals(
            Duration.ofHours(21).plusMinutes(30),
            delayUntilNextLocalDay(now, ZoneId.of("America/New_York"))
        )
    }
}
