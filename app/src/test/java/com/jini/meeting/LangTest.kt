package com.jini.meeting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LangTest {

    @Test
    fun senseVoiceCodesAreMapped() {
        assertEquals("ko", Lang.fromSenseVoice("ko"))
        assertEquals("ja", Lang.fromSenseVoice("ja"))
        assertEquals("en", Lang.fromSenseVoice("en"))
        assertEquals("zh", Lang.fromSenseVoice("zh"))
        assertEquals("zh", Lang.fromSenseVoice("yue"))
        assertEquals("", Lang.fromSenseVoice("nospeech"))
        assertEquals("", Lang.fromSenseVoice(null))
    }

    @Test
    fun scriptGuessFindsLanguage() {
        assertEquals("ko", Lang.byScript("회의를 시작합니다"))
        assertEquals("ja", Lang.byScript("会議を始めます"))
        assertEquals("zh", Lang.byScript("会议开始"))
        assertEquals("en", Lang.byScript("Let's start the meeting"))
        assertEquals("", Lang.byScript("123 45"))
    }

    @Test
    fun kanaWinsOverHanWhenEngineSaysChinese() {
        // 짧은 일본어 발화를 SenseVoice 가 zh 로 볼 때가 있습니다.
        assertEquals("ja", Lang.detect("zh", "はい、わかりました"))
        assertEquals("ja", Lang.detect("ja", "はい"))
    }

    @Test
    fun hangulAlwaysMeansKorean() {
        assertEquals("ko", Lang.detect("zh", "네 알겠습니다"))
        assertEquals("ko", Lang.detect("en", "좋습니다"))
    }

    @Test
    fun emptyEngineLanguageFallsBackToScript() {
        assertEquals("en", Lang.detect("nospeech", "hello everyone"))
        assertEquals("", Lang.detect("", "123"))
    }

    @Test
    fun labelsAreKorean() {
        assertEquals("한국어", Lang.label("ko"))
        assertEquals("일본어", Lang.label("ja"))
        assertEquals("영어", Lang.label("en"))
        assertEquals("중국어", Lang.label("zh"))
        assertEquals(4, Lang.targets.size)
        assertTrue(Lang.targets.contains("ko"))
        assertFalse(Lang.targets.contains("yue"))
    }
}
