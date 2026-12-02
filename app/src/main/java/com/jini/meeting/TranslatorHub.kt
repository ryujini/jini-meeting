package com.jini.meeting

import android.content.Context
import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import java.util.concurrent.ConcurrentHashMap

/**
 * Google ML Kit 온디바이스 번역. 언어쌍마다 번역기를 하나씩 만들어 두고 재사용합니다.
 * 첫 사용 때만 언어팩(수십 MB)을 내려받고, 그 뒤로는 인터넷 없이 폰 안에서 번역합니다.
 */
class TranslatorHub(
    private val context: Context,
    private val onStatus: (String) -> Unit = {}
) {

    private val translators = ConcurrentHashMap<String, Translator>()
    private val prepared = ConcurrentHashMap.newKeySet<String>()

    /** ML Kit 이 아는 언어 코드로 바꿉니다. 지원하지 않으면 null. */
    fun mlKitCode(lang: String): String? = when (lang) {
        Lang.KOREAN -> TranslateLanguage.KOREAN
        Lang.JAPANESE -> TranslateLanguage.JAPANESE
        Lang.ENGLISH -> TranslateLanguage.ENGLISH
        Lang.CHINESE -> TranslateLanguage.CHINESE
        else -> null
    }

    fun pairKey(source: String, target: String): String = "$source>$target"

    fun isPrepared(source: String, target: String): Boolean =
        prepared.contains(pairKey(source, target))

    /** 언어팩을 내려받아 바로 쓸 수 있게 만듭니다. 이미 준비됐으면 즉시 true. */
    fun prepare(source: String, target: String): Boolean {
        if (source == target) return true
        // '외부 인터넷 연결'을 꺼 두었으면 언어팩을 내려받지 않습니다.
        if (!InternetGate.isAllowed(context)) return false
        val key = pairKey(source, target)
        if (prepared.contains(key)) return true
        val translator = translatorFor(source, target) ?: return false
        return try {
            Tasks.await(translator.downloadModelIfNeeded(DownloadConditions.Builder().build()))
            prepared.add(key)
            true
        } catch (e: Exception) {
            Log.w(TAG, "translate model $key unavailable", e)
            false
        }
    }

    /** 번역문을 돌려줍니다. 실패하면 빈 문자열(화면에는 원문만 남습니다). */
    fun translate(source: String, target: String, text: String): String {
        val clean = text.trim()
        if (clean.isEmpty()) return ""
        if (source == target) return clean
        val translator = translatorFor(source, target) ?: return ""
        val key = pairKey(source, target)
        return try {
            if (!prepared.contains(key)) {
                // 언어팩이 없을 때만 인터넷이 필요합니다(이미 받은 팩은 오프라인으로 동작).
                if (!InternetGate.isAllowed(context)) return ""
                onStatus("번역 언어팩 준비 중 · ${Lang.label(source)}→${Lang.label(target)}")
                Tasks.await(translator.downloadModelIfNeeded(DownloadConditions.Builder().build()))
                prepared.add(key)
            }
            Tasks.await(translator.translate(clean)).trim()
        } catch (e: Exception) {
            Log.w(TAG, "translate failed $key", e)
            ""
        }
    }

    private fun translatorFor(source: String, target: String): Translator? {
        val src = mlKitCode(source) ?: return null
        val tgt = mlKitCode(target) ?: return null
        val key = pairKey(source, target)
        return translators.getOrPut(key) {
            Translation.getClient(
                TranslatorOptions.Builder()
                    .setSourceLanguage(src)
                    .setTargetLanguage(tgt)
                    .build()
            )
        }
    }

    fun close() {
        translators.values.forEach { runCatching { it.close() } }
        translators.clear()
        prepared.clear()
    }

    companion object {
        private const val TAG = "TranslatorHub"
    }
}
