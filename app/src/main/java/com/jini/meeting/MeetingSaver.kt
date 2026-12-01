package com.jini.meeting

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 회의록을 텍스트 파일로 저장합니다. 안드로이드 10 이상은 '다운로드' 폴더에 넣습니다. */
object MeetingSaver {

    fun suggestedName(): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.KOREA).format(Date())
        return "회의록-$stamp.txt"
    }

    /** @return 저장된 위치를 사람이 읽을 수 있는 문장으로 */
    fun save(context: Context, text: String, name: String = suggestedName()): Result<String> {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/지니회의")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return Result.failure(IllegalStateException("저장 위치를 만들지 못했습니다"))
                resolver.openOutputStream(uri)?.use { out ->
                    out.write(text.toByteArray(Charsets.UTF_8))
                } ?: return Result.failure(IllegalStateException("파일을 쓰지 못했습니다"))
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                Result.success("다운로드/지니회의/$name 에 저장했습니다")
            } else {
                val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "회의록")
                if (!dir.isDirectory && !dir.mkdirs()) {
                    return Result.failure(IllegalStateException("저장 폴더를 만들지 못했습니다"))
                }
                val file = File(dir, name)
                file.writeText(text, Charsets.UTF_8)
                Result.success("${file.absolutePath} 에 저장했습니다")
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
