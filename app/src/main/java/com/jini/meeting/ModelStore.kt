package com.jini.meeting

import android.content.Context
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * 온디바이스 모델 파일을 앱 내부 저장소에 준비합니다.
 *
 * - VAD 는 APK 안(assets)에서 복사
 * - 음성 인식·토큰표는 Hugging Face 공식 배포본
 * - 화자 임베딩은 sherpa-onnx GitHub 릴리스
 *
 * 이어받기(Range), 최대 3회 재시도, 진행률 보고를 지원합니다.
 */
class ModelStore(private val context: Context) {

    private val dir: File get() = File(context.filesDir, "models")

    fun pathOf(file: ModelFile): File = File(dir, file.fileName)

    fun isReady(file: ModelFile): Boolean {
        val target = pathOf(file)
        if (!target.isFile) return false
        return target.length() >= expectedThreshold(file)
    }

    /** 세션을 시작할 수 있는지 (모든 모델이 준비됨). */
    fun isReady(): Boolean = Models.all.all { isReady(it) }

    /**
     * 회의를 시작할 수 있는지 (핵심 모델만 준비됨). 화자 구분 모델은 없어도 회의는 시작합니다.
     */
    fun isCoreReady(): Boolean = Models.core.all { isReady(it) }

    /** 아직 받아야 하는 핵심 모델들. */
    fun coreMissing(): List<ModelFile> = Models.core.filter { !isReady(it) }

    /** 아직 받아야 하는 모델들. */
    fun missing(): List<ModelFile> = Models.all.filter { !isReady(it) }

    fun delete(file: ModelFile): Boolean = pathOf(file).delete()

    fun bytesOnDisk(file: ModelFile): Long = pathOf(file).let { if (it.isFile) it.length() else 0L }

    /**
     * 부족한 모델을 차례로 준비합니다.
     * @param onProgress (percent 0..100, 현재 파일 이름). 완료하면 100.
     */
    suspend fun ensureAll(onProgress: (Int, String) -> Unit = { _, _ -> }): Boolean =
        ensureFiles(Models.all) { done, total, title ->
            val overall = ((done * 100) / total.coerceAtLeast(1L)).toInt().coerceIn(0, 100)
            onProgress(overall, title)
        }

    /**
     * 주어진 모델들만 차례로 준비합니다(이미 유효하게 받아 둔 파일은 다시 받지 않습니다).
     *
     * @param files 준비할 모델 목록(핵심 모델만, 화자 구분만 등)
     * @param onProgress (받은 바이트, 전체 바이트, 현재 파일 이름)
     */
    suspend fun ensureFiles(
        files: List<ModelFile>,
        onProgress: (Long, Long, String) -> Unit = { _, _, _ -> }
    ): Boolean = withContext(Dispatchers.IO) {
        if (!dir.isDirectory && !dir.mkdirs()) {
            Log.e(TAG, "cannot create ${dir.absolutePath}")
            return@withContext false
        }
        val todo = files.filter { !isReady(it) }
        if (todo.isEmpty()) return@withContext true
        val totalBytes = todo.sumOf { it.expectedBytes }.coerceAtLeast(1L)
        var doneBytes = 0L
        for (file in todo) {
            val ok = ensure(file) { pct ->
                val part = file.expectedBytes * pct / 100
                onProgress(doneBytes + part, totalBytes, file.title)
            }
            if (!ok) {
                Log.e(TAG, "prepare failed: ${file.id}")
                return@withContext false
            }
            doneBytes += file.expectedBytes
            onProgress(doneBytes, totalBytes, file.title)
        }
        true
    }

    suspend fun ensure(file: ModelFile, onProgress: (Int) -> Unit = {}): Boolean =
        withContext(Dispatchers.IO) {
            if (!dir.isDirectory && !dir.mkdirs()) return@withContext false
            val target = pathOf(file)

            if (file.assetName != null) {
                if (target.isFile && target.length() >= expectedThreshold(file)) return@withContext true
                return@withContext copyAsset(file.assetName, target)
            }

            if (target.isFile && target.length() >= file.expectedBytes - 4096) return@withContext true

            val url = file.url ?: return@withContext false
            // 설정의 '외부 인터넷 연결'을 꺼 두었으면 내려받지 않습니다(폰에 있는 모델만 씀).
            if (!InternetGate.isAllowed(context)) {
                Log.w(TAG, "external network blocked by settings: ${file.id}")
                return@withContext false
            }
            repeat(3) { attempt ->
                if (fetch(url, target, file.expectedBytes, onProgress)) return@withContext true
                Log.w(TAG, "download attempt ${attempt + 1} failed for ${file.id}")
                delay(1200L * (attempt + 1))
            }
            false
        }

    private fun expectedThreshold(file: ModelFile): Long =
        if (file.expectedBytes > 4096) file.expectedBytes - 4096 else 1

    private fun copyAsset(name: String, target: File): Boolean = try {
        context.assets.open(name).use { input ->
            FileOutputStream(target).use { out -> input.copyTo(out, 64 * 1024) }
        }
        target.isFile && target.length() > 1024
    } catch (e: Exception) {
        Log.e(TAG, "asset copy failed: $name", e)
        false
    }

    private fun fetch(
        url: String,
        target: File,
        expectedBytes: Long,
        onProgress: (Int) -> Unit
    ): Boolean {
        var have = if (target.isFile) target.length() else 0L
        if (expectedBytes > 0 && have == expectedBytes) return true
        if (have > expectedBytes) {
            target.delete()
            have = 0
        }

        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "JiniMeeting/1.0")
                if (have > 0) setRequestProperty("Range", "bytes=$have-")
            }
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_OK) {
                have = 0
            } else if (code != HttpURLConnection.HTTP_PARTIAL) {
                Log.e(TAG, "http $code for $url")
                return false
            }

            val total = if (expectedBytes > 0) expectedBytes else conn.contentLengthLong + have
            conn.inputStream.use { input ->
                FileOutputStream(target, have > 0).use { out ->
                    val buf = ByteArray(256 * 1024)
                    var copied = have
                    var lastPct = -1
                    while (true) {
                        val read = input.read(buf)
                        if (read < 0) break
                        out.write(buf, 0, read)
                        copied += read
                        if (total > 0) {
                            val pct = ((copied * 100) / total).toInt().coerceIn(0, 100)
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct)
                            }
                        }
                    }
                    out.flush()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "download error for $url", e)
            return false
        } finally {
            conn?.disconnect()
        }

        val size = target.length()
        if (expectedBytes > 0 && size < expectedBytes) {
            Log.e(TAG, "incomplete download $size / $expectedBytes for $url")
            return false
        }
        return true
    }

    companion object {
        private const val TAG = "ModelStore"
    }
}
