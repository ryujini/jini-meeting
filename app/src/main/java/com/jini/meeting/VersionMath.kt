package com.jini.meeting

/**
 * 버전 문자열 비교. GitHub Releases 의 `tag_name`(예: `v1.0.2`)과 앱의 `versionName` 을
 * 비교해 업데이트가 있는지 판단합니다. 안드로이드에 기대지 않아 단위 테스트로 확인합니다.
 */
object VersionMath {

    /** 앞의 `v`/`V`, 공백을 떼어 냅니다. 비었으면 null. */
    fun normalize(version: String?): String? {
        val trimmed = version?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val noV = if (trimmed.first() == 'v' || trimmed.first() == 'V') trimmed.drop(1) else trimmed
        return noV.trim().ifEmpty { null }
    }

    /** `1.2.3-beta+4` → [1, 2, 3]. 숫자가 하나도 없으면 null. */
    fun numbers(version: String?): List<Int>? {
        val base = normalize(version) ?: return null
        val core = base.substringBefore('-').substringBefore('+')
        val parts = core.split('.')
        if (parts.isEmpty()) return null
        val out = ArrayList<Int>(parts.size)
        for (part in parts) {
            val digits = part.takeWhile { it.isDigit() }
            if (digits.isEmpty()) {
                if (out.isEmpty()) return null else break
            }
            out.add(digits.toIntOrNull() ?: return null)
        }
        return out.ifEmpty { null }
    }

    /** 사전 출시 표시(`-beta`, `-rc1`)가 붙었는지. */
    fun isPreRelease(version: String?): Boolean {
        val base = normalize(version) ?: return false
        return base.contains('-')
    }

    /**
     * [latest] 가 [current] 보다 새 버전이면 true.
     * 숫자 부분을 자리수대로 비교하고(1.10.0 > 1.9.9), 숫자가 같으면 정식판이 사전판보다 높습니다.
     */
    fun isNewer(latest: String?, current: String?): Boolean {
        val a = numbers(latest) ?: return false
        val b = numbers(current) ?: return false
        val size = maxOf(a.size, b.size)
        for (i in 0 until size) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        val latestPre = isPreRelease(latest)
        val currentPre = isPreRelease(current)
        return currentPre && !latestPre
    }
}
