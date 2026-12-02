package com.jini.meeting

import java.io.File
import java.io.RandomAccessFile

/**
 * 16kHz · 모노 · 16bit PCM 을 WAV 파일로 씁니다.
 *
 * 마이크에서 읽은 소리를 그대로 받아 계속 덧붙이고, 5초마다 그리고 닫을 때 WAV 헤더의 길이를
 * 실제 데이터 크기로 고쳐 씁니다. 그래서 회의 도중 앱이 꺼져도 그때까지의 녹음은 재생됩니다.
 */
class WavRecorder(
    private val file: File,
    private val sampleRate: Int = MeetingEngine.SAMPLE_RATE,
    private val channels: Int = 1,
    private val bitsPerSample: Int = 16
) {

    private var out: RandomAccessFile? = null
    private var dataBytes: Long = 0L
    private var lastHeaderDataBytes: Long = -1L
    private var failed = false

    /** 헤더를 먼저 써 두고 녹음을 시작합니다. 열지 못하면 false. */
    @Synchronized
    fun open(): Boolean {
        if (out != null) return true
        return try {
            file.parentFile?.takeIf { !it.isDirectory }?.mkdirs()
            // 남아 있던 예전 파일을 지우고 새로 씁니다(이어쓰기 금지).
            if (file.exists()) file.delete()
            val raf = RandomAccessFile(file, "rw")
            raf.setLength(0)
            raf.seek(0)
            raf.write(WavHeader.build(0L, sampleRate, channels, bitsPerSample))
            out = raf
            dataBytes = 0L
            lastHeaderDataBytes = 0L
            failed = false
            true
        } catch (e: Exception) {
            failed = true
            out = null
            false
        }
    }

    /**
     * 마이크에서 읽은 소리 [count] 개를 파일에 덧붙입니다.
     * 회의 중에는 초당 32KB 정도만 쓰므로 부담이 없습니다.
     */
    @Synchronized
    fun write(samples: ShortArray, count: Int) {
        val raf = out ?: return
        if (count <= 0) return
        val safeCount = count.coerceAtMost(samples.size)
        val bytes = ByteArray(safeCount * 2)
        for (i in 0 until safeCount) {
            val value = samples[i].toInt()
            bytes[i * 2] = (value and 0xFF).toByte()
            bytes[i * 2 + 1] = ((value shr 8) and 0xFF).toByte()
        }
        try {
            raf.seek(WavHeader.HEADER_BYTES + dataBytes)
            raf.write(bytes)
            dataBytes += bytes.size
            // 5초마다 헤더를 고쳐 둡니다(갑자기 꺼져도 그때까지는 재생되도록).
            val step = sampleRate.toLong() * 2L * channels * bitsPerSample / 16L * 5L
            if (lastHeaderDataBytes < 0L || dataBytes - lastHeaderDataBytes >= step) {
                patchHeader(raf)
            }
        } catch (e: Exception) {
            failed = true
            out = null
            runCatching { raf.close() }
        }
    }

    /** 지금까지 쓴 녹음 길이(밀리초). */
    @Synchronized
    fun durationMs(): Long = WavHeader.durationMs(dataBytes, sampleRate, channels, bitsPerSample)

    @Synchronized
    fun writtenBytes(): Long = dataBytes

    /** 헤더를 실제 크기로 고치고 파일을 닫습니다. @return 쓴 데이터 바이트 수 */
    @Synchronized
    fun close(): Long {
        val raf = out
        out = null
        if (raf == null) return dataBytes
        return try {
            patchHeader(raf)
            raf.close()
            dataBytes
        } catch (e: Exception) {
            failed = true
            runCatching { raf.close() }
            dataBytes
        }
    }

    private fun patchHeader(raf: RandomAccessFile) {
        raf.seek(0)
        raf.write(WavHeader.build(dataBytes, sampleRate, channels, bitsPerSample))
        // 다음 소리는 헤더 바로 뒤(지금까지 쓴 데이터 끝)에 이어 씁니다.
        raf.seek(WavHeader.HEADER_BYTES + dataBytes)
        lastHeaderDataBytes = dataBytes
    }
}

/** WAV(RIFF) 헤더를 만들고 읽습니다. 안드로이드에 기대지 않아 단위 테스트로 확인합니다. */
object WavHeader {

    const val HEADER_BYTES = 44

    fun build(dataBytes: Long, sampleRate: Int, channels: Int = 1, bitsPerSample: Int = 16): ByteArray {
        val safeData = dataBytes.coerceAtLeast(0L)
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val header = ByteArray(HEADER_BYTES)
        var at = 0
        fun ascii(text: String) {
            for (ch in text.toByteArray(Charsets.US_ASCII)) header[at++] = ch
        }
        fun le32(value: Long) {
            val v = value.coerceAtLeast(0L)
            header[at++] = ((v and 0xFF)).toByte()
            header[at++] = ((v shr 8) and 0xFF).toByte()
            header[at++] = ((v shr 16) and 0xFF).toByte()
            header[at++] = ((v shr 24) and 0xFF).toByte()
        }
        fun le16(value: Int) {
            header[at++] = (value and 0xFF).toByte()
            header[at++] = ((value shr 8) and 0xFF).toByte()
        }
        ascii("RIFF")
        le32(36L + safeData)
        ascii("WAVE")
        ascii("fmt ")
        le32(16L)
        le16(1) // PCM
        le16(channels)
        le32(sampleRate.toLong())
        le32(byteRate.toLong())
        le16(blockAlign)
        le16(bitsPerSample)
        ascii("data")
        le32(safeData)
        return header
    }

    /** 데이터 바이트 수 → 밀리초. */
    fun durationMs(dataBytes: Long, sampleRate: Int, channels: Int = 1, bitsPerSample: Int = 16): Long {
        val bytesPerSecond = sampleRate.toLong() * channels * bitsPerSample / 8L
        if (bytesPerSecond <= 0L) return 0L
        return (dataBytes.coerceAtLeast(0L) * 1000L) / bytesPerSecond
    }

    /**
     * 파일 안에 실제로 들어 있는 소리 데이터 크기를 구합니다.
     * 헤더가 0으로 남아 있으면(갑자기 꺼진 경우) 파일 길이로 계산합니다.
     */
    fun dataBytesOf(file: File): Long {
        if (!file.isFile) return 0L
        val length = file.length()
        if (length <= HEADER_BYTES) return 0L
        val actual = length - HEADER_BYTES
        return try {
            RandomAccessFile(file, "r").use { raf ->
                val header = ByteArray(HEADER_BYTES)
                val read = raf.read(header)
                if (read < HEADER_BYTES) return actual
                val declared = le32(header, 40)
                if (declared in 1..actual) declared else actual
            }
        } catch (e: Exception) {
            actual
        }
    }

    private fun le32(bytes: ByteArray, offset: Int): Long {
        if (offset + 4 > bytes.size) return 0L
        return (bytes[offset].toLong() and 0xFF) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFF) shl 24)
    }
}
