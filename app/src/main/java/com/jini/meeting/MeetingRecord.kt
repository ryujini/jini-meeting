package com.jini.meeting

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * 회의 한 건의 영구 기록.
 *
 * 화면이 닫히거나 앱이 꺼져도 사라지지 않도록 `filesDir/meetings/<id>/meeting.json` 에 저장합니다.
 * 같은 폴더의 `audio.wav` 가 이 회의의 녹음 음성입니다.
 */
data class MeetingRecord(
    val id: String,
    val title: String,
    val startedAt: Long,
    val endedAt: Long = 0L,
    /** 녹음 파일의 실제 길이(밀리초). 녹음이 없으면 0. */
    val audioDurationMs: Long = 0L,
    /** 이 회의에서 오른쪽 번역 칸에 쓰던 언어(기록을 다시 열 때 그 언어로 보여 줍니다). */
    val targetLang: String = Lang.KOREAN,
    val lines: List<TranscriptLine> = emptyList(),
    /** 앱이 중간에 꺼져서 녹음이 끝까지 마무리되지 못한 회의. */
    val interrupted: Boolean = false
) {

    /** 회의 전체 길이. 녹음이 있으면 녹음 길이, 없으면 시작·종료 시각 차이. */
    val durationMs: Long
        get() = if (audioDurationMs > 0L) audioDurationMs
        else (endedAt - startedAt).coerceAtLeast(0L)

    val hasAudio: Boolean get() = audioDurationMs > 0L

    /** 회의 기록 목록에 보여 줄 요약. */
    fun summary(): MeetingSummary = MeetingSummary(
        id = id,
        title = title,
        startedAt = startedAt,
        endedAt = endedAt,
        lineCount = lines.count { !it.partial },
        audioDurationMs = audioDurationMs,
        interrupted = interrupted
    )

    /** 복사·텍스트 내보내기에 쓰는 글. 번역이 없으면 원문만 적습니다. */
    fun plainText(target: String = targetLang): String {
        val sb = StringBuilder()
        sb.append("회의록 · ").append(title).append('\n')
        sb.append("시작 ").append(MeetingFormat.fullTime(startedAt))
        if (endedAt > 0L) {
            sb.append(" ~ ").append(MeetingFormat.clockOfDay(endedAt))
        }
        sb.append(" · ").append(MeetingFormat.spokenDuration(durationMs))
        sb.append(" · 자막 ").append(lines.count { !it.partial }).append("줄")
        if (interrupted) sb.append(" · 중간에 끊김")
        sb.append('\n').append('\n')
        for (line in lines) {
            if (line.partial) continue
            val stamp = if (line.at > 0L) MeetingFormat.clock(line.at) else "--:--:--"
            sb.append('[').append(stamp).append("] ").append(line.speaker).append(": ")
                .append(line.original).append('\n')
            val tr = line.translation(target)
            if (tr.isNotBlank() && tr != line.original) {
                sb.append("    → ").append(tr).append('\n')
            }
            sb.append('\n')
        }
        return sb.toString().trimEnd() + "\n"
    }

    /** 파일로 저장하는 JSON. 앱을 다시 열면 이 값만으로 회의를 되살립니다. */
    fun toJson(): String {
        val root = JSONObject()
        root.put("version", FORMAT_VERSION)
        root.put("id", id)
        root.put("title", title)
        root.put("startedAt", startedAt)
        root.put("endedAt", endedAt)
        root.put("audioDurationMs", audioDurationMs)
        root.put("targetLang", targetLang)
        root.put("interrupted", interrupted)
        val array = JSONArray()
        for (line in lines) {
            array.put(
                JSONObject().apply {
                    put("id", line.id)
                    put("speaker", line.speaker)
                    put("original", line.original)
                    put("sourceLang", line.sourceLang)
                    put("partial", line.partial)
                    put("durationMs", line.durationMs)
                    put("at", line.at)
                    val translations = JSONObject()
                    for ((lang, text) in line.translations) translations.put(lang, text)
                    put("translations", translations)
                }
            )
        }
        root.put("lines", array)
        return root.toString()
    }

    companion object {
        const val FORMAT_VERSION = 1

        /** 처음 저장할 때 쓰는 제목: `회의 2026-12-02 08:30`. */
        fun titleFor(startedAt: Long): String = "회의 " + MeetingFormat.dayAndTime(startedAt)

        /** 저장된 JSON 을 읽습니다. 형식이 깨졌으면 null. */
        fun fromJson(raw: String): MeetingRecord? {
            return try {
                val root = JSONObject(raw)
                val id = root.optString("id")
                if (id.isBlank()) return null
                val startedAt = root.optLong("startedAt", 0L)
                val lines = ArrayList<TranscriptLine>()
                val array = root.optJSONArray("lines")
                if (array != null) {
                    for (index in 0 until array.length()) {
                        val item = array.optJSONObject(index) ?: continue
                        val translations = LinkedHashMap<String, String>()
                        item.optJSONObject("translations")?.let { map ->
                            for (lang in map.keys()) {
                                val text = map.optString(lang)
                                if (text.isNotBlank()) translations[lang] = text
                            }
                        }
                        lines.add(
                            TranscriptLine(
                                id = item.optLong("id", lines.size + 1L),
                                speaker = item.optString("speaker", "A"),
                                original = item.optString("original"),
                                sourceLang = item.optString("sourceLang", Lang.KOREAN),
                                translations = translations,
                                partial = item.optBoolean("partial", false),
                                durationMs = item.optInt("durationMs", 0),
                                at = item.optLong("at", 0L)
                            )
                        )
                    }
                }
                MeetingRecord(
                    id = id,
                    title = root.optString("title").ifBlank { titleFor(startedAt) },
                    startedAt = startedAt,
                    endedAt = root.optLong("endedAt", 0L),
                    audioDurationMs = root.optLong("audioDurationMs", 0L),
                    targetLang = root.optString("targetLang", Lang.KOREAN).ifBlank { Lang.KOREAN },
                    lines = lines,
                    interrupted = root.optBoolean("interrupted", false)
                )
            } catch (e: Exception) {
                null
            }
        }
    }
}

/** 회의 기록 목록의 한 줄. 자막 본문은 담지 않아 목록이 가볍습니다. */
data class MeetingSummary(
    val id: String,
    val title: String,
    val startedAt: Long,
    val endedAt: Long,
    val lineCount: Int,
    val audioDurationMs: Long,
    val interrupted: Boolean
) {
    val durationMs: Long
        get() = if (audioDurationMs > 0L) audioDurationMs
        else (endedAt - startedAt).coerceAtLeast(0L)

    val hasAudio: Boolean get() = audioDurationMs > 0L

    /** 목록 둘째 줄: `자막 24줄 · 녹음 12:34` */
    val detailLabel: String
        get() {
            val audio = if (hasAudio) "녹음 " + MeetingFormat.duration(audioDurationMs) else "녹음 없음"
            return "자막 ${lineCount}줄 · $audio"
        }
}

/** 날짜·시간·길이를 화면에 쓰는 모양으로 바꿉니다(안드로이드에 기대지 않는 순수 함수). */
object MeetingFormat {

    /** `12월 2일 (수) 08:30` */
    fun dayAndTime(at: Long): String = format("M월 d일 (E) HH:mm", at)

    /** `2026-12-02 08:30` */
    fun fullTime(at: Long): String = format("yyyy-MM-dd HH:mm", at)

    /** `08:30` */
    fun clockOfDay(at: Long): String = format("HH:mm", at)

    /** `08:30:12` (자막 한 줄의 시각) */
    fun clock(at: Long): String = format("HH:mm:ss", at)

    /** `0:07` · `12:34` · `1:02:03` */
    fun duration(ms: Long): String {
        val total = (ms.coerceAtLeast(0L) + 500L) / 1000L
        val hours = total / 3600L
        val minutes = (total % 3600L) / 60L
        val seconds = total % 60L
        return if (hours > 0L) {
            String.format(Locale.KOREA, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.KOREA, "%d:%02d", minutes, seconds)
        }
    }

    /** `12분 34초` — 문장 속에 넣을 때. */
    fun spokenDuration(ms: Long): String {
        val total = (ms.coerceAtLeast(0L) + 500L) / 1000L
        val minutes = total / 60L
        val seconds = total % 60L
        return if (minutes > 0L) "${minutes}분 ${seconds}초" else "${seconds}초"
    }

    private fun format(pattern: String, at: Long): String =
        SimpleDateFormat(pattern, Locale.KOREA).format(Date(at))
}
