package com.jini.meeting

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File

/**
 * 저장된 회의의 녹음 음성·자막을 내보내거나 공유합니다.
 *
 * - 음성: `다운로드/JiniMeeting/` 폴더로 내보내기(안드로이드 10+) 또는 공유 시트
 * - 자막: `.txt` 로 `다운로드/지니회의/` 에 저장
 */
object MeetingExport {

    fun audioName(record: MeetingRecord): String = "지니회의-${record.id}.wav"

    fun textName(record: MeetingRecord): String = "지니회의-${record.id}.txt"

    /** 녹음 음성을 '다운로드' 폴더로 내보냅니다. */
    fun exportAudio(context: Context, file: File, name: String): Result<String> {
        if (!file.isFile || file.length() <= 44L) {
            return Result.failure(IllegalStateException("저장된 녹음 파일이 없습니다"))
        }
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, "audio/x-wav")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/JiniMeeting")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return Result.failure(IllegalStateException("저장 위치를 만들지 못했습니다"))
                resolver.openOutputStream(uri)?.use { out ->
                    file.inputStream().use { input -> input.copyTo(out, DEFAULT_BUFFER_SIZE) }
                } ?: return Result.failure(IllegalStateException("파일을 쓰지 못했습니다"))
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                Result.success("다운로드/JiniMeeting/$name 에 저장했습니다")
            } else {
                val dir = File(
                    context.getExternalFilesDir(null) ?: context.filesDir,
                    "JiniMeeting"
                )
                if (!dir.isDirectory && !dir.mkdirs()) {
                    return Result.failure(IllegalStateException("저장 폴더를 만들지 못했습니다"))
                }
                val target = File(dir, name)
                file.inputStream().use { input ->
                    target.outputStream().use { out -> input.copyTo(out, DEFAULT_BUFFER_SIZE) }
                }
                Result.success("${target.absolutePath} 에 저장했습니다")
            }
        } catch (e: Exception) {
            Log.w(TAG, "audio export failed", e)
            Result.failure(e)
        }
    }

    /** 회의 자막을 `.txt` 로 내보냅니다. */
    fun exportText(context: Context, record: MeetingRecord): Result<String> =
        MeetingSaver.save(context, record.plainText(), textName(record))

    /** 녹음 음성을 다른 앱으로 공유합니다(카카오톡·드라이브 등). */
    fun shareAudio(context: Context, file: File, name: String): Boolean {
        if (!file.isFile) return false
        return try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "audio/x-wav"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, name)
                putExtra(Intent.EXTRA_TITLE, name)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, "녹음 공유").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            true
        } catch (e: Exception) {
            Log.w(TAG, "share failed", e)
            false
        }
    }

    private const val TAG = "MeetingExport"
}
