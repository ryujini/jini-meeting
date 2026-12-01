package com.jini.meeting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeakerTrackerTest {

    private val a1 = floatArrayOf(1f, 0f, 0f, 0f)
    private val a2 = floatArrayOf(0.97f, 0.1f, 0.05f, 0f)
    private val b1 = floatArrayOf(0f, 1f, 0f, 0f)

    @Test
    fun firstVoiceBecomesSpeakerA() {
        val tracker = SpeakerTracker()
        assertEquals("A", tracker.assign(a1, 1200))
        assertEquals(1, tracker.speakerCount)
    }

    @Test
    fun similarVoiceStaysSameSpeaker() {
        val tracker = SpeakerTracker()
        assertEquals("A", tracker.assign(a1, 1200))
        assertEquals("A", tracker.assign(a2, 1200))
        assertEquals(1, tracker.speakerCount)
    }

    @Test
    fun differentVoiceBecomesSpeakerB() {
        val tracker = SpeakerTracker()
        tracker.assign(a1, 1200)
        assertEquals("B", tracker.assign(b1, 1200))
        assertEquals(2, tracker.speakerCount)
    }

    @Test
    fun shortDifferentVoiceDoesNotCreateNewSpeaker() {
        val tracker = SpeakerTracker()
        tracker.assign(a1, 1200)
        // 0.3초짜리 짧은 목소리로 화자를 새로 만들면 잡음 때문에 A~F 가 금방 늘어납니다.
        assertEquals("A", tracker.assign(b1, 250))
        assertEquals(1, tracker.speakerCount)
    }

    @Test
    fun speakersAreLimitedToSix() {
        val tracker = SpeakerTracker()
        for (i in 0 until 7) {
            val v = FloatArray(7) { 0f }
            v[i] = 1f
            tracker.assign(v, 1500)
        }
        assertEquals(6, tracker.speakerCount)
        // 일곱 번째 목소리는 새 화자(G)를 만들지 않고 가장 가까운 기존 화자에 붙습니다.
        assertTrue(tracker.lastLabel() in listOf("A", "B", "C", "D", "E", "F"))
    }

    @Test
    fun missingEmbeddingKeepsPreviousSpeaker() {
        val tracker = SpeakerTracker()
        assertEquals("?", tracker.lastLabel())
        assertEquals("A", tracker.assign(a1, 1000))
        assertEquals("A", tracker.assign(null, 1000))
        assertEquals("A", tracker.assign(FloatArray(0), 1000))
    }

    @Test
    fun zeroVectorDoesNotCreateSpeaker() {
        val tracker = SpeakerTracker()
        assertEquals("?", tracker.assign(FloatArray(4), 1200))
        assertEquals(0, tracker.speakerCount)
    }

    @Test
    fun resetStartsFromA() {
        val tracker = SpeakerTracker()
        tracker.assign(a1, 1000)
        tracker.assign(b1, 1000)
        tracker.reset()
        assertEquals("?", tracker.lastLabel())
        assertEquals("A", tracker.assign(b1, 1000))
    }

    @Test
    fun voiceReturnsToEarlierSpeakerAfterOthers() {
        val tracker = SpeakerTracker()
        tracker.assign(a1, 1200)
        tracker.assign(b1, 1200)
        val third = floatArrayOf(0f, 0f, 1f, 0f)
        tracker.assign(third, 1200)
        assertEquals("A", tracker.assign(a2, 1200))
    }
}
