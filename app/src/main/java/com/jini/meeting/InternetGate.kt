package com.jini.meeting

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 설정의 '외부 인터넷 연결 허용' 스위치. **기본값은 켜짐(ON)** 입니다.
 *
 * 안드로이드는 앱 하나의 통신만 OS 차원에서 끊는 방법을 주지 않으므로, 앱이 실제로 바깥으로
 * 나가는 지점이 모두 이 판단을 먼저 거칩니다.
 *
 * - 새 버전 확인·APK 내려받기 ([UpdateService], [MeetingViewModel.autoCheckUpdate])
 * - 음성 모델 내려받기 ([ModelDownloadService], [ModelStore])
 * - 번역 언어팩 내려받기 ([TranslatorHub]) — 지금은 한국어 전용이라 쓰지 않습니다
 *
 * 꺼 두면 폰 안에서 도는 기능(내장 SenseVoice 음성 인식·화자 구분·녹음·다시 듣기·자막 보기)만
 * 그대로 동작합니다. 프로세스 안의 화면·서비스가 같은 값을 보도록 한 번 읽은 값을 기억합니다.
 */
object InternetGate {

    const val FILE = "network"
    const val KEY_ALLOWED = "allow_external_network"

    /** 설정에서 꺼 두어 바깥 연결을 시작하지 않을 때 화면에 그대로 보여 주는 안내. */
    const val NOTICE =
        "외부 인터넷 연결이 꺼져 있습니다 — 설정의 '외부 인터넷 연결 허용'을 켜면 다시 연결합니다."

    private val _allowed = MutableStateFlow(true)

    /** 화면이 설정 스위치 상태를 지켜볼 때 씁니다(기본 켜짐). */
    val allowed: StateFlow<Boolean> = _allowed.asStateFlow()

    @Volatile
    private var cached: Boolean? = null

    /** 앱이 켜질 때 저장된 설정을 한 번 읽어 둡니다. */
    fun install(context: Context) {
        val value = read(context)
        cached = value
        _allowed.value = value
    }

    /** 이 기기에서 인터넷을 써도 되는지(사용자 설정, 기본 켜짐). */
    fun isAllowed(context: Context): Boolean {
        cached?.let { return it }
        val value = read(context)
        cached = value
        _allowed.value = value
        return value
    }

    fun setAllowed(context: Context, allowed: Boolean) {
        cached = allowed
        context.applicationContext
            .getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ALLOWED, allowed)
            .apply()
        _allowed.value = allowed
    }

    /**
     * 내려받기가 필요한 자원(모델·APK·번역 팩)을 지금 받아도 되는지.
     *
     * 이미 폰에 있는 파일은 인터넷 없이도 쓸 수 있으므로, 인터넷이 꺼져 있어도 [alreadyOnPhone]
     * 이면 그대로 진행합니다. 순수 함수라 JVM 단위 테스트로 확인합니다.
     */
    fun mayDownload(allowed: Boolean, alreadyOnPhone: Boolean): Boolean =
        allowed || alreadyOnPhone

    /** 테스트에서 기억해 둔 값을 지웁니다. */
    fun clearCacheForTest() {
        cached = null
        _allowed.value = true
    }

    private fun read(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getBoolean(KEY_ALLOWED, true)
}
