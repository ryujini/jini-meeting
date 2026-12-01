package com.jini.meeting

import android.util.Log
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** 설정 화면의 "최신 버전 확인" 결과. */
data class UpdateInfo(
    val currentVersion: String,
    val latestVersion: String,
    val releaseUrl: String,
    val notes: String,
    val publishedAt: String,
    val hasUpdate: Boolean
)

/**
 * GitHub Releases API(`releases/latest`)로 새 버전이 있는지 확인합니다.
 * 저장소에 아직 릴리스가 없으면 404 가 오는데, 그때는 "아직 배포된 버전이 없다"로 안내합니다.
 */
class VersionChecker(
    private val currentVersion: String,
    private val owner: String,
    private val repo: String
) {

    suspend fun check(): Result<UpdateInfo> = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            val url = URL("https://api.github.com/repos/$owner/$repo/releases/latest")
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 15_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "JiniMeeting/$currentVersion")
            }
            val code = conn.responseCode
            if (code == 404) {
                return@withContext Result.failure(NoReleaseException())
            }
            if (code != 200) {
                return@withContext Result.failure(IllegalStateException("GitHub 응답 ${code}"))
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val tag = json.optString("tag_name")
            val html = json.optString("html_url")
            val notes = json.optString("body")
            val published = json.optString("published_at")
            Result.success(
                UpdateInfo(
                    currentVersion = currentVersion,
                    latestVersion = VersionMath.normalize(tag) ?: tag,
                    releaseUrl = html,
                    notes = notes,
                    publishedAt = published,
                    hasUpdate = VersionMath.isNewer(tag, currentVersion)
                )
            )
        } catch (e: Exception) {
            Log.w(TAG, "version check failed", e)
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }

    class NoReleaseException : Exception("아직 등록된 릴리스가 없습니다")

    companion object {
        private const val TAG = "VersionChecker"
    }
}
