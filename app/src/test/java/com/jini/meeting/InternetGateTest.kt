package com.jini.meeting

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 설정의 '외부 인터넷 연결 허용' 규칙을 고정합니다.
 * - 기본값은 켜짐(ON)이고, 끈 값은 앱을 다시 열어도 남습니다.
 * - 이미 폰에 있는 자원은 인터넷이 꺼져 있어도 그대로 씁니다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class InternetGateTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun internetIsOnByDefault() {
        InternetGate.clearCacheForTest()
        context.getSharedPreferences(InternetGate.FILE, Context.MODE_PRIVATE)
            .edit().clear().commit()

        assertTrue(InternetGate.isAllowed(context))
    }

    @Test
    fun switchingOffIsRememberedAfterRestart() {
        InternetGate.clearCacheForTest()
        InternetGate.setAllowed(context, false)
        assertFalse(InternetGate.isAllowed(context))

        // 앱을 다시 열면(기억해 둔 값을 지우고 디스크에서 읽으면) 꺼진 상태가 유지됩니다.
        InternetGate.clearCacheForTest()
        assertFalse(InternetGate.isAllowed(context))

        // 화면이 보는 상태도 함께 바뀝니다.
        assertEquals(false, InternetGate.allowed.value)

        InternetGate.setAllowed(context, true)
        assertEquals(true, InternetGate.allowed.value)
    }

    @Test
    fun alreadyDownloadedFilesAreUsedEvenWhenOffline() {
        assertTrue(InternetGate.mayDownload(allowed = false, alreadyOnPhone = true))
        assertTrue(InternetGate.mayDownload(allowed = true, alreadyOnPhone = false))
        assertTrue(InternetGate.mayDownload(allowed = true, alreadyOnPhone = true))
        assertFalse(InternetGate.mayDownload(allowed = false, alreadyOnPhone = false))
    }

    @Test
    fun blockedNoticePointsAtTheSettingsSwitch() {
        assertTrue(InternetGate.NOTICE.contains("외부 인터넷 연결 허용"))
    }

    @Test
    fun translationIsSwitchedOffForKoreanOnlyMode() {
        assertFalse(Lang.TRANSLATION_ENABLED)
    }
}
