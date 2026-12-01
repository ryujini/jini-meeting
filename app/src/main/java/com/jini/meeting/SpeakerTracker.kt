package com.jini.meeting

import kotlin.math.sqrt

/**
 * 회의 중 화자(A, B, C …)를 실시간으로 붙이는 계산만 담당합니다. 안드로이드에 기대지 않는
 * 순수 코틀린이라 단위 테스트로 규칙을 그대로 확인할 수 있습니다.
 *
 * 방식: 발화 하나에서 뽑은 화자 임베딩(3D-Speaker, 192차원)을 길이 1로 정규화한 뒤,
 * 이미 알고 있는 화자별 중심 벡터와 코사인 유사도를 비교합니다.
 *  - 유사도가 [joinThreshold] 이상 → 같은 사람. 중심 벡터를 조금씩 갱신.
 *  - 애매한 구간([newSpeakerThreshold] ~ [joinThreshold]) → 가장 가까운 사람으로 붙임.
 *  - 확실히 다르고(유사도 < [newSpeakerThreshold]) 발화가 충분히 길면 → 새 화자.
 *  - 화자는 최대 [maxSpeakers] 명까지 (A~F).
 */
class SpeakerTracker(
    private val joinThreshold: Float = 0.62f,
    private val newSpeakerThreshold: Float = 0.45f,
    private val maxSpeakers: Int = 6,
    private val minMsForNewSpeaker: Int = 700,
    private val learningRate: Float = 0.25f
) {

    private val centroids = ArrayList<FloatArray>()
    private var lastIndex = -1

    val speakerCount: Int get() = centroids.size

    /** 지금까지 붙인 마지막 화자 라벨. 아직 없으면 "?". */
    fun lastLabel(): String = label(lastIndex)

    /**
     * 임베딩 하나를 보고 화자 라벨을 정합니다.
     *
     * @param embedding 길이 1로 정규화하지 않아도 됩니다. null 이면 화자를 새로 만들지 않고
     *                  직전 화자를 그대로 씁니다(짧은 발화에서 생기는 오분리를 막기 위함).
     */
    fun assign(embedding: FloatArray?, durationMs: Int): String {
        if (embedding == null || embedding.isEmpty()) return lastLabel()
        val unit = normalize(embedding) ?: return lastLabel()

        if (centroids.isEmpty()) {
            centroids.add(unit.copyOf())
            lastIndex = 0
            return label(0)
        }

        var best = -1
        var bestSim = -2f
        for (i in centroids.indices) {
            val sim = dot(centroids[i], unit)
            if (sim > bestSim) {
                bestSim = sim
                best = i
            }
        }

        if (bestSim >= joinThreshold) {
            learn(best, unit)
            lastIndex = best
            return label(best)
        }

        if (bestSim >= newSpeakerThreshold) {
            // 애매하면(같은 사람일 가능성이 더 큼) 가까운 쪽으로 붙입니다.
            learn(best, unit)
            lastIndex = best
            return label(best)
        }

        val canAdd = centroids.size < maxSpeakers && durationMs >= minMsForNewSpeaker
        if (canAdd) {
            centroids.add(unit.copyOf())
            lastIndex = centroids.size - 1
            return label(lastIndex)
        }

        learn(best, unit)
        lastIndex = best
        return label(best)
    }

    fun reset() {
        centroids.clear()
        lastIndex = -1
    }

    private fun learn(index: Int, unit: FloatArray) {
        val current = centroids[index]
        if (current.size != unit.size) return
        val blended = FloatArray(current.size)
        for (i in current.indices) {
            blended[i] = current[i] * (1f - learningRate) + unit[i] * learningRate
        }
        centroids[index] = normalize(blended) ?: current
    }

    private fun label(index: Int): String =
        if (index < 0 || index > 25) "?" else ('A' + index).toString()

    private fun dot(a: FloatArray, b: FloatArray): Float {
        val n = minOf(a.size, b.size)
        var sum = 0f
        for (i in 0 until n) sum += a[i] * b[i]
        return sum
    }

    private fun normalize(v: FloatArray): FloatArray? {
        var sum = 0.0
        for (x in v) sum += x.toDouble() * x
        if (sum <= 1e-9) return null
        val norm = sqrt(sum).toFloat()
        val out = FloatArray(v.size)
        for (i in v.indices) out[i] = v[i] / norm
        return out
    }
}
