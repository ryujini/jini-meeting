package com.jini.meeting

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** GitHub 최신 릴리스 한 건. */
data class UpdateRelease(
    val tag: String,
    val version: String,
    val pageUrl: String,
    val apkUrl: String?,
    val apkName: String?,
    val notes: String
)

/**
 * 새 버전 확인. GitHub 공개 저장소의 최신 릴리스
 * (`api.github.com/repos/ryujini/jini-meeting/releases/latest`)를 읽어 지금 앱 버전과 비교합니다.
 * 토큰이 필요 없고, 실패해도 앱 사용에는 지장이 없습니다.
 */
class UpdateChecker(
    private val owner: String,
    private val repo: String,
    private val userAgent: String
) {

    data class Result(val release: UpdateRelease?, val error: String?)

    suspend fun fetch(): Result = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            val url = URL("https://api.github.com/repos/$owner/$repo/releases/latest")
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", userAgent)
            }
            val code = conn.responseCode
            if (code == 404) {
                return@withContext Result(null, "아직 GitHub 에 올린 릴리스가 없습니다.")
            }
            if (code != 200) {
                return@withContext Result(null, "GitHub 에서 답을 받지 못했습니다(오류 $code).")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val release = parse(body)
                ?: return@withContext Result(null, "릴리스 내용을 읽지 못했습니다.")
            Result(release, null)
        } catch (e: Exception) {
            Log.w(TAG, "version check failed", e)
            Result(null, "인터넷 연결을 확인해 주세요. (${e.message ?: e.javaClass.simpleName})")
        } finally {
            conn?.disconnect()
        }
    }

    private fun parse(raw: String): UpdateRelease? {
        return try {
            val json = JSONObject(raw)
            val tag = json.optString("tag_name")
            if (tag.isBlank()) return null
            var apkUrl: String? = null
            var apkName: String? = null
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (index in 0 until assets.length()) {
                    val item = assets.optJSONObject(index) ?: continue
                    val name = item.optString("name")
                    if (!name.endsWith(".apk", ignoreCase = true)) continue
                    val assetUrl = item.optString("browser_download_url")
                    if (apkUrl == null) {
                        apkUrl = assetUrl
                        apkName = name
                    }
                    if (name.startsWith("jini-meeting")) {
                        apkUrl = assetUrl
                        apkName = name
                        break
                    }
                }
            }
            UpdateRelease(
                tag = tag,
                version = VersionMath.normalize(tag) ?: tag,
                pageUrl = json.optString("html_url"),
                apkUrl = apkUrl,
                apkName = apkName,
                notes = json.optString("body")
            )
        } catch (e: Exception) {
            Log.w(TAG, "release parse failed", e)
            null
        }
    }

    companion object {
        private const val TAG = "UpdateChecker"
    }
}

/** 새 버전 확인·미리 받기 한 번의 상태. 포그라운드 서비스가 채우고 화면이 지켜봅니다. */
data class AppUpdateState(
    val checking: Boolean = false,
    val downloading: Boolean = false,
    /** 알림·화면에 보여 줄 한 줄(예: `새 버전 내려받는 중 42% (3MB / 8MB)`). */
    val label: String = "",
    val percent: Float? = null,
    /** 확인해 찾은 최신 버전. */
    val version: String? = null,
    val releaseUrl: String = "",
    /** 다 받아서 기다림 없이 바로 설치할 수 있는 버전. */
    val readyVersion: String? = null,
    /** 확인해 보니 지금이 최신일 때. */
    val upToDate: Boolean = false,
    val error: String? = null,
    /** 끝난 뒤 화면에 한 번 보여 줄 안내. */
    val message: String? = null
)

/**
 * 새 버전 미리 받기 진행 상황을 화면과 나눠 보는 곳.
 * 서비스와 화면이 같은 앱 프로세스 안에서 도므로, 이 객체 하나로 진행률과 결과를 나눠 봅니다.
 */
object AppUpdateBus {

    private val _state = MutableStateFlow(AppUpdateState())
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    @Synchronized
    fun start() {
        _state.value = AppUpdateState(checking = true, label = "새 버전 확인 중…")
    }

    @Synchronized
    fun found(release: UpdateRelease) {
        _state.value = AppUpdateState(
            version = release.version,
            releaseUrl = release.pageUrl,
            downloading = true,
            label = "새 버전 준비 중…"
        )
    }

    @Synchronized
    fun progress(text: ProgressText) {
        val current = _state.value
        _state.value = current.copy(
            checking = false,
            downloading = true,
            label = text.label,
            percent = text.percent
        )
    }

    /** 확인했더니 이미 최신일 때. */
    @Synchronized
    fun latest() {
        _state.value = AppUpdateState(upToDate = true, label = "최신 버전입니다")
    }

    /** '나중에'를 눌러 둔 버전이라 조용히 넘어갈 때. */
    @Synchronized
    fun idle() {
        _state.value = AppUpdateState()
    }

    @Synchronized
    fun fail(message: String) {
        _state.value = AppUpdateState(error = message, message = message)
    }

    /** 하지 않고 넘어갔다는 안내만 남길 때(예: '외부 인터넷 연결' 꺼짐). 오류로 보이지 않습니다. */
    @Synchronized
    fun notice(message: String) {
        _state.value = AppUpdateState(message = message, label = message)
    }

    @Synchronized
    fun ready(version: String, message: String) {
        _state.value = AppUpdateState(readyVersion = version, version = version, message = message)
    }

    /** 안내를 화면이 읽어 갔으면 지웁니다(같은 안내가 다시 뜨지 않게). */
    @Synchronized
    fun consumeMessage() {
        if (_state.value.message != null) {
            _state.value = _state.value.copy(message = null)
        }
    }

    /** 확인·내려받기가 도는 중인지(중복 시작을 막을 때). */
    fun isRunning(): Boolean {
        val current = _state.value
        return current.checking || current.downloading
    }
}

/**
 * 새 버전 APK 를 앱 전용 폴더(`cacheDir/updates/`)에 받아 두고 설치 화면을 여는 일.
 *
 * 안드로이드 `DownloadManager` 를 쓰지 않습니다(내 파일 앱을 거치지 않고 바로 설치).
 * `FileProvider` 로 안전한 주소를 만들어 설치 화면에 넘깁니다.
 */
object UpdateManager {

    private const val PREFS = "jini_meeting_update"
    private const val KEY_DEFERRED = "deferred_version"
    private const val KEY_READY = "ready_version"
    private const val DIR = "updates"

    fun apkName(version: String): String = "jini-meeting-v$version.apk"

    fun updatesDir(context: Context): File = File(context.cacheDir, DIR).apply { mkdirs() }

    /** 이 버전 APK 가 받아질 자리. */
    fun apkFile(context: Context, version: String): File = File(updatesDir(context), apkName(version))

    /** 이미 다 받아 둔 APK(파일이 있고 비어 있지 않을 때만). */
    fun downloadedFile(context: Context, version: String): File? {
        val file = apkFile(context, version)
        return if (file.isFile && file.length() > 0L) file else null
    }

    /** 다 받은 버전을 기억하고, 예전 버전 APK 는 지워 저장 공간을 아낍니다. */
    fun rememberReady(context: Context, version: String) {
        prefs(context).edit().putString(KEY_READY, version).apply()
        runCatching {
            updatesDir(context).listFiles()?.forEach { file ->
                if (file.name != apkName(version) && file.name.endsWith(".apk")) file.delete()
            }
        }
    }

    /** 지금 바로 설치할 수 있는 새 버전(기록과 파일이 모두 있을 때만). */
    fun readyVersion(context: Context): String? {
        val version = prefs(context).getString(KEY_READY, "").orEmpty()
        if (version.isBlank()) return null
        return if (downloadedFile(context, version) != null) version else null
    }

    fun forgetReady(context: Context) {
        prefs(context).edit().remove(KEY_READY).apply()
    }

    /** '나중에'를 누른 버전은 그 버전을 다시 묻지 않습니다(더 새 버전이 나오면 다시 물어봅니다). */
    fun defer(context: Context, version: String) {
        prefs(context).edit().putString(KEY_DEFERRED, version).apply()
    }

    fun isDeferred(context: Context, version: String): Boolean =
        version.isNotBlank() &&
            prefs(context).getString(KEY_DEFERRED, "").orEmpty() == version

    /** 받아 둔 APK 의 설치 화면을 여는 인텐트. */
    fun installIntent(context: Context, file: File): Intent {
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /** 이 앱이 APK 를 설치하도록 허용되어 있는지(안드로이드 8부터는 사용자가 허용해야 합니다). */
    fun canInstall(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        return context.packageManager.canRequestPackageInstalls()
    }

    /** '알 수 없는 앱 설치' 허용 화면. */
    fun unknownSourcesIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    /** 설치 화면 열기. 열지 못하면 false. */
    fun install(context: Context, file: File): Boolean = try {
        context.startActivity(installIntent(context, file))
        true
    } catch (e: Exception) {
        Log.w("UpdateManager", "install intent failed", e)
        false
    }

    fun openUnknownSources(context: Context): Boolean = try {
        context.startActivity(unknownSourcesIntent(context))
        true
    } catch (e: Exception) {
        false
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
