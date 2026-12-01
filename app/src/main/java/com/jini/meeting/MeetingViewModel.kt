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

/** 앱 화면의 새 버전 상태(다이얼로그·설정 화면이 함께 봅니다). */
data class AppUpdateUi(
    val checking: Boolean = false,
    val downloading: Boolean = false,
    val label: String = "",
    val percent: Float? = null,
    val latestVersion: String? = null,
    val releaseUrl: String = "",
    /** 다 받아 둔 새 버전(있으면 기다림 없이 바로 설치). */
    val readyVersion: String? = null,
    val upToDate: Boolean = false,
    val error: String? = null,
    /** "지금 바로 업데이트할까요?" 다이얼로그로 물을 버전. */
    val offerVersion: String? = null,
    val installing: Boolean = false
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

    /** 설정 화면과 업데이트 다이얼로그가 보는 새 버전 상태 */
    private val _update = MutableStateFlow(AppUpdateUi())
    val update: StateFlow<AppUpdateUi> = _update.asStateFlow()

    /** 시작 버튼을 눌렀는데 핵심 모델을 아직 받는 중일 때(다 받으면 자동으로 시작). */
    private var pendingStart = false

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
        watchModelDownload()
        watchUpdate()
        autoCheckUpdate()
        // 모델이 없으면 앱을 열자마자 백그라운드로 받기 시작합니다(다른 앱을 열어도 계속).
        ModelDownloadService.ensureModelsIfNeeded(getApplication())
    }

    // ------------------------------------------------------------ 모델 백그라운드 다운로드

    /** 포그라운드 서비스가 알려 주는 모델 다운로드 진행 상황을 화면 상태로 옮깁니다. */
    private fun watchModelDownload() {
        viewModelScope.launch {
            ModelDownloadBus.state.collect { bus ->
                when {
                    bus.running -> {
                        _modelBusy.value = true
                        if (!engine.isRunning) {
                            _state.value = _state.value.copy(status = bus.label)
                        }
                    }
                    else -> {
                        _modelBusy.value = false
                        refreshModels()
                    }
                }
                // 핵심 모델이 준비됐고 사용자가 시작을 눌러 뒀으면 기다리지 않고 바로 시작합니다.
                if (bus.coreReady && pendingStart && !engine.isRunning) {
                    startEngine()
                }
                bus.message?.let { message ->
                    ModelDownloadBus.consumeMessage()
                    _state.value = _state.value.copy(notice = message)
                }
            }
        }
    }

    // ------------------------------------------------------------------ 회의

    fun toggleRecording() {
        if (engine.isRunning) {
            engine.stop()
            _state.value = _state.value.copy(running = false, level = 0f)
        } else if (!engine.modelStore.isCoreReady()) {
            // 처음 한 번은 모델을 받아야 합니다. 받는 동안 화면이 막히지 않고,
            // 다 받으면(핵심 모델이 준비되면) 회의가 저절로 시작됩니다.
            pendingStart = true
            _state.value = _state.value.copy(
                running = false,
                error = null,
                notice = null,
                status = "음성 모델을 백그라운드로 받는 중입니다. 준비되면 바로 시작할게요"
            )
            ModelDownloadService.ensureModels(getApplication())
        } else {
            startEngine()
        }
    }

    private fun startEngine() {
        pendingStart = false
        _state.value = _state.value.copy(running = true, error = null, notice = null)
        engine.targetLang = _state.value.targetLang
        engine.start()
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
        ModelDownloadService.ensureModels(getApplication())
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

    // ------------------------------------------------------------ 새 버전(자동 업데이터)

    /**
     * 앱을 열 때마다 조용히 새 버전을 확인하고 미리 받아 둡니다(사용자 조작 없음).
     * 이미 다 받아 둔 새 버전이 있으면 바로 "지금 업데이트할까요?" 를 띄웁니다.
     */
    private fun autoCheckUpdate() {
        val app = getApplication<Application>()
        val local = BuildConfig.VERSION_NAME
        val ready = UpdateManager.readyVersion(app)
        if (ready != null && VersionMath.isNewer(ready, local) && !UpdateManager.isDeferred(app, ready)) {
            _update.value = _update.value.copy(
                latestVersion = ready,
                readyVersion = ready,
                offerVersion = ready
            )
            return
        }
        UpdateService.checkAndDownload(app, force = false)
    }

    /** 포그라운드 서비스가 알려 주는 새 버전 진행 상황을 화면 상태로 옮깁니다. */
    private fun watchUpdate() {
        viewModelScope.launch {
            AppUpdateBus.state.collect { bus ->
                val app = getApplication<Application>()
                val local = BuildConfig.VERSION_NAME
                val current = _update.value
                val offer = bus.readyVersion?.takeIf { version ->
                    VersionMath.isNewer(version, local) &&
                        !UpdateManager.isDeferred(app, version) &&
                        current.offerVersion == null &&
                        !current.installing
                }
                _update.value = current.copy(
                    checking = bus.checking,
                    downloading = bus.downloading,
                    label = bus.label,
                    percent = bus.percent,
                    latestVersion = bus.version ?: current.latestVersion,
                    releaseUrl = bus.releaseUrl.ifBlank { current.releaseUrl },
                    readyVersion = bus.readyVersion ?: current.readyVersion,
                    upToDate = bus.upToDate,
                    error = bus.error,
                    offerVersion = offer ?: current.offerVersion
                )
                bus.message?.let { message ->
                    AppUpdateBus.consumeMessage()
                    _state.value = _state.value.copy(notice = message)
                }
            }
        }
    }

    /** 설정의 '최신 버전 확인' — '나중에'를 눌러 둔 버전이라도 다시 받습니다. */
    fun checkForUpdate() {
        if (_update.value.checking || _update.value.downloading) return
        _update.value = _update.value.copy(checking = true, error = null, upToDate = false)
        UpdateService.checkAndDownload(getApplication(), force = true)
    }

    /** "업데이트" 를 누른 때: 기다림 없이 바로 설치 화면을 엽니다. */
    fun installUpdate() {
        val app = getApplication<Application>()
        val version = _update.value.offerVersion ?: _update.value.readyVersion ?: return
        val file = UpdateManager.downloadedFile(app, version)
        if (file == null) {
            UpdateManager.forgetReady(app)
            _update.value = _update.value.copy(readyVersion = null, offerVersion = null)
            _state.value = _state.value.copy(
                notice = "받아 둔 설치 파일이 없습니다. 설정에서 다시 받아 주세요."
            )
            return
        }
        if (!UpdateManager.canInstall(app)) {
            val opened = UpdateManager.openUnknownSources(app)
            _state.value = _state.value.copy(
                notice = if (opened) {
                    "설정에서 지니회의의 '알 수 없는 앱 설치'를 허용한 뒤 다시 '업데이트'를 눌러 주세요."
                } else {
                    "설정에서 지니회의의 '알 수 없는 앱 설치'를 허용해 주세요."
                }
            )
            return
        }
        val started = UpdateManager.install(app, file)
        _update.value = _update.value.copy(
            installing = started,
            offerVersion = if (started) null else _update.value.offerVersion
        )
        _state.value = _state.value.copy(
            notice = if (started) {
                "v$version 설치 화면을 열었습니다. '업데이트'를 눌러 주세요."
            } else {
                "설치 화면을 열지 못했습니다. GitHub 릴리스에서 직접 받아 주세요."
            }
        )
    }

    /** "나중에" 를 누른 때: 이 버전은 다시 묻지 않습니다(더 새 버전이 나오면 다시 물어봅니다). */
    fun laterUpdate() {
        val version = _update.value.offerVersion
        if (version != null) UpdateManager.defer(getApplication(), version)
        _update.value = _update.value.copy(offerVersion = null, installing = false)
        _state.value = _state.value.copy(
            notice = if (version != null) {
                "나중에 업데이트할 수 있습니다. 설정 › 최신 버전에서 다시 설치할 수 있어요."
            } else {
                null
            }
        )
    }
}
