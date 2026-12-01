package com.jini.meeting

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 다운로드 진행률 글과 막대 값. 전체 크기를 모르면 percent 는 null 입니다. */
data class ProgressText(val label: String, val percent: Float?)

/**
 * 모델 다운로드 진행률 글을 만듭니다(화면·알림바가 같은 글을 씁니다).
 * 안드로이드 클래스에 기대지 않는 순수 Kotlin 이라 단위 테스트로 확인합니다.
 */
object DownloadProgress {

    /** 예: `내려받는 중 42% (240MB / 555MB)` */
    fun of(verb: String, done: Long, total: Long): ProgressText {
        if (total <= 0L) return ProgressText("$verb ${formatBytes(done)}", null)
        val percent = (done.toFloat() / total).coerceIn(0f, 1f)
        val shown = (done * 100 / total).coerceIn(0, 100)
        return ProgressText("$verb $shown% (${formatBytes(done)} / ${formatBytes(total)})", percent)
    }
}

/** 모델 다운로드 한 번의 상태. 서비스와 화면(설정·회의 화면)이 이 값을 함께 봅니다. */
data class ModelDownloadState(
    val running: Boolean = false,
    /** 화면·알림에 보여 줄 한 줄(예: `내려받는 중 42% (240MB / 555MB)`). */
    val label: String = "",
    val percent: Float? = null,
    /** 회의를 시작할 수 있는 핵심 모델(음성 인식·토큰표·VAD)이 준비됐는지. */
    val coreReady: Boolean = false,
    /** 끝났을 때의 안내(성공·실패). 화면이 읽어 간 뒤 지웁니다. */
    val message: String? = null,
    val success: Boolean = false,
    val finishedAt: Long = 0L
)

/**
 * 모델 다운로드 서비스가 진행 상황을 알려 주는 곳.
 *
 * 서비스와 화면이 같은 앱 프로세스에서 도니, 이 객체 하나로 진행률을 나눠 봅니다.
 * 화면은 [state] 를 지켜보다가 `coreReady` 가 되면 회의를 바로 시작합니다.
 */
object ModelDownloadBus {

    private val _state = MutableStateFlow(ModelDownloadState())
    val state: StateFlow<ModelDownloadState> = _state.asStateFlow()

    @Synchronized
    fun start(label: String) {
        _state.value = ModelDownloadState(running = true, label = label, percent = null)
    }

    @Synchronized
    fun progress(text: ProgressText) {
        val current = _state.value
        _state.value = current.copy(running = true, label = text.label, percent = text.percent)
    }

    /** 핵심 모델이 준비됐습니다(회의 시작 가능). 화자 구분 등 나머지는 계속 받습니다. */
    @Synchronized
    fun coreReady(label: String) {
        val current = _state.value
        _state.value = current.copy(running = true, coreReady = true, label = label, percent = null)
    }

    @Synchronized
    fun finish(message: String, success: Boolean) {
        val current = _state.value
        _state.value = ModelDownloadState(
            running = false,
            coreReady = current.coreReady || success,
            label = "",
            percent = null,
            message = message,
            success = success,
            finishedAt = System.currentTimeMillis()
        )
    }

    /** 안내를 화면이 읽어 갔으면 지웁니다(같은 안내가 다시 뜨지 않게). */
    @Synchronized
    fun consumeMessage() {
        if (_state.value.message != null) {
            _state.value = _state.value.copy(message = null)
        }
    }

    /** 다운로드가 도는 중인지(중복 시작을 막을 때). */
    fun isRunning(): Boolean = _state.value.running
}
