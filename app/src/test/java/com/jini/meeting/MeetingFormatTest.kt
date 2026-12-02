package com.jini.meeting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MeetingFormatTest {

    @Test
    fun durationShowsMinutesAndSeconds() {
        assertEquals("0:00", MeetingFormat.duration(0L))
        assertEquals("0:07", MeetingFormat.duration(7_000L))
        assertEquals("12:34", MeetingFormat.duration(754_000L))
    }

    @Test
    fun longMeetingsShowHours() {
        assertEquals("1:02:03", MeetingFormat.duration(3_723_000L))
    }

    @Test
    fun negativeDurationIsZero() {
        assertEquals("0:00", MeetingFormat.duration(-5_000L))
    }

    @Test
    fun spokenDurationIsReadable() {
        assertEquals("45초", MeetingFormat.spokenDuration(45_000L))
        assertEquals("12분 30초", MeetingFormat.spokenDuration(750_000L))
    }

    @Test
    fun dayAndTimeHasKoreanWeekday() {
        val label = MeetingFormat.dayAndTime(1_000_000L)
        assertTrue(label.contains("월"))
        assertTrue(label.contains(":"))
    }

    @Test
    fun fullTimeIsSortable() {
        val label = MeetingFormat.fullTime(1_000_000L)
        assertEquals(16, label.length)
        assertTrue(label.startsWith("19") || label.startsWith("20"))
    }
}
