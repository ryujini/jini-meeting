package com.jini.meeting

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WavRecorderTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun ascii(bytes: ByteArray, from: Int, length: Int) =
        String(bytes, from, length, Charsets.US_ASCII)

    private fun le32(bytes: ByteArray, at: Int): Long =
        (bytes[at].toLong() and 0xFF) or
            ((bytes[at + 1].toLong() and 0xFF) shl 8) or
            ((bytes[at + 2].toLong() and 0xFF) shl 16) or
            ((bytes[at + 3].toLong() and 0xFF) shl 24)

    @Test
    fun headerDescribesPcmMono16k() {
        val header = WavHeader.build(32_000L, 16_000)
        assertEquals(44, header.size)
        assertEquals("RIFF", ascii(header, 0, 4))
        assertEquals("WAVE", ascii(header, 8, 4))
        assertEquals("fmt ", ascii(header, 12, 4))
        assertEquals(16L, le32(header, 16))
        assertEquals(1L, header[20].toLong()) // PCM
        assertEquals(1L, header[22].toLong()) // 모노
        assertEquals(16_000L, le32(header, 24))
        assertEquals(32_000L, le32(header, 28)) // 초당 바이트
        assertEquals("data", ascii(header, 36, 4))
        assertEquals(32_000L, le32(header, 40))
        assertEquals(36L + 32_000L, le32(header, 4))
    }

    @Test
    fun durationIsComputedFromBytes() {
        assertEquals(0L, WavHeader.durationMs(0L, 16_000))
        assertEquals(1_000L, WavHeader.durationMs(32_000L, 16_000))
        assertEquals(60_000L, WavHeader.durationMs(1_920_000L, 16_000))
    }

    @Test
    fun recorderWritesDataAndPatchesHeaderOnClose() {
        val file = File(temp.newFolder(), "audio.wav")
        val recorder = WavRecorder(file)
        assertTrue(recorder.open())

        // 1초 분량(16000 샘플)을 두 번에 나눠 씁니다.
        val samples = ShortArray(8_000) { 1_000 }
        recorder.write(samples, samples.size)
        recorder.write(samples, samples.size)
        assertEquals(32_000L, recorder.writtenBytes())
        assertEquals(1_000L, recorder.durationMs())

        val bytes = recorder.close()
        assertEquals(32_000L, bytes)
        assertEquals(44L + 32_000L, file.length())

        val header = file.readBytes().copyOf(44)
        assertEquals("RIFF", ascii(header, 0, 4))
        assertEquals(32_000L, le32(header, 40))
        assertEquals(36L + 32_000L, le32(header, 4))
        assertEquals(32_000L, WavHeader.dataBytesOf(file))
    }

    @Test
    fun unpatchedHeaderFallsBackToFileLength() {
        val file = File(temp.newFolder(), "half.wav")
        // 헤더는 0 크기로 남아 있고 데이터만 붙어 있는 상태(갑자기 꺼진 경우)
        file.writeBytes(WavHeader.build(0L, 16_000) + ByteArray(16_000))
        assertEquals(16_000L, WavHeader.dataBytesOf(file))
        assertEquals(500L, WavHeader.durationMs(WavHeader.dataBytesOf(file), 16_000))
    }

    @Test
    fun openTruncatesPreviousFile() {
        val folder = temp.newFolder()
        val file = File(folder, "audio.wav")
        file.writeText("이전 회의의 긴 내용이 남아 있으면 안 됩니다")
        val recorder = WavRecorder(file)
        assertTrue(recorder.open())
        recorder.write(ShortArray(1_600), 1_600)
        recorder.close()
        assertEquals(44L + 3_200L, file.length())
    }

    @Test
    fun missingDataMeansNoDuration() {
        val file = File(temp.newFolder(), "empty.wav")
        assertEquals(0L, WavHeader.dataBytesOf(file))
        file.writeBytes(WavHeader.build(0L, 16_000))
        assertEquals(0L, WavHeader.dataBytesOf(file))
    }
}
