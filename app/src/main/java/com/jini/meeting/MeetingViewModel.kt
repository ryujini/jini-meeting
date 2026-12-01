package com.jini.meeting

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 설정 화면에 보여 줄 모델 한 줄의 상태. */
data class ModelItemState(
    val file: ModelFile,
    val bytes: Long,
    val ready: Boolean
) {
    val progress: Float get() = (bytes.toFloat() / file.expectedBytes).coerceIn(0f, 1f)
}

data class MeetingUiState(
    val running: Boolean = false,
    val status: String = "마이크 버튼을 누르고 회의를 시작하세요",
    val targetLang: String = Lang.KOREAN,
    val lines: List<TranscriptLine> = emptyList(),
    val error: String? = null,
    val level: Float = 0f,
    val notice: String? = null
)

/**
 * 화면과 엔진을 잇습니다. 엔진은 폰 안에서만 돌고, 여기서는 화면에 보여 줄 상태(자막 목록,
 * 번역 언어, 모델 상태)를 관리합니다.
 */
class MeetingViewModel(application: Application) : AndroidViewModel(application) {

    private val engine = MeetingEngine(application)
    private val store = TranscriptStore()

    private val _state = MutableStateFlow(MeetingUiState(targetLang = Lang.KOREAN))
    val state: StateFlow<MeetingUiState> = _state.asStateFlow()

    private val _models = MutableStateFlow<List<ModelItemState>>(emptyList())
    val models: StateFlow<List<ModelItemState>> = _models.asStateFlow()

    private val _modelBusy = MutableStateFlow(false)
    val modelBusy: StateFlow<Boolean> = _modelBusy.asStateFlow()

    /** "ko>ja" -> 언어팩이 준비됐는지 */
    private val _packs = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val packs: StateFlow<Map<String, Boolean>> = _packs.asStateFlow()

    private var translating = false

    init {
        engine.listener = object : MeetingEngine.Listener {
            override fun onStatus(status: String) {
                _state.value = _state.value.copy(status = status, running = engine.isRunning)
            }

            override fun onPartial(
                speaker: String,
                original: String,
                translation: String,
                sourceLang: String
            ) {
                store.upsertPartial(speaker, original, sourceLang, _state.value.targetLang, translation)
                publish()
            }

            override fun onFinal(
                speaker: String,
                original: String,
                translation: String,
                sourceLang: String,
                durationMs: Int
            ) {
                store.addFinal(speaker, original, sourceLang, translation, _state.value.targetLang, durationMs)
                publish()
                // 방금 언어를 바꿨다면 이전 줄이 아직 번역되지 않았을 수 있습니다.
                ensureTranslated(_state.value.targetLang)
            }

            override fun onLevel(level: Float) {
                _state.value = _state.value.copy(level = level)
            }

            override fun onError(message: String) {
                _state.value = _state.value.copy(error = message, notice = message)
            }

            override fun onStopped(reason: String) {
                _state.value = _state.value.copy(
                    running = false,
                    level = 0f,
                    status = reason
                )
            }
        }
        refreshModels()
    }

    // ------------------------------------------------------------------ 회의

    fun toggleRecording() {
        if (engine.isRunning) {
            engine.stop()
            _state.value = _state.value.copy(running = false, level = 0f)
        } else {
            _state.value = _state.value.copy(running = true, error = null, notice = null)
            engine.targetLang = _state.value.targetLang
            engine.start()
        }
    }

    fun selectTarget(lang: String) {
        if (lang == _state.value.targetLang) return
        _state.value = _state.value.copy(targetLang = lang)
        engine.targetLang = lang
        viewModelScope.launch(Dispatchers.IO) {
            engine.prepareTranslation(Lang.KOREAN, lang)
            engine.prepareTranslation(lang, Lang.KOREAN)
            ensureTranslated(lang)
        }
    }

    /** 화면의 번역 칸이 비어 있는 줄을 모두 번역합니다(언어 전환·발화 직후). */
    private fun ensureTranslated(target: String) {
        if (translating) return
        translating = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val snapshot = store.lines()
                for (line in snapshot) {
                    if (line.hasTranslation(target)) continue
                    if (line.original.isBlank()) continue
                    val text = if (line.sourceLang == target) {
                        line.original
                    } else {
                        engine.translateLine(line.sourceLang, target, line.original)
                    }
                    if (text.isNotBlank()) {
                        store.setTranslation(line.id, target, text)
                        withContext(Dispatchers.Main) { publish() }
                    }
                }
            } finally {
                translating = false
            }
        }
    }

    fun clearTranscript() {
        store.clear()
        publish()
    }

    fun copyTranscript() {
        val text = store.plainText(_state.value.targetLang)
        if (text.isBlank()) {
            _state.value = _state.value.copy(notice = "복사할 내용이 없습니다")
            return
        }
        val context = getApplication<Application>()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("지니회의 회의록", text))
        _state.value = _state.value.copy(notice = "회의록을 복사했습니다")
    }

    fun saveTranscript() {
        val text = store.plainText(_state.value.targetLang)
        if (text.isBlank()) {
            _state.value = _state.value.copy(notice = "저장할 내용이 없습니다")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val result = MeetingSaver.save(getApplication(), text)
            val message = result.getOrElse { "저장 실패: ${it.message ?: "알 수 없는 오류"}" }
            withContext(Dispatchers.Main) {
                _state.value = _state.value.copy(notice = message)
            }
        }
    }

    fun consumeNotice() {
        if (_state.value.notice != null) _state.value = _state.value.copy(notice = null)
    }

    // ------------------------------------------------------------------ 모델

    fun refreshModels() {
        val items = Models.all.map { file ->
            ModelItemState(file, engine.modelStore.bytesOnDisk(file), engine.modelStore.isReady(file))
        }
        _models.value = items
    }

    fun downloadMissingModels() {
        if (_modelBusy.value) return
        _modelBusy.value = true
        viewModelScope.launch(Dispatchers.IO) {
            engine.modelStore.ensureAll { _, _ -> refreshModels() }
            refreshModels()
            _modelBusy.value = false
        }
    }

    fun deleteModel(file: ModelFile) {
        viewModelScope.launch(Dispatchers.IO) {
            engine.modelStore.delete(file)
            refreshModels()
        }
    }

    fun prepareTranslationPack(source: String, target: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val ok = engine.prepareTranslation(source, target)
            _packs.value = _packs.value + ("$source>$target" to ok)
        }
    }

    private fun publish() {
        _state.value = _state.value.copy(
            lines = store.lines(),
            running = engine.isRunning
        )
    }

    override fun onCleared() {
        engine.release()
        super.onCleared()
    }
}
