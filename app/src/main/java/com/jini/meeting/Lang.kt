package com.jini.meeting

/**
 * 지원 언어와 코드 변환.
 *
 * SenseVoice 는 발화마다 언어를 스스로 판별해 `zh` / `en` / `ja` / `ko` / `yue` / `nospeech` 같은
 * 값을 돌려줍니다. ML Kit 번역기는 `ko` / `ja` / `en` / `zh` 만 쓰므로 여기서 맞춰 줍니다.
 */
object Lang {

    const val KOREAN = "ko"
    const val JAPANESE = "ja"
    const val ENGLISH = "en"
    const val CHINESE = "zh"

    /**
     * 번역 기능(일본어·영어·중국어 선택 UI)은 사용자 요청으로 잠시 주석 처리해 두었습니다.
     * 지금은 **한국어 전용**으로 원문만 받아씁니다. 다시 켈 때는 이 값을 true 로 바꾸고
     * MeetingScreen 의 번역 칸·언어 버튼 주석을 풀면 됩니다.
     */
    const val TRANSLATION_ENABLED = false

    /** 번역 대상으로 고를 수 있는 언어 (버튼 순서 그대로). 지금은 화면에 쓰지 않습니다. */
    val targets: List<String> = listOf(KOREAN, JAPANESE, ENGLISH, CHINESE)

    fun label(code: String): String = when (code) {
        KOREAN -> "한국어"
        JAPANESE -> "일본어"
        ENGLISH -> "영어"
        CHINESE -> "중국어"
        else -> "원문"
    }

    /** 두 글자 코드만 남기고 소문자로 맞춥니다. 알 수 없으면 빈 문자열. */
    fun fromSenseVoice(raw: String?): String {
        val code = raw?.trim()?.lowercase().orEmpty()
        return when {
            code.startsWith("ko") -> KOREAN
            code.startsWith("ja") -> JAPANESE
            code.startsWith("en") -> ENGLISH
            code.startsWith("zh") -> CHINESE
            code.startsWith("yue") -> CHINESE
            else -> ""
        }
    }

    /**
     * 발화 언어를 정합니다. 인식기가 돌려준 언어를 우선 쓰되, 값이 없거나 `nospeech` 이면
     * 글자 모양으로 추정합니다. (짧은 발화에서 인식기가 엉뚱한 언어를 쓰는 경우를 막습니다)
     */
    fun detect(senseVoiceLang: String?, text: String): String {
        val fromEngine = fromSenseVoice(senseVoiceLang)
        val byScript = byScript(text)
        if (fromEngine.isEmpty()) return byScript
        if (byScript.isNotEmpty() && fromEngine != byScript) {
            // 예: 일본어 발화를 `zh` 로 본 경우 → 가나가 있으면 일본어가 확실합니다.
            if (byScript == JAPANESE && fromEngine == CHINESE) return JAPANESE
            if (byScript == KOREAN) return KOREAN
        }
        return fromEngine
    }

    /** 글자 종류로 언어를 추정합니다. 판단이 안 되면 빈 문자열. */
    fun byScript(text: String): String {
        var hangul = 0
        var kana = 0
        var han = 0
        var latin = 0
        for (ch in text) {
            when {
                ch in '\uAC00'..'\uD7A3' || ch in '\u1100'..'\u11FF' -> hangul++
                ch in '\u3040'..'\u30FF' -> kana++
                ch in '\u4E00'..'\u9FFF' -> han++
                ch in 'a'..'z' || ch in 'A'..'Z' -> latin++
            }
        }
        return when {
            hangul > 0 -> KOREAN
            kana > 0 -> JAPANESE
            han > 0 -> CHINESE
            latin > 0 -> ENGLISH
            else -> ""
        }
    }
}
