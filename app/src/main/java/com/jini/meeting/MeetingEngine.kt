package com.jini.meeting

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 회의용 온디바이스 엔진.
 *
 * ```
 * 마이크(AudioRecord, 16kHz)
 *   → Silero VAD (말소리 구간만 자름)
 *   → SenseVoice Small (발화 받아쓰기 + 언어 판별)
 *   → 3D-Speaker 임베딩 → SpeakerTracker (A/B/C …)
 *   → ML Kit 번역 (선택한 언어로)
 * ```
 *
 * 서버도 API 키도 쓰지 않습니다. 모든 처리는 폰 안에서 끝납니다.
 */
class MeetingEngine(private val context: Context) {

    interface Listener {
        fun onStatus(status: String)
        fun onPartial(speaker: String, original: String, translation: String, sourceLang: String)
        fun onFinal(
            speaker: String,
            original: String,
            translation: String,
            sourceLang: String,
            durationMs: Int
        )
        fun onLevel(level: Float)
        fun onError(message: String)
        fun onStopped(reason: String)
    }

    var listener: Listener? = null

    /** 오른쪽 번역 영역에 보여 줄 언어. 회의 중에 바꾸면 다음 발화부터 새 언어로 번역합니다. */
    @Volatile
    var targetLang: String = Lang.KOREAN

    val modelStore = ModelStore(context)
    private val translator = TranslatorHub(context) { status -> post { listener?.onStatus(status) } }
    private val tracker = SpeakerTracker()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main = Handler(Looper.getMainLooper())

    private var session: Job? = null
    private var audioJob: Job? = null
    private var worker: Job? = null
    private var partialWorker: Job? = null

    private var recognizer: OfflineRecognizer? = null
    private var vad: Vad? = null
    private var embedder: SpeakerEmbeddingExtractor? = null

    private val asrLock = Any()
    private val embedLock = Any()
    private val vadLock = Any()

    private val segmentQueue = LinkedBlockingQueue<FloatArray>(4)
    private val partialQueue = LinkedBlockingQueue<FloatArray>(1)

    @Volatile
    private var audioRecord: AudioRecord? = null

    /**
     * 마이크에서 읽은 소리(16kHz 16bit PCM)를 녹음 파일에 넘기는 곳.
     * 회의 중이면 [MeetingSession] 이 `audio.wav` 에 덧붙여 씁니다.
     */
    @Volatile
    var pcmSink: ((ShortArray, Int) -> Unit)? = null

    @Volatile
    var isRunning: Boolean = false
        private set

    // ------------------------------------------------------------------ 시작/정지

    fun start() {
        if (isRunning) return
        // 모델 다운로드는 포그라운드 서비스가 맡습니다. 여기서는 이미 받아 둔 핵심 모델로
        // 곧바로 회의를 시작합니다(화자 구분 모델은 없어도 됩니다).
        if (!modelStore.isCoreReady()) {
            val message = "음성 인식 모델을 아직 받는 중입니다. 준비되면 바로 회의를 시작할게요"
            post {
                listener?.onError(message)
                listener?.onStopped(message)
            }
            return
        }
        isRunning = true
        segmentQueue.clear()
        partialQueue.clear()
        tracker.reset()
        post { listener?.onStatus("음성 인식 엔진 불러오는 중… (잠시 걸립니다)") }

        session = scope.launch {
            try {
                prepareEngines()
                if (!isRunning) return@launch

                // 번역 언어팩(수십 MB)은 회의 시작을 막지 않습니다. 지금은 한국어 전용이라 받지 않습니다.
                // (번역을 다시 켈 때: targetLang != Lang.KOREAN 이면 뒤에서 prepare)
                if (Lang.TRANSLATION_ENABLED && targetLang != Lang.KOREAN) {
                    launch { runCatching { translator.prepare(Lang.KOREAN, targetLang) } }
                }

                startAudio()
                startWorkers()
                val speakerReady = modelStore.isReady(Models.speaker)
                post {
                    listener?.onStatus(
                        if (speakerReady) "듣는 중 · 화자 구분 A/B/C"
                        else "듣는 중 · 화자 구분 모델은 뒤에서 받는 중"
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e(TAG, "engine start failed", e)
                isRunning = false
                val message = e.message ?: e.javaClass.simpleName
                post {
                    listener?.onError(message)
                    listener?.onStopped(message)
                }
            }
        }
    }

    fun stop() {
        if (!isRunning && session == null) return
        isRunning = false
        segmentQueue.clear()
        partialQueue.clear()
        releaseAudio()
        session?.cancel()
        session = null
        audioJob?.cancel()
        audioJob = null
        worker?.cancel()
        worker = null
        partialWorker?.cancel()
        partialWorker = null
        synchronized(vadLock) {
            runCatching { vad?.reset() }
        }
        post { listener?.onStopped("회의를 마쳤습니다") }
    }

    /** 줄 하나를 번역합니다(언어를 바꾼 뒤 지난 발화를 다시 번역할 때 사용). */
    fun translateLine(source: String, target: String, text: String): String =
        translator.translate(source, target, text)

    /** 번역 언어팩을 미리 받아 둡니다. */
    fun prepareTranslation(source: String, target: String): Boolean =
        translator.prepare(source, target)

    fun release() {
        stop()
        runCatching { recognizer?.release() }
        recognizer = null
        synchronized(vadLock) { runCatching { vad?.release() } }
        vad = null
        runCatching { embedder?.release() }
        embedder = null
        translator.close()
    }

    // ------------------------------------------------------------------ 엔진 준비

    private fun prepareEngines() {
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)

        if (recognizer == null) {
            recognizer = OfflineRecognizer(
                config = OfflineRecognizerConfig(
                    featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                    modelConfig = OfflineModelConfig(
                        senseVoice = OfflineSenseVoiceModelConfig(
                            model = modelStore.pathOf(Models.asr).absolutePath,
                            language = "auto",
                            useInverseTextNormalization = true
                        ),
                        tokens = modelStore.pathOf(Models.tokens).absolutePath,
                        numThreads = threads,
                        debug = false,
                        provider = "cpu"
                    ),
                    decodingMethod = "greedy_search"
                )
            )
        }

        if (vad == null) {
            vad = Vad(
                config = VadModelConfig(
                    sileroVadModelConfig = SileroVadModelConfig(
                        model = modelStore.pathOf(Models.vad).absolutePath,
                        threshold = 0.5f,
                        minSilenceDuration = 0.35f,
                        minSpeechDuration = 0.25f,
                        windowSize = WINDOW_SIZE,
                        maxSpeechDuration = 8.0f
                    ),
                    sampleRate = SAMPLE_RATE,
                    numThreads = 1,
                    provider = "cpu",
                    debug = false
                )
            )
        }

        if (embedder == null && modelStore.isReady(Models.speaker)) {
            embedder = SpeakerEmbeddingExtractor(
                config = SpeakerEmbeddingExtractorConfig(
                    model = modelStore.pathOf(Models.speaker).absolutePath,
                    numThreads = 1,
                    debug = false,
                    provider = "cpu"
                )
            )
        }
    }

    // ------------------------------------------------------------------ 마이크

    private fun startAudio() {
        audioJob = scope.launch {
            val rec = openRecorder()
            if (rec == null) {
                isRunning = false
                post {
                    listener?.onError("마이크를 열지 못했습니다")
                    listener?.onStopped("마이크 오류")
                }
                return@launch
            }
            audioRecord = rec
            rec.startRecording()

            val raw = ShortArray(WINDOW_SIZE)
            val live = ArrayList<Float>(SAMPLE_RATE * 12)
            var lastPartialAt = 0L

            try {
                while (isRunning && isActive) {
                    val read = rec.read(raw, 0, raw.size)
                    if (read < 0) {
                        Log.w(TAG, "AudioRecord.read=$read")
                        break
                    }
                    if (read == 0) continue

                    // 녹음 파일에 소리를 그대로 남깁니다(인식과 별개로 항상 저장).
                    runCatching { pcmSink?.invoke(raw, read) }

                    val block = FloatArray(read) { raw[it] / 32768f }
                    postLevel(block)
                    if (read >= WINDOW_SIZE) {
                        synchronized(vadLock) {
                            try {
                                vad?.acceptWaveform(block)
                            } catch (e: Throwable) {
                                Log.e(TAG, "vad failed; segmenting by energy", e)
                            }
                        }
                    }

                    val speaking = synchronized(vadLock) { vad?.isSpeechDetected() == true }
                    val pending = synchronized(vadLock) { vad?.empty() == false }

                    if (speaking || pending) {
                        live.addAll(block.toList())
                        if (live.size > SAMPLE_RATE * 14) {
                            live.subList(0, live.size - SAMPLE_RATE * 14).clear()
                        }
                    } else if (live.isNotEmpty()) {
                        live.clear()
                    }

                    while (true) {
                        val segment = pollSegment() ?: break
                        live.clear()
                        enqueueSegment(segment)
                    }

                    val now = SystemClock.elapsedRealtime()
                    if (speaking && live.size >= MIN_PARTIAL_SAMPLES &&
                        now - lastPartialAt >= PARTIAL_INTERVAL_MS
                    ) {
                        lastPartialAt = now
                        if (partialQueue.isEmpty()) {
                            partialQueue.offer(live.toFloatArray())
                        }
                    }
                }
            } finally {
                // 남은 말소리를 마지막으로 한 번 더 인식합니다.
                runCatching {
                    synchronized(vadLock) { vad?.flush() }
                    while (true) {
                        val segment = pollSegment() ?: break
                        enqueueSegment(segment)
                    }
                }
                releaseAudio()
            }
        }
    }

    /** VAD 가 잘라 둔 발화 하나를 꺼냅니다. 없으면 null. */
    private fun pollSegment(): FloatArray? = synchronized(vadLock) {
        val engine = vad ?: return null
        if (engine.empty()) return null
        val samples = engine.front().samples
        engine.pop()
        samples
    }

    private fun openRecorder(): AudioRecord? {
        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val bufferBytes = max(minBuffer * 4, SAMPLE_RATE * 2)
        for (source in intArrayOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)) {
            try {
                val rec = AudioRecord(
                    source,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferBytes
                )
                if (rec.state == AudioRecord.STATE_INITIALIZED) return rec
                rec.release()
            } catch (e: Exception) {
                Log.w(TAG, "AudioRecord source $source unavailable", e)
            }
        }
        return null
    }

    private fun releaseAudio() {
        val rec = audioRecord
        audioRecord = null
        try {
            rec?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "record stop", e)
        }
        try {
            rec?.release()
        } catch (e: Exception) {
            Log.w(TAG, "record release", e)
        }
    }

    // ------------------------------------------------------------------ 인식 작업

    private fun startWorkers() {
        worker = scope.launch {
            while (isActive && isRunning) {
                val segment = try {
                    segmentQueue.poll(200, TimeUnit.MILLISECONDS)
                } catch (e: InterruptedException) {
                    break
                } ?: continue
                if (!isRunning) break
                processSegment(segment)
            }
        }
        partialWorker = scope.launch {
            while (isActive && isRunning) {
                val snapshot = try {
                    partialQueue.poll(200, TimeUnit.MILLISECONDS)
                } catch (e: InterruptedException) {
                    break
                } ?: continue
                if (!isRunning) break
                // 확정 발화가 밀려 있으면 그것부터 처리합니다.
                if (segmentQueue.isNotEmpty()) continue
                processPartial(snapshot)
            }
        }
    }

    private fun enqueueSegment(samples: FloatArray) {
        if (samples.size < SAMPLE_RATE / 5) return
        if (!segmentQueue.offer(samples)) {
            segmentQueue.poll()
            segmentQueue.offer(samples)
        }
    }

    private fun processSegment(samples: FloatArray) {
        val durationMs = samples.size * 1000 / SAMPLE_RATE
        val recognized = recognize(samples) ?: return
        val text = clean(recognized.first)
        if (text.isEmpty()) return

        val sourceLang = Lang.detect(recognized.second, text)
        val embedding = embeddingOf(samples)
        val speaker = tracker.assign(embedding, durationMs)
        // 한국어 전용: 번역 없이 원문만 남깁니다.
        // (번역을 다시 켈 때 아래 두 줄의 주석을 풀고 translation = "" 를 지우세요)
        // val target = targetLang
        // val translation = if (sourceLang == target) text else translator.translate(sourceLang, target, text)
        val translation = ""
        if (!isRunning) return
        post { listener?.onFinal(speaker, text, translation, sourceLang, durationMs) }
    }

    private fun processPartial(samples: FloatArray) {
        val recognized = recognize(samples) ?: return
        val text = clean(recognized.first)
        if (text.isEmpty()) return
        val sourceLang = Lang.detect(recognized.second, text)
        // 한국어 전용: 듣는 중인 발화도 원문만 보여 줍니다(번역 주석 처리).
        // val target = targetLang
        // val translation = if (sourceLang == target) text else translator.translate(sourceLang, target, text)
        val translation = ""
        if (!isRunning) return
        val speaker = tracker.lastLabel()
        post { listener?.onPartial(speaker, text, translation, sourceLang) }
    }

    /** 발화를 받아씁니다. @return (텍스트, 인식기가 판단한 언어) */
    private fun recognize(samples: FloatArray): Pair<String, String>? {
        val engine = recognizer ?: return null
        return try {
            synchronized(asrLock) {
                val stream = engine.createStream()
                try {
                    stream.acceptWaveform(samples, SAMPLE_RATE)
                    engine.decode(stream)
                    val result = engine.getResult(stream)
                    result.text to result.lang
                } finally {
                    stream.release()
                }
            }
        } catch (e: Throwable) {
            Log.e(TAG, "recognize failed", e)
            null
        }
    }

    /**
     * 화자 임베딩 엔진. 화자 구분 모델을 뒤에서 다 받았으면 회의 중이라도 그때부터 씁니다.
     */
    private fun embedderNow(): SpeakerEmbeddingExtractor? {
        embedder?.let { return it }
        if (!modelStore.isReady(Models.speaker)) return null
        synchronized(embedLock) {
            if (embedder == null && modelStore.isReady(Models.speaker)) {
                embedder = runCatching {
                    SpeakerEmbeddingExtractor(
                        config = SpeakerEmbeddingExtractorConfig(
                            model = modelStore.pathOf(Models.speaker).absolutePath,
                            numThreads = 1,
                            debug = false,
                            provider = "cpu"
                        )
                    )
                }.onFailure { Log.w(TAG, "speaker model not ready yet", it) }.getOrNull()
            }
            return embedder
        }
    }

    private fun embeddingOf(samples: FloatArray): FloatArray? {
        val engine = embedderNow() ?: return null
        if (samples.size < SAMPLE_RATE / 2) return null
        return try {
            synchronized(embedLock) {
                val stream = engine.createStream()
                try {
                    stream.acceptWaveform(samples, SAMPLE_RATE)
                    if (engine.isReady(stream)) engine.compute(stream) else null
                } finally {
                    stream.release()
                }
            }
        } catch (e: Throwable) {
            Log.w(TAG, "speaker embedding failed", e)
            null
        }
    }

    // ------------------------------------------------------------------ 도우미

    /** `<|ko|>` 같은 태그와 군더더기를 지웁니다. */
    private fun clean(raw: String): String {
        if (raw.isBlank()) return ""
        var text = tagPattern.replace(raw, " ")
        text = text.replace(whitespace, " ").trim()
        text = text.trim(' ', '\n', '\t', '。', '、', ',', '.', '!', '?', '\'', '"', '“', '”', '「', '」')
        if (text.isEmpty()) return ""
        if (text == "♪" || text == "[음악]") return ""
        return text.take(300)
    }

    @Volatile
    private var levelTick = 0

    private fun postLevel(block: FloatArray) {
        // 화면 갱신은 초당 30번이면 충분합니다(32ms 블록마다 보내면 과합니다).
        levelTick++
        if (levelTick % 5 != 0) return
        var sum = 0.0
        for (v in block) sum += v.toDouble() * v
        val rms = sqrt(sum / block.size).toFloat()
        post { listener?.onLevel(rms) }
    }

    private fun post(action: () -> Unit) {
        main.post { runCatching(action) }
    }

    companion object {
        private const val TAG = "MeetingEngine"
        const val SAMPLE_RATE = 16_000
        private const val WINDOW_SIZE = 512
        private const val MIN_PARTIAL_SAMPLES = SAMPLE_RATE * 6 / 5 // 1.2초
        private const val PARTIAL_INTERVAL_MS = 1600L

        private val tagPattern = Regex("<\\|[^|]*\\|>")
        private val whitespace = Regex("\\s+")
    }
}
