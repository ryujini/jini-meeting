package com.jini.meeting

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 회의 기록을 폰 안에 영구 저장합니다.
 *
 * ```
 * filesDir/meetings/20261202-083015/
 *     meeting.json   ← 제목·시작/종료 시각·자막 전체·녹음 길이
 *     audio.wav      ← 16kHz 모노 녹음
 * ```
 *
 * 앱을 껐다 켜거나 다른 앱에 갔다 와도 이 폴더의 파일은 그대로 남습니다.
 * 파일만 다루므로(안드로이드 API 없이) 단위 테스트로 확인합니다.
 */
class MeetingStore(private val root: File) {

    fun meetingsRoot(): File = root.apply { if (!isDirectory) mkdirs() }

    /** 회의 하나의 폴더. 없는 id 를 넘겨도 경로만 돌려줍니다. */
    fun dir(id: String): File = File(meetingsRoot(), sanitize(id))

    fun audioFile(id: String): File = File(dir(id), AUDIO_NAME)

    fun jsonFile(id: String): File = File(dir(id), JSON_NAME)

    /** 새 회의 id. 같은 초에 두 번 시작해도 겹치지 않게 번호를 붙입니다. */
    fun newId(now: Long = System.currentTimeMillis()): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.KOREA).format(Date(now))
        var candidate = stamp
        var suffix = 2
        while (dir(candidate).exists()) {
            candidate = "$stamp-$suffix"
            suffix++
        }
        return candidate
    }

    /** 회의 폴더를 만들고 처음 상태를 저장합니다. 실패하면 null. */
    fun create(record: MeetingRecord): File? {
        val folder = dir(record.id)
        if (!folder.isDirectory && !folder.mkdirs()) return null
        return if (save(record)) folder else null
    }

    /**
     * `meeting.json` 을 씁니다. 임시 파일에 다 쓴 뒤 바꿔치기해서,
     * 쓰는 도중에 앱이 꺼져도 예전 기록이 깨지지 않습니다.
     */
    fun save(record: MeetingRecord): Boolean {
        val folder = dir(record.id)
        if (!folder.isDirectory && !folder.mkdirs()) return false
        val target = File(folder, JSON_NAME)
        val temp = File(folder, "$JSON_NAME.tmp")
        return try {
            temp.writeText(record.toJson(), Charsets.UTF_8)
            if (target.exists() && !target.delete()) {
                // 지우지 못하면 그대로 덮어씁니다.
            }
            if (!temp.renameTo(target)) {
                target.writeText(record.toJson(), Charsets.UTF_8)
                temp.delete()
            }
            true
        } catch (e: Exception) {
            runCatching { temp.delete() }
            false
        }
    }

    fun load(id: String): MeetingRecord? {
        val file = jsonFile(id)
        if (!file.isFile) return null
        return try {
            MeetingRecord.fromJson(file.readText(Charsets.UTF_8))
        } catch (e: Exception) {
            null
        }
    }

    /** 저장된 회의 목록(최근 회의가 먼저). 깨진 기록은 건너뜁니다. */
    fun list(): List<MeetingSummary> {
        val folders = meetingsRoot().listFiles()?.filter { it.isDirectory }.orEmpty()
        return folders.mapNotNull { folder ->
            val json = File(folder, JSON_NAME)
            if (!json.isFile) return@mapNotNull null
            val record = try {
                MeetingRecord.fromJson(json.readText(Charsets.UTF_8))
            } catch (e: Exception) {
                null
            } ?: return@mapNotNull null
            // 녹음 파일이 실제로 있는지도 함께 알려 줍니다(재생 버튼을 흐리게 할 때 씁니다).
            val audio = File(folder, AUDIO_NAME)
            val bytes = WavHeader.dataBytesOf(audio)
            record.copy(
                audioDurationMs = if (record.audioDurationMs > 0L) record.audioDurationMs
                else WavHeader.durationMs(bytes, MeetingEngine.SAMPLE_RATE)
            ).summary()
        }.sortedByDescending { it.startedAt }
    }

    /** 회의 하나를 지웁니다(녹음·자막 모두). */
    fun delete(id: String): Boolean {
        val folder = dir(id)
        if (!folder.exists()) return true
        return folder.deleteRecursively()
    }

    /**
     * 앱이 회의 도중에 꺼져 `endedAt` 이 비어 있는 기록을 마무리합니다.
     * 녹음 파일 길이를 종료 시각으로 삼고, 화면에는 '중간에 끊김'으로 표시합니다.
     *
     * @param skipId 지금 진행 중인 회의 id(건드리면 안 됨)
     * @return 마무리한 회의 수
     */
    fun recoverUnfinished(skipId: String? = null): Int {
        var recovered = 0
        val folders = meetingsRoot().listFiles()?.filter { it.isDirectory }.orEmpty()
        for (folder in folders) {
            val json = File(folder, JSON_NAME)
            if (!json.isFile) continue
            val record = try {
                MeetingRecord.fromJson(json.readText(Charsets.UTF_8))
            } catch (e: Exception) {
                null
            } ?: continue
            if (record.endedAt > 0L) continue
            if (skipId != null && record.id == skipId) continue
            val audio = File(folder, AUDIO_NAME)
            val bytes = WavHeader.dataBytesOf(audio)
            val durationMs = WavHeader.durationMs(bytes, MeetingEngine.SAMPLE_RATE)
            val fixed = record.copy(
                endedAt = if (durationMs > 0L) record.startedAt + durationMs else record.startedAt,
                audioDurationMs = durationMs,
                interrupted = true
            )
            if (save(fixed)) recovered++
        }
        return recovered
    }

    companion object {
        const val JSON_NAME = "meeting.json"
        const val AUDIO_NAME = "audio.wav"

        /** 앱 저장 공간(`filesDir/meetings`). 앱을 지우기 전까지 남습니다. */
        fun forApp(context: Context): MeetingStore =
            MeetingStore(File(context.applicationContext.filesDir, "meetings"))

        /** 폴더 이름으로 쓸 수 없는 글자를 걸러 냅니다(다른 경로를 건드리지 못하게). */
        fun sanitize(id: String): String {
            val cleaned = id.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
            return if (cleaned.isBlank()) "meeting" else cleaned.take(64)
        }
    }
}
