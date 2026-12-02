package com.jini.meeting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeetingRecordTest {

    private fun line(
        id: Long,
        speaker: String = "A",
        original: String = "안녕하세요",
        translation: String = "Hello",
        at: Long = 1_000_000L
    ) = TranscriptLine(
        id = id,
        speaker = speaker,
        original = original,
        sourceLang = "ko",
        translations = mapOf("en" to translation),
        durationMs = 1200,
        at = at
    )

    private fun record() = MeetingRecord(
        id = "20261202-083015",
        title = "회의 12월 2일 (수) 08:30",
        startedAt = 1_000_000L,
        endedAt = 1_754_000L,
        audioDurationMs = 750_000L,
        targetLang = "en",
        lines = listOf(line(1, "A", "안녕하세요", "Hello"), line(2, "B", "반갑습니다", "Nice to meet you"))
    )

    @Test
    fun jsonRoundTripKeepsEverything() {
        val before = record()
        val after = MeetingRecord.fromJson(before.toJson())
        assertNotNull(after)
        after!!
        assertEquals(before.id, after.id)
        assertEquals(before.title, after.title)
        assertEquals(before.startedAt, after.startedAt)
        assertEquals(before.endedAt, after.endedAt)
        assertEquals(before.audioDurationMs, after.audioDurationMs)
        assertEquals(before.targetLang, after.targetLang)
        assertEquals(2, after.lines.size)
        assertEquals("B", after.lines[1].speaker)
        assertEquals("Nice to meet you", after.lines[1].translation("en"))
        assertEquals(1200, after.lines[0].durationMs)
    }

    @Test
    fun brokenJsonReturnsNullInsteadOfThrowing() {
        assertNull(MeetingRecord.fromJson("{ this is not json"))
        assertNull(MeetingRecord.fromJson("{}"))
    }

    @Test
    fun summaryCountsOnlyFinishedLines() {
        val record = record().copy(
            lines = record().lines + TranscriptLine(
                id = 3,
                speaker = "A",
                original = "듣는 중",
                sourceLang = "ko",
                partial = true
            )
        )
        val summary = record.summary()
        assertEquals(2, summary.lineCount)
        assertEquals(750_000L, summary.audioDurationMs)
        assertTrue(summary.hasAudio)
        assertTrue(summary.detailLabel.contains("자막 2줄"))
        assertTrue(summary.detailLabel.contains("녹음 12:30"))
    }

    @Test
    fun durationFallsBackToClockWhenNoAudio() {
        val record = record().copy(audioDurationMs = 0L, startedAt = 1_000L, endedAt = 61_000L)
        assertEquals(60_000L, record.durationMs)
        assertFalse(record.hasAudio)
    }

    @Test
    fun plainTextHasHeaderSpeakerAndTranslation() {
        val text = record().plainText()
        assertTrue(text.contains("회의록"))
        assertTrue(text.contains("자막 2줄"))
        assertTrue(text.contains("A: 안녕하세요"))
        assertTrue(text.contains("→ Hello"))
    }

    @Test
    fun plainTextSkipsUnfinishedLines() {
        val record = record().copy(
            lines = record().lines + TranscriptLine(
                id = 9,
                speaker = "C",
                original = "아직 듣는 중인 말",
                sourceLang = "ko",
                partial = true
            )
        )
        val text = record.plainText()
        assertFalse(text.contains("아직 듣는 중인 말"))
    }

    @Test
    fun titleForUsesDayAndTime() {
        assertTrue(MeetingRecord.titleFor(1_000_000L).startsWith("회의 "))
    }
}
