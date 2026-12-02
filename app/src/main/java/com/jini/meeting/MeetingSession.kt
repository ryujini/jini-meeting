package com.jini.meeting

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 방금 끝난 회의의 녹음. 메인 화면에서 곧바로 다시 들을 수 있게 상태로 넘깁니다. */
data class FinishedMeeting(
    val id: String,
    val title: String,
    /** 녹음 파일(녹음이 없으면 null). */
    val audio: File?,
    val durationMs: Long,
    val lineCount: Int
)

/** 회의 화면과 아래쪽 조작부가 함께 보는 상태. */
data class MeetingUiState(
    val running: Boolean = false,
    val status: String = "마이크 버튼을 누르고 회의를 시작하세요",
    val targetLang: String = Lang.KOREAN,
    val lines: List<TranscriptLine> = emptyList(),
    val error: String? = null,
    val level: Float = 0f,
    val notice: String? = null,
    /** 진행 중인 회의의 시작 시각(알림바 경과 시간에 씁니다). 0 이면 회의 중이 아님. */
    val startedAt: Long = 0L,
    /** 방금 끝난 회의(메인 화면 재생 카드). 없으면 null. */
    val lastFinished: FinishedMeeting? = null
)

/**
 * 진행 중인 회의 하나를 앱 프로세스 전체에서 하나만 유지합니다.
 *
 * 화면(ViewModel)이 아니라 이 객체가 마이크·자막·녹음을 들고 있기 때문에,
 * 화면이 사라지거나 다른 앱으로 넘어가도 [MeetingSessionService](포그라운드 서비스)가
 * 살아 있는 동안 회의는 계속 이어집니다.
 *
 * - 자막은 화면에 보이는 즉시 `meeting.json` 에 1.2초 간격으로 자동 저장됩니다.
 * - 마이크 소리는 `audio.wav` 에 계속 덧붙여 씁니다.
 * - 회의를 끝내면 종료 시각·녹음 길이를 마저 적고 서비스를 내립니다.
 */
object MeetingSession {

    private const val TAG = "MeetingSession"
    private const val SAVE_DELAY_MS = 1200L

    private val _state = MutableStateFlow(MeetingUiState())
    val state: StateFlow<MeetingUiState> = _state.asStateFlow()

    private val main = Handler(Looper.getMainLooper())
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var appContext: Context? = null
    private var engineRef: MeetingEngine? = null

    /** 화면에 보여 주는 자막(진행 중 발화 포함). */
    private val lines = TranscriptStore()

    /** 진행 중인 회의. null 이면 회의 중이 아님. */
    private var current: MeetingRecord? = null
    private var recorder: WavRecorder? = null
    private var store: MeetingStore? = null
    private var translating = false

    private val saveRunnable = Runnable { persist() }

    /** 앱 시작 시 한 번 불러 두면 언어 변경·번역 준비를 바로 할 수 있습니다. */
    fun attach(context: Context) {
        appContext = context.applicationContext
    }

    fun isRunning(): Boolean = current != null

    fun currentMeetingId(): String? = current?.id

    fun currentStartedAt(): Long = current?.startedAt ?: 0L

    // ------------------------------------------------------------------ 회의 시작/종료

    /**
     * 회의를 시작합니다(포그라운드 서비스가 부릅니다).
     * @return 시작했으면 true, 핵심 모델이 없거나 저장 폴더를 못 만들면 false
     */
    fun begin(context: Context): Boolean {
        val app = context.applicationContext
        appContext = app
        if (current != null) return true

        val engine = engine(app)
        if (!engine.modelStore.isCoreReady()) {
            notice("음성 인식 모델을 아직 받는 중입니다. 준비되면 바로 회의를 시작할게요")
            return false
        }

        val meetingStore = MeetingStore.forApp(app)
        val now = System.currentTimeMillis()
        val id = meetingStore.newId(now)
        val record = MeetingRecord(
            id = id,
            title = MeetingRecord.titleFor(now),
            startedAt = now,
            targetLang = _state.value.targetLang
        )
        val folder = meetingStore.create(record)
        if (folder == null) {
            notice("회의를 저장할 폴더를 만들지 못했습니다. 저장 공간을 확인해 주세요")
            return false
        }
        val wav = WavRecorder(File(folder, MeetingStore.AUDIO_NAME))
        if (!wav.open()) {
            notice("녹음 파일을 만들지 못했습니다. 저장 공간을 확인해 주세요")
            return false
        }

        store = meetingStore
        current = record
        recorder = wav
        lines.clear()
        translating = false

        engine.listener = listener
        engine.targetLang = record.targetLang
        engine.pcmSink = { samples, count -> recorder?.write(samples, count) }

        _state.value = _state.value.copy(
            running = true,
            status = "회의를 시작합니다…",
            lines = emptyList(),
            targetLang = record.targetLang,
            error = null,
            notice = null,
            startedAt = now,
            lastFinished = null
        )
        engine.start()
        return true
    }

    /** 회의를 끝냅니다. 녹음 헤더를 고치고 기록을 저장한 뒤 서비스를 내립니다. */
    fun finish(reason: String = "회의를 마쳤습니다") {
        if (current == null) return
        engineRef?.pcmSink = null
        if (engineRef?.isRunning == true) {
            // onStopped 콜백에서 finalize() 가 이어서 기록을 마무리합니다.
            engineRef?.stop()
        } else {
            finalize(reason)
        }
    }

    /** 진행 중인 회의를 파일로 마무리합니다(여러 번 불려도 한 번만 저장). */
    private fun finalize(reason: String) {
        val record = current ?: return
        current = null
        main.removeCallbacks(saveRunnable)
        val bytes = recorder?.close() ?: 0L
        recorder = null
        val durationMs = WavHeader.durationMs(bytes, MeetingEngine.SAMPLE_RATE)
        val snapshot = lines.lines()
        val finished = record.copy(
            endedAt = System.currentTimeMillis(),
            audioDurationMs = durationMs,
            targetLang = _state.value.targetLang,
            lines = snapshot
        )
        val meetingStore = store
        val meaningful = snapshot.any { !it.partial } || durationMs > 0L
        if (meetingStore != null) {
            if (meaningful) meetingStore.save(finished) else meetingStore.delete(finished.id)
        }
        // 회의 기록으로 들어가지 않아도 메인 화면에서 바로 다시 들을 수 있게 남깁니다.
        val justFinished = if (durationMs > 0L) {
            FinishedMeeting(
                id = finished.id,
                title = finished.title,
                audio = meetingStore?.audioFile(finished.id)?.takeIf { it.isFile },
                durationMs = durationMs,
                lineCount = snapshot.count { !it.partial }
            )
        } else {
            null
        }
        _state.value = _state.value.copy(
            running = false,
            level = 0f,
            startedAt = 0L,
            lastFinished = justFinished,
            status = when {
                justFinished != null -> "$reason · 아래에서 방금 녹음을 바로 들어 보세요"
                meaningful -> "$reason · 회의 기록에 저장했습니다. 기록에서 다시 들을 수 있어요"
                else -> reason
            }
        )
        MeetingSessionService.stopQuietly(appContext)
    }

    // ------------------------------------------------------------------ 화면 명령

    fun selectTarget(lang: String) {
        // 지금은 한국어 전용이라 언어를 바꾸지 않습니다(번역 UI 주석 처리).
        if (!Lang.TRANSLATION_ENABLED) {
            if (lang != Lang.KOREAN) notice("지금은 한국어 전용입니다")
            return
        }
        if (lang == _state.value.targetLang) return
        _state.value = _state.value.copy(targetLang = lang)
        engineRef?.targetLang = lang
        saveSoon()
        val engine = appContext?.let { engine(it) } ?: return
        io.launch {
            runCatching {
                engine.prepareTranslation(Lang.KOREAN, lang)
                engine.prepareTranslation(lang, Lang.KOREAN)
            }
            translateMissing(lang)
        }
    }

    /** 화면에 보이는 모든 줄을 [lang] 으로 번역해 채웁니다(언어를 바꿨을 때). */
    private fun translateMissing(lang: String) {
        val engine = engineRef ?: return
        if (translating) return
        translating = true
        io.launch {
            try {
                val snapshot = withContext(Dispatchers.Main) { lines.lines() }
                for (line in snapshot) {
                    if (line.hasTranslation(lang)) continue
                    if (line.original.isBlank()) continue
                    val text = if (line.sourceLang == lang) {
                        line.original
                    } else {
                        runCatching { engine.translateLine(line.sourceLang, lang, line.original) }
                            .getOrDefault("")
                    }
                    if (text.isNotBlank()) {
                        withContext(Dispatchers.Main) {
                            lines.setTranslation(line.id, lang, text)
                            publish()
                        }
                    }
                }
            } finally {
                translating = false
                withContext(Dispatchers.Main) { saveSoon(300L) }
            }
        }
    }

    fun copyTranscript(context: Context) {
        val text = transcriptText()
        if (text.isBlank()) {
            notice("복사할 내용이 없습니다")
            return
        }
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("지니회의 회의록", text))
        notice("회의록을 복사했습니다")
    }

    fun saveTranscriptText(context: Context) {
        val text = transcriptText()
        if (text.isBlank()) {
            notice("저장할 내용이 없습니다")
            return
        }
        val app = context.applicationContext
        io.launch {
            val result = MeetingSaver.save(app, text)
            val message = result.getOrElse { "저장 실패: ${it.message ?: "알 수 없는 오류"}" }
            withContext(Dispatchers.Main) { notice(message) }
        }
    }

    fun clearTranscript() {
        lines.clear()
        publish()
        saveSoon(200L)
        notice("화면의 자막을 지웠습니다. 저장된 회의 기록은 그대로 남아 있어요")
    }

    fun transcriptText(): String =
        if (lines.isEmpty()) "" else lines.plainText(_state.value.targetLang)

    // ------------------------------------------------------------------ 모델·번역 도우미

    fun engine(context: Context): MeetingEngine {
        appContext = context.applicationContext
        return engineRef ?: MeetingEngine(context.applicationContext).also { engineRef = it }
    }

    fun modelStore(context: Context): ModelStore = engine(context).modelStore

    fun prepareTranslation(context: Context, source: String, target: String): Boolean =
        runCatching { engine(context).prepareTranslation(source, target) }.getOrDefault(false)

    fun translateLine(source: String, target: String, text: String): String =
        runCatching { engineRef?.translateLine(source, target, text) }.getOrNull().orEmpty()

    // ------------------------------------------------------------------ 알림 문구

    fun notice(message: String?) {
        _state.value = _state.value.copy(notice = message)
    }

    /** 아래쪽 상태 줄을 바꿉니다(모델 다운로드 안내 등). */
    fun setStatus(status: String) {
        _state.value = _state.value.copy(status = status)
    }

    fun consumeNotice() {
        if (_state.value.notice != null) _state.value = _state.value.copy(notice = null)
    }

    // ------------------------------------------------------------------ 저장

    /** 자막이 바뀌면 잠깐 모았다가 한 번에 씁니다(자막이 많아도 파일 쓰기가 잦지 않게). */
    private fun saveSoon(delayMs: Long = SAVE_DELAY_MS) {
        if (current == null) return
        main.removeCallbacks(saveRunnable)
        main.postDelayed(saveRunnable, delayMs)
    }

    /** 진행 중인 회의를 지금 상태로 저장합니다(화면 스레드에서 스냅숏을 뜹니다). */
    private fun persist() {
        val record = current ?: return
        val meetingStore = store ?: return
        val snapshot = record.copy(
            targetLang = _state.value.targetLang,
            lines = lines.lines(),
            audioDurationMs = recorder?.durationMs() ?: record.audioDurationMs
        )
        io.launch { runCatching { meetingStore.save(snapshot) } }
    }

    private fun publish() {
        _state.value = _state.value.copy(
            lines = lines.lines(),
            running = current != null
        )
    }

    // ------------------------------------------------------------------ 엔진 콜백

    private val listener = object : MeetingEngine.Listener {

        override fun onStatus(status: String) {
            _state.value = _state.value.copy(status = status, running = current != null)
        }

        override fun onPartial(
            speaker: String,
            original: String,
            translation: String,
            sourceLang: String
        ) {
            if (current == null) return
            lines.upsertPartial(speaker, original, sourceLang, _state.value.targetLang, translation)
            publish()
            // 진행 중 발화는 자주 바뀌므로 저장은 확정 줄이 나올 때 합니다.
        }

        override fun onFinal(
            speaker: String,
            original: String,
            translation: String,
            sourceLang: String,
            durationMs: Int
        ) {
            if (current == null) return
            lines.addFinal(
                speaker,
                original,
                sourceLang,
                translation,
                _state.value.targetLang,
                durationMs
            )
            publish()
            saveSoon()
            if (Lang.TRANSLATION_ENABLED && translation.isBlank()) translateMissing(_state.value.targetLang)
        }

        override fun onLevel(level: Float) {
            if (current == null) return
            _state.value = _state.value.copy(level = level)
        }

        override fun onError(message: String) {
            Log.w(TAG, "engine error: $message")
            _state.value = _state.value.copy(error = message, notice = message)
        }

        override fun onStopped(reason: String) {
            _state.value = _state.value.copy(running = false, level = 0f)
            if (current != null) finalize(reason)
        }
    }
}
