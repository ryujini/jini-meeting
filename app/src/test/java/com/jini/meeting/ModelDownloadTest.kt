package com.jini.meeting

import androidx.test.core.app.ApplicationProvider
import java.io.File
import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 백그라운드 모델 다운로드·자동 업데이터에서 화면에 보여 줄 글과 저장 규칙을 확인합니다.
 * (회의 시작을 막지 않는 '핵심 모델' 구분도 여기서 지킵니다)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ModelDownloadTest {

    @Test
    fun coreModelsAreTheOnesNeededToStartAMeeting() {
        val ids = Models.core.map { it.id }
        assertEquals(listOf("asr", "tokens", "vad"), ids)
        // 화자 구분은 없어도 회의를 시작할 수 있으므로 핵심이 아닙니다.
        assertFalse(Models.core.contains(Models.speaker))
        assertEquals(listOf(Models.speaker), Models.optional)
    }

    @Test
    fun downloadProgressShowsPercentAndSize() {
        val text = DownloadProgress.of("내려받는 중", 120L * 1024 * 1024, 240L * 1024 * 1024)
        assertEquals("내려받는 중 50% (120MB / 240MB)", text.label)
        assertEquals(0.5f, text.percent!!, 0.001f)
    }

    @Test
    fun downloadProgressWithoutTotalHasNoPercent() {
        val text = DownloadProgress.of("새 버전 확인 중", 0L, 0L)
        assertNull(text.percent)
        assertTrue(text.label.startsWith("새 버전 확인 중"))
    }

    @Test
    fun deferredVersionIsNotAskedAgainButANewerOneIs() {
        val context: Application = ApplicationProvider.getApplicationContext()
        UpdateManager.defer(context, "1.0.1")
        assertTrue(UpdateManager.isDeferred(context, "1.0.1"))
        assertFalse(UpdateManager.isDeferred(context, "1.0.2"))
        assertFalse(UpdateManager.isDeferred(context, ""))
    }

    @Test
    fun downloadedApkIsRememberedOnlyWhileTheFileExists() {
        val context: Application = ApplicationProvider.getApplicationContext()
        val file: File = UpdateManager.apkFile(context, "9.9.9")
        file.writeBytes(ByteArray(16))
        UpdateManager.rememberReady(context, "9.9.9")
        assertEquals("9.9.9", UpdateManager.readyVersion(context))

        // 파일이 사라지면 '준비됨'으로 보지 않습니다(설치 화면을 열 수 없으므로).
        file.delete()
        assertNull(UpdateManager.readyVersion(context))
        UpdateManager.forgetReady(context)
    }

    @Test
    fun olderReadyVersionIsNotOfferedAfterInstalling() {
        val context: Application = ApplicationProvider.getApplicationContext()
        val file: File = UpdateManager.apkFile(context, "1.0.0")
        file.writeBytes(ByteArray(16))
        UpdateManager.rememberReady(context, "1.0.0")
        assertEquals("1.0.0", UpdateManager.readyVersion(context))
        // 이미 지금 버전(1.0.1)이면 새 버전으로 제안하지 않습니다.
        assertFalse(VersionMath.isNewer("1.0.0", "1.0.1"))
        file.delete()
    }
}
