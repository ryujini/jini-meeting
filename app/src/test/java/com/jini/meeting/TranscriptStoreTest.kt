package com.jini.meeting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptStoreTest {

    private var now = 1_000_000L
    private fun store() = TranscriptStore { now }

    @Test
    fun partialIsReplacedInsteadOfAppended() {
        val store = store()
        store.upsertPartial("A", "안녕", "ko", "en")
        store.upsertPartial("A", "안녕하세요 회의를", "ko", "en")
        assertEquals(1, store.lines().size)
        assertTrue(store.lines().first().partial)
    }

    @Test
    fun finalReplacesThePartialRowInPlace() {
        val store = store()
        store.upsertPartial("A", "안녕하세요 회의를", "ko", "en")
        val partialId = store.lines().first().id
        val fin = store.addFinal("A", "안녕하세요, 회의를 시작하겠습니다", "ko", "Hello, let's start", "en", 2400)
        assertEquals(1, store.lines().size)
        assertEquals(partialId, fin.id)
        assertFalse(store.lines().first().partial)
        assertEquals("Hello, let's start", store.lines().first().translation("en"))
    }

    @Test
    fun secondUtteranceIsAppended() {
        val store = store()
        store.addFinal("A", "첫 번째", "ko", "first", "en", 1000)
        store.addFinal("B", "두 번째", "ko", "second", "en", 1000)
        assertEquals(2, store.lines().size)
        assertEquals("B", store.lines()[1].speaker)
    }

    @Test
    fun translationCanBeFilledLater() {
        val store = store()
        val line = store.addFinal("A", "좋은 아침입니다", "ko", "", "ja", 1000)
        assertFalse(store.lines().first().hasTranslation("ja"))
        store.setTranslation(line.id, "ja", "おはようございます")
        assertTrue(store.lines().first().hasTranslation("ja"))
        assertEquals("おはようございます", store.lines().first().translation("ja"))
    }

    @Test
    fun changingLanguageKeepsOtherTranslations() {
        val store = store()
        val line = store.addFinal("A", "감사합니다", "ko", "Thank you", "en", 800)
        store.setTranslation(line.id, "ja", "ありがとうございます")
        val translations = store.lines().first().translations
        assertEquals("Thank you", translations["en"])
        assertEquals("ありがとうございます", translations["ja"])
    }

    @Test
    fun plainTextHasSpeakerAndBothLanguages() {
        val store = store()
        store.addFinal("A", "회의를 시작합니다", "ko", "The meeting starts", "en", 1000)
        val text = store.plainText("en")
        assertTrue(text.contains("A: 회의를 시작합니다"))
        assertTrue(text.contains("The meeting starts"))
        assertTrue(text.contains("회의록"))
    }

    @Test
    fun plainTextSkipsTranslationEqualToOriginal() {
        val store = store()
        store.addFinal("A", "hello", "en", "hello", "en", 500)
        val text = store.plainText("en")
        assertFalse(text.contains("→ hello"))
    }

    @Test
    fun clearRemovesEverything() {
        val store = store()
        store.addFinal("A", "하나", "ko", "", "en", 500)
        store.clear()
        assertTrue(store.isEmpty())
        assertEquals(0, store.lines().size)
    }

    @Test
    fun partialTranslationIsKeptWhenTextChangedButEmptyTranslationArrives() {
        val store = store()
        store.upsertPartial("A", "안녕하세요", "ko", "en", "Hello")
        assertEquals("Hello", store.lines().first().translation("en"))
        store.upsertPartial("A", "안녕하세요 회의", "ko", "en")
        // 글자가 바뀌었는데 새 번역이 없으면 낡은 번역을 지웁니다.
        assertEquals("", store.lines().first().translation("en"))
    }
}
