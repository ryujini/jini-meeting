package com.jini.meeting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 모델 목록이 실제 배포본과 맞는지 확인합니다.
 * 크기가 0 이거나 http 주소가 섞이면 앱이 진행률·무결성 검사를 못 하므로 빌드 전에 잡습니다.
 */
class ModelsTest {

    @Test
    fun everyModelHasAPositiveSize() {
        Models.all.forEach { assertTrue("${it.id} 크기", it.expectedBytes > 0) }
    }

    @Test
    fun downloadableModelsUseHttps() {
        Models.all.filter { it.downloadable }.forEach {
            val url = it.url!!
            assertTrue("${it.id} 주소", url.startsWith("https://"))
            assertTrue("${it.id} 파일명", url.endsWith("/" + it.fileName) || url.contains(it.fileName))
        }
    }

    @Test
    fun vadShipsInsideTheApk() {
        assertNull(Models.vad.url)
        assertNotNull(Models.vad.assetName)
        assertTrue(Models.vad.expectedBytes > 100_000)
    }

    @Test
    fun senseVoiceModelIsTheVerifiedRelease() {
        // Hugging Face 공식 배포본 크기(239,233,841 bytes)로 확인한 값입니다.
        assertEquals(239_233_841L, Models.asr.expectedBytes)
        assertTrue(Models.asr.url!!.contains("sense-voice-zh-en-ja-ko-yue"))
        assertEquals("model.int8.onnx", Models.asr.fileName)
    }

    @Test
    fun speakerModelIsThe3dSpeakerRelease() {
        assertEquals(28_281_165L, Models.speaker.expectedBytes)
        assertTrue(Models.speaker.url!!.contains("3dspeaker_speech_campplus_sv_zh_en_16k-common_advanced.onnx"))
    }

    @Test
    fun idsAreUniqueAndLookupWorks() {
        val ids = Models.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertEquals(Models.speaker, Models.byId("speaker"))
        assertNull(Models.byId("nope"))
    }

    @Test
    fun totalDownloadSizeIsReported() {
        assertEquals(239_233_841L + 315_894L + 28_281_165L, Models.downloadTotalBytes)
    }

    @Test
    fun sizesReadAsMegabytes() {
        assertEquals("228MB", formatBytes(Models.asr.expectedBytes))
        assertEquals("27MB", formatBytes(Models.speaker.expectedBytes))
        assertEquals("308KB", formatBytes(Models.tokens.expectedBytes))
    }
}
