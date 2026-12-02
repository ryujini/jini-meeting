package com.jini.meeting

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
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

/** 회의 기록 화면에서 여는 회의 하나. */
data class MeetingDetailState(
    val record: MeetingRecord? = null,
    val audio: File? = null,
    val loading: Boolean = false,
    val missing: Boolean = false
)

/**
 * 화면과 회의 세션을 잇습니다.
 *
 * 진행 중인 회의(마이크·자막·녹음)는 [MeetingSession] 이 들고 있으므로, 화면(ViewModel)이
 * 사라져도 회의는 끊기지 않습니다. 여기서는 화면 상태·모델·업데이트·회의 기록만 다룹니다.
 */
class MeetingViewModel(application: Application) : AndroidViewModel(application) {

    private val app: Application = application
    private val store = MeetingStore.forApp(application)

    /** 회의 화면 상태는 세션이 하나로 들고 있습니다(화면이 다시 만들어져도 그대로 이어짐). */
    val state: StateFlow<MeetingUiState> = MeetingSession.state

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

    /** 회의 기록 목록 */
    private val _history = MutableStateFlow<List<MeetingSummary>>(emptyList())
    val history: StateFlow<List<MeetingSummary>> = _history.asStateFlow()

    /** 회의 기록에서 연 회의 하나 */
    private val _detail = MutableStateFlow(MeetingDetailState())
    val detail: StateFlow<MeetingDetailState> = _detail.asStateFlow()

    /** 시작 버튼을 눌렀는데 핵심 모델을 아직 받는 중일 때(다 받으면 자동으로 시작). */
    private var pendingStart = false

    init {
        InternetGate.install(application)
        MeetingSession.attach(application)
        refreshModels()
        watchModelDownload()
        watchUpdate()
        autoCheckUpdate()
        // 모델이 없으면 앱을 열자마자 백그라운드로 받기 시작합니다(다른 앱을 열어도 계속).
        ModelDownloadService.ensureModelsIfNeeded(app)
        // 회의 도중에 앱이 꺼졌던 기록을 마무리해 목록에 남깁니다.
        viewModelScope.launch(Dispatchers.IO) {
            val recovered = store.recoverUnfinished(skipId = MeetingSession.currentMeetingId())
            withContext(Dispatchers.Main) {
                refreshHistory()
                if (recovered > 0) {
                    MeetingSession.notice(
                        "저장되지 않고 남아 있던 회의 ${recovered}건을 회의 기록에 마저 저장했습니다"
                    )
                }
            }
        }
    }

    // ------------------------------------------------------------ 모델 백그라운드 다운로드

    /** 포그라운드 서비스가 알려 주는 모델 다운로드 진행 상황을 화면 상태로 옮깁니다. */
    private fun watchModelDownload() {
        viewModelScope.launch {
            ModelDownloadBus.state.collect { bus ->
                when {
                    bus.running -> {
                        _modelBusy.value = true
                        if (!MeetingSession.isRunning()) {
                            MeetingSession.setStatus(bus.label)
                        }
                    }
                    else -> {
                        _modelBusy.value = false
                        refreshModels()
                    }
                }
                // 핵심 모델이 준비됐고 사용자가 시작을 눌러 뒀으면 기다리지 않고 바로 시작합니다.
                if (bus.coreReady && pendingStart && !MeetingSession.isRunning()) {
                    startSession()
                }
                bus.message?.let { message ->
                    ModelDownloadBus.consumeMessage()
                    MeetingSession.notice(message)
                }
            }
        }
    }

    // ------------------------------------------------------------------ 회의

    fun toggleRecording() {
        if (MeetingSession.isRunning()) {
            MeetingSessionService.stop(app)
        } else if (!MeetingSession.modelStore(app).isCoreReady()) {
            // 인터넷을 꺼 둔 상태에서는 모델을 받을 수 없으니 그 사실을 먼저 알려 줍니다.
            if (!InternetGate.isAllowed(app)) {
                MeetingSession.notice(
                    "음성 인식 모델이 아직 없습니다. 설정에서 '외부 인터넷 연결 허용'을 켜고 한 번만 받아 주세요"
                )
                return
            }
            // 처음 한 번은 모델을 받아야 합니다. 받는 동안 화면이 막히지 않고,
            // 다 받으면(핵심 모델이 준비되면) 회의가 저절로 시작됩니다.
            pendingStart = true
            MeetingSession.setStatus("음성 모델을 백그라운드로 받는 중입니다. 준비되면 바로 시작할게요")
            ModelDownloadService.ensureModels(app)
        } else {
            startSession()
        }
    }

    /**
     * 설정의 '외부 인터넷 연결 허용' 스위치(기본 켜짐).
     * 끄면 업데이트 확인·모델 내려받기를 멈추고, 다시 켜면 밀렸던 일을 이어서 합니다.
     */
    fun setInternetAllowed(allowed: Boolean) {
        InternetGate.setAllowed(app, allowed)
        if (allowed) {
            MeetingSession.notice("외부 인터넷 연결을 켰습니다")
            autoCheckUpdate()
            ModelDownloadService.ensureModelsIfNeeded(app)
        } else {
            MeetingSession.notice(
                "외부 인터넷 연결을 껐습니다. 폰 안에서 도는 기능(녹음·음성 인식·다시 듣기)만 동작합니다"
            )
        }
    }

    /** 포그라운드 서비스를 띄워 회의를 시작합니다(서비스가 없으면 화면 안에서 바로 시작). */
    private fun startSession() {
        pendingStart = false
        if (MeetingSessionService.start(app)) return
        if (!MeetingSession.begin(app)) {
            MeetingSession.setStatus("회의를 시작하지 못했습니다. 잠시 뒤 다시 시도해 주세요")
        }
    }

    fun selectTarget(lang: String) = MeetingSession.selectTarget(lang)

    fun clearTranscript() = MeetingSession.clearTranscript()

    fun copyTranscript() = MeetingSession.copyTranscript(app)

    fun saveTranscript() = MeetingSession.saveTranscriptText(app)

    fun consumeNotice() = MeetingSession.consumeNotice()

    // ------------------------------------------------------------------ 회의 기록

    fun refreshHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            val running = MeetingSession.currentMeetingId()
            val list = runCatching { store.list() }.getOrDefault(emptyList())
                // 아직 진행 중인 회의는 '기록'에 넣지 않습니다(끝나면 자동으로 들어갑니다).
                .filter { it.id != running }
            _history.value = list
        }
    }

    fun openMeeting(id: String) {
        _detail.value = MeetingDetailState(loading = true)
        viewModelScope.launch(Dispatchers.IO) {
            val record = runCatching { store.load(id) }.getOrNull()
            val audio = store.audioFile(id).takeIf { it.isFile }
            _detail.value = MeetingDetailState(
                record = record,
                audio = audio,
                loading = false,
                missing = record == null
            )
            if (record == null) MeetingSession.notice("회의 기록을 읽지 못했습니다")
        }
    }

    fun closeDetail() {
        _detail.value = MeetingDetailState()
    }

    fun deleteMeeting(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val ok = runCatching { store.delete(id) }.getOrDefault(false)
            withContext(Dispatchers.Main) {
                closeDetail()
                refreshHistory()
                MeetingSession.notice(
                    if (ok) "회의 기록을 지웠습니다" else "회의 기록을 지우지 못했습니다"
                )
            }
        }
    }

    /** 지금 열어 둔 회의의 녹음을 '다운로드/JiniMeeting' 으로 내보냅니다. */
    fun exportDetailAudio() {
        val detail = _detail.value
        val record = detail.record ?: return
        val file = detail.audio
        if (file == null) {
            MeetingSession.notice("이 회의에는 저장된 녹음이 없습니다")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val result = MeetingExport.exportAudio(app, file, MeetingExport.audioName(record))
            val message = result.getOrElse { "녹음 저장 실패: ${it.message ?: "알 수 없는 오류"}" }
            withContext(Dispatchers.Main) { MeetingSession.notice(message) }
        }
    }

    /** 지금 열어 둔 회의의 자막을 `.txt` 로 내보냅니다. */
    fun exportDetailText() {
        val record = _detail.value.record ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val result = MeetingExport.exportText(app, record)
            val message = result.getOrElse { "자막 저장 실패: ${it.message ?: "알 수 없는 오류"}" }
            withContext(Dispatchers.Main) { MeetingSession.notice(message) }
        }
    }

    fun shareDetailAudio() {
        val detail = _detail.value
        val record = detail.record ?: return
        val file = detail.audio ?: run {
            MeetingSession.notice("이 회의에는 저장된 녹음이 없습니다")
            return
        }
        val shared = MeetingExport.shareAudio(app, file, MeetingExport.audioName(record))
        if (!shared) MeetingSession.notice("공유할 앱을 찾지 못했습니다")
    }

    // ------------------------------------------------------------------ 모델

    fun refreshModels() {
        val modelStore = MeetingSession.modelStore(app)
        val items = Models.all.map { file ->
            ModelItemState(file, modelStore.bytesOnDisk(file), modelStore.isReady(file))
        }
        _models.value = items
    }

    fun downloadMissingModels() {
        if (!InternetGate.isAllowed(app)) {
            MeetingSession.notice(InternetGate.NOTICE)
            return
        }
        ModelDownloadService.ensureModels(app)
    }

    fun deleteModel(file: ModelFile) {
        viewModelScope.launch(Dispatchers.IO) {
            MeetingSession.modelStore(app).delete(file)
            refreshModels()
        }
    }

    fun prepareTranslationPack(source: String, target: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val ok = MeetingSession.prepareTranslation(app, source, target)
            _packs.value = _packs.value + ("$source>$target" to ok)
        }
    }

    // ------------------------------------------------------------ 새 버전(자동 업데이터)

    /**
     * 앱을 열 때마다 조용히 새 버전을 확인하고 미리 받아 둡니다(사용자 조작 없음).
     * 이미 다 받아 둔 새 버전이 있으면 바로 "지금 업데이트할까요?" 를 띄웁니다.
     */
    private fun autoCheckUpdate() {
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
        // '외부 인터넷 연결'을 꺼 두었으면 확인하지 않습니다(설정 화면에서 안내).
        if (!InternetGate.isAllowed(app)) return
        UpdateService.checkAndDownload(app, force = false)
    }

    /** 포그라운드 서비스가 알려 주는 새 버전 진행 상황을 화면 상태로 옮깁니다. */
    private fun watchUpdate() {
        viewModelScope.launch {
            AppUpdateBus.state.collect { bus ->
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
                    MeetingSession.notice(message)
                }
            }
        }
    }

    /** 설정의 '최신 버전 확인' — '나중에'를 눌러 둔 버전이라도 다시 받습니다. */
    fun checkForUpdate() {
        if (_update.value.checking || _update.value.downloading) return
        if (!InternetGate.isAllowed(app)) {
            _update.value = _update.value.copy(error = InternetGate.NOTICE)
            MeetingSession.notice(InternetGate.NOTICE)
            return
        }
        _update.value = _update.value.copy(checking = true, error = null, upToDate = false)
        UpdateService.checkAndDownload(app, force = true)
    }

    /** "업데이트" 를 누른 때: 기다림 없이 바로 설치 화면을 엽니다. */
    fun installUpdate() {
        val version = _update.value.offerVersion ?: _update.value.readyVersion ?: return
        val file = UpdateManager.downloadedFile(app, version)
        if (file == null) {
            UpdateManager.forgetReady(app)
            _update.value = _update.value.copy(readyVersion = null, offerVersion = null)
            MeetingSession.notice("받아 둔 설치 파일이 없습니다. 설정에서 다시 받아 주세요.")
            return
        }
        if (!UpdateManager.canInstall(app)) {
            val opened = UpdateManager.openUnknownSources(app)
            MeetingSession.notice(
                if (opened) {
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
        MeetingSession.notice(
            if (started) {
                "v$version 설치 화면을 열었습니다. '업데이트'를 눌러 주세요."
            } else {
                "설치 화면을 열지 못했습니다. GitHub 릴리스에서 직접 받아 주세요."
            }
        )
    }

    /** "나중에" 를 누른 때: 이 버전은 다시 묻지 않습니다(더 새 버전이 나오면 다시 물어봅니다). */
    fun laterUpdate() {
        val version = _update.value.offerVersion
        if (version != null) UpdateManager.defer(app, version)
        _update.value = _update.value.copy(offerVersion = null, installing = false)
        MeetingSession.notice(
            if (version != null) {
                "나중에 업데이트할 수 있습니다. 설정 › 최신 버전에서 다시 설치할 수 있어요."
            } else {
                null
            }
        )
    }

    override fun onCleared() {
        // 진행 중인 회의는 세션(포그라운드 서비스)이 들고 있으므로 여기서 끄지 않습니다.
        super.onCleared()
    }
}
