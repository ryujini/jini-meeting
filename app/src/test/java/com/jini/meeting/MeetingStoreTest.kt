package com.jini.meeting

import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MeetingStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun store() = MeetingStore(temp.root)

    private fun sample(id: String, startedAt: Long = 1_000_000L, endedAt: Long = 1_060_000L) =
        MeetingRecord(
            id = id,
            title = "회의 $id",
            startedAt = startedAt,
            endedAt = endedAt,
            audioDurationMs = 60_000L,
            targetLang = "ko",
            lines = listOf(
                TranscriptLine(
                    id = 1,
                    speaker = "A",
                    original = "첫 번째 발언",
                    sourceLang = "ko",
                    translations = mapOf("en" to "first"),
                    at = startedAt + 500L
                )
            )
        )

    @Test
    fun saveAndLoadKeepsTheRecord() {
        val store = store()
        assertTrue(store.save(sample("20261202-083015")))
        val loaded = store.load("20261202-083015")
        assertNotNull(loaded)
        assertEquals("회의 20261202-083015", loaded!!.title)
        assertEquals(1, loaded.lines.size)
        assertEquals("first", loaded.lines.first().translation("en"))
        assertTrue(store.audioFile("20261202-083015").parentFile!!.isDirectory)
    }

    @Test
    fun listPutsNewestFirstAndSkipsBrokenFolders() {
        val store = store()
        store.save(sample("a", startedAt = 1_000_000L))
        store.save(sample("b", startedAt = 5_000_000L))
        File(store.meetingsRoot(), "broken").mkdirs()
        File(File(store.meetingsRoot(), "broken"), MeetingStore.JSON_NAME).writeText("깨진 파일")

        val list = store.list()
        assertEquals(2, list.size)
        assertEquals("b", list[0].id)
        assertEquals("a", list[1].id)
    }

    @Test
    fun deleteRemovesWholeFolder() {
        val store = store()
        store.save(sample("gone"))
        File(store.dir("gone"), MeetingStore.AUDIO_NAME).writeBytes(ByteArray(64))
        assertTrue(store.delete("gone"))
        assertNull(store.load("gone"))
        assertFalse(store.dir("gone").exists())
        assertTrue(store.list().isEmpty())
    }

    @Test
    fun newIdNeverCollides() {
        val store = store()
        val first = store.newId(1_000_000L)
        File(store.dir(first).path).mkdirs()
        val second = store.newId(1_000_000L)
        assertTrue(first != second)
    }

    @Test
    fun idIsSanitizedSoItCannotLeaveTheRoot() {
        assertEquals("abc-1_2", MeetingStore.sanitize("../abc-1_2/.."))
        assertEquals("meeting", MeetingStore.sanitize("///"))
    }

    @Test
    fun recoverUnfinishedMarksInterruptedAndFillsDuration() {
        val store = store()
        // endedAt 이 0 인 채로 남아 있는 회의(도중에 앱이 꺼진 경우)
        val unfinished = sample("interrupted", endedAt = 0L).copy(audioDurationMs = 0L)
        store.save(unfinished)
        // 녹음 파일: 10초 분량(16kHz 16bit 모노 → 320,000 bytes)
        File(store.dir("interrupted"), MeetingStore.AUDIO_NAME).writeBytes(
            WavHeader.build(320_000L, MeetingEngine.SAMPLE_RATE) + ByteArray(320_000)
        )

        val recovered = store.recoverUnfinished()
        assertEquals(1, recovered)
        val loaded = store.load("interrupted")!!
        assertTrue(loaded.interrupted)
        assertEquals(10_000L, loaded.audioDurationMs)
        assertEquals(loaded.startedAt + 10_000L, loaded.endedAt)
    }

    @Test
    fun recoverSkipsTheMeetingThatIsStillRunning() {
        val store = store()
        store.save(sample("running", endedAt = 0L))
        assertEquals(0, store.recoverUnfinished(skipId = "running"))
        assertFalse(store.load("running")!!.interrupted)
    }
}
