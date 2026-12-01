package com.jini.meeting

/**
 * 앱이 쓰는 온디바이스 모델 목록. APK 에는 작은 VAD 만 넣고, 큰 모델은 처음 한 번만 내려받습니다.
 * URL 과 크기는 실제 공개 배포본으로 확인한 값입니다(내려받을 때 진행률·무결성 검사에 사용).
 */
data class ModelFile(
    val id: String,
    val title: String,
    val fileName: String,
    val url: String?,
    val expectedBytes: Long,
    val assetName: String? = null
) {
    val downloadable: Boolean get() = url != null
    val sizeLabel: String get() = formatBytes(expectedBytes)
}

object Models {

    private const val HF_BASE =
        "https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/main"

    private const val SPEAKER_URL =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/speaker-recongition-models/" +
            "3dspeaker_speech_campplus_sv_zh_en_16k-common_advanced.onnx"

    /** 폰 안에 들어 있는 음성 구간 감지 모델(약 629KB). */
    val vad = ModelFile(
        id = "vad",
        title = "음성 구간 감지 (Silero VAD)",
        fileName = "silero_vad.onnx",
        url = null,
        expectedBytes = 643_854L,
        assetName = "silero_vad.onnx"
    )

    /** 한국어·일본어·영어·중국어를 한 모델로 받아쓰는 다국어 인식기. */
    val asr = ModelFile(
        id = "asr",
        title = "음성 인식 (SenseVoice Small · 다국어)",
        fileName = "model.int8.onnx",
        url = "$HF_BASE/model.int8.onnx",
        expectedBytes = 239_233_841L
    )

    val tokens = ModelFile(
        id = "tokens",
        title = "음성 인식 토큰표",
        fileName = "tokens.txt",
        url = "$HF_BASE/tokens.txt",
        expectedBytes = 315_894L
    )

    /** 목소리 지문(화자 임베딩)으로 A/B/C 를 나누는 모델. */
    val speaker = ModelFile(
        id = "speaker",
        title = "화자 구분 (3D-Speaker CAM++)",
        fileName = "3dspeaker_speech_campplus_sv_zh_en_16k-common_advanced.onnx",
        url = SPEAKER_URL,
        expectedBytes = 28_281_165L
    )

    /** 설정 화면에 차례로 보여 줄 전체 목록. */
    val all: List<ModelFile> = listOf(asr, tokens, speaker, vad)

    /**
     * 회의를 시작하는 데 꼭 필요한 모델. 음성 인식(asr·tokens)과 폰에 들어 있는 VAD 만 있으면
     * 화자 구분 모델이 아직 없어도 바로 회의를 시작합니다.
     */
    val core: List<ModelFile> = listOf(asr, tokens, vad)

    /** 있어도 되고 없어도 되는 모델(화자 구분). 회의를 막지 않고 뒤에서 받습니다. */
    val optional: List<ModelFile> = listOf(speaker)

    val downloadTotalBytes: Long = all.filter { it.downloadable }.sumOf { it.expectedBytes }

    fun byId(id: String): ModelFile? = all.firstOrNull { it.id == id }
}

fun formatBytes(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) String.format(java.util.Locale.KOREA, "%.0fMB", mb)
    else String.format(java.util.Locale.KOREA, "%.0fKB", bytes / 1024.0)
}
