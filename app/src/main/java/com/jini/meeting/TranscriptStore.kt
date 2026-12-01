package com.jini.meeting

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 회의 자막 한 줄. 왼쪽(원문)과 오른쪽(번역)이 같은 줄에 나란히 놓입니다. */
data class TranscriptLine(
    val id: Long,
    val speaker: String,
    val original: String,
    val sourceLang: String,
    val translations: Map<String, String> = emptyMap(),
    val partial: Boolean = false,
    val durationMs: Int = 0,
    val at: Long = 0L
) {
    fun translation(target: String): String = translations[target].orEmpty()

    /** 이 줄이 이미 번역을 갖고 있는지 (언어를 바꿀 때 다시 번역할지 판단). */
    fun hasTranslation(target: String): Boolean = translations[target]?.isNotBlank() == true
}

/**
 * 자막 목록과 번역문을 보관합니다. 화면과 복사/저장이 모두 이 한 곳을 봅니다.
 *
 * 진행 중인 발화(partial)는 마지막 한 줄로만 유지되다가, 발화가 끝나면(final) 같은 자리에서
 * 확정 줄로 바뀝니다. 그래서 화면에 같은 말이 두 번 찍히지 않습니다.
 */
class TranscriptStore(private val clock: () -> Long = System::currentTimeMillis) {

    private val items = ArrayList<TranscriptLine>()
    private var seq = 0L
    private var partialId: Long? = null

    fun lines(): List<TranscriptLine> = items.toList()

    fun isEmpty(): Boolean = items.isEmpty()

    fun currentPartial(): TranscriptLine? =
        partialId?.let { id -> items.firstOrNull { it.id == id } }

    /** 듣는 중인 발화의 글자를 계속 갱신합니다. */
    fun upsertPartial(
        speaker: String,
        original: String,
        sourceLang: String,
        targetLang: String,
        translation: String = ""
    ): TranscriptLine {
        val now = clock()
        val existingId = partialId
        val existingIndex = existingId?.let { id -> items.indexOfFirst { it.id == id } } ?: -1

        if (existingIndex >= 0) {
            val before = items[existingIndex]
            val textChanged = before.original != original
            val updated = before.copy(
                speaker = speaker,
                original = original,
                sourceLang = sourceLang,
                translations = when {
                    translation.isBlank() -> if (textChanged) emptyMap() else before.translations
                    else -> before.translations + (targetLang to translation)
                },
                partial = true
            )
            items[existingIndex] = updated
            return updated
        }

        val line = TranscriptLine(
            id = ++seq,
            speaker = speaker,
            original = original,
            sourceLang = sourceLang,
            translations = if (translation.isBlank()) emptyMap() else mapOf(targetLang to translation),
            partial = true,
            at = now
        )
        items.add(line)
        partialId = line.id
        return line
    }

    /** 발화가 끝났을 때 확정 줄로 바꿉니다. 진행 중이던 줄이 있으면 그 자리에서 교체합니다. */
    fun addFinal(
        speaker: String,
        original: String,
        sourceLang: String,
        translation: String,
        targetLang: String,
        durationMs: Int
    ): TranscriptLine {
        val now = clock()
        val existingId = partialId
        val existingIndex = existingId?.let { id -> items.indexOfFirst { it.id == id } } ?: -1
        val translations = if (translation.isBlank()) emptyMap() else mapOf(targetLang to translation)

        if (existingIndex >= 0) {
            val before = items[existingIndex]
            val fin = before.copy(
                speaker = speaker,
                original = original,
                sourceLang = sourceLang,
                translations = translations,
                partial = false,
                durationMs = durationMs,
                at = if (before.at == 0L) now else before.at
            )
            items[existingIndex] = fin
            partialId = null
            return fin
        }

        val line = TranscriptLine(
            id = ++seq,
            speaker = speaker,
            original = original,
            sourceLang = sourceLang,
            translations = translations,
            partial = false,
            durationMs = durationMs,
            at = now
        )
        items.add(line)
        return line
    }

    fun setTranslation(id: Long, lang: String, text: String): TranscriptLine? {
        val index = items.indexOfFirst { it.id == id }
        if (index < 0) return null
        val updated = items[index].copy(translations = items[index].translations + (lang to text))
        items[index] = updated
        if (partialId == id && updated.partial == false) partialId = null
        return updated
    }

    fun remove(id: Long) {
        items.removeAll { it.id == id }
        if (partialId == id) partialId = null
    }

    fun clear() {
        items.clear()
        partialId = null
    }

    /** 복사·저장에 쓰는 글. 번역이 없으면 원문만 적습니다. */
    fun plainText(target: String): String {
        val sb = StringBuilder()
        val date = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREA)
        val time = SimpleDateFormat("HH:mm:ss", Locale.KOREA)
        sb.append("회의록 · ").append(date.format(Date(clock()))).append('\n').append('\n')
        for (line in items) {
            val stamp = if (line.at > 0) time.format(Date(line.at)) else "--:--:--"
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
}
