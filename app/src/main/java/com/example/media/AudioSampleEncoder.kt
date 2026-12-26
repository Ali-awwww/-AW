package com.example.media

import android.content.Context
import android.net.Uri
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Maximum number of mono 16kHz samples sent to Gemini per audio clip (6 seconds ≈ 192 KB WAV).
 */
internal const val AI_MAX_SAMPLE_COUNT = VOICE_SAMPLE_RATE * 6

/**
 * Extracts one compact mono 16kHz WAV sample from the middle of a local audio file
 * by reusing [AudioWindowDecoder]. Returns null for remote streams or unsupported formats
 * so classification can transparently fall back to metadata for that item.
 */
class AudioSampleEncoder(context: Context) {
    private val decoder = AudioWindowDecoder(context)

    fun extractCompactWavSample(item: MediaItemData): ByteArray? {
        val rawUri = item.mediaUri.trim()
        if (rawUri.isBlank()) return null
        val scheme = runCatching { Uri.parse(rawUri).scheme?.lowercase() }.getOrNull()
        if (scheme == "http" || scheme == "https") return null

        val durationMs = if (item.durationMs > 0L) {
            item.durationMs
        } else {
            decoder.probeDurationMs(rawUri) ?: return null
        }
        val windows = planVoiceWindows(durationMs)
        if (windows.isEmpty()) return null
        // Pick the middle window to avoid intros/outros.
        val centerWindow = windows[windows.size / 2]
        return when (val result = decoder.decodeWindow(rawUri, centerWindow)) {
            is AudioWindowDecoder.Result.Success -> {
                val samples = result.samples16k
                if (samples.size < VOICE_SAMPLE_RATE / 2) return null
                val capped = if (samples.size > AI_MAX_SAMPLE_COUNT) {
                    samples.copyOfRange(0, AI_MAX_SAMPLE_COUNT)
                } else {
                    samples
                }
                encodePcm16Wav(capped, VOICE_SAMPLE_RATE)
            }
            is AudioWindowDecoder.Result.Failure -> null
        }
    }
}

/**
 * Encodes normalized mono floating-point PCM samples ([-1f, 1f]) into a valid
 * uncompressed 16-bit PCM RIFF/WAVE byte array.
 */
internal fun encodePcm16Wav(
    samples: FloatArray,
    sampleRate: Int = VOICE_SAMPLE_RATE
): ByteArray {
    val sampleCount = samples.size
    val dataSize = sampleCount * 2
    val totalSize = 44 + dataSize
    val out = ByteArray(totalSize)

    fun putAscii(offset: Int, value: String) {
        for (i in value.indices) {
            out[offset + i] = value[i].code.toByte()
        }
    }

    fun putIntLE(offset: Int, value: Int) {
        out[offset] = (value and 0xFF).toByte()
        out[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        out[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        out[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    fun putShortLE(offset: Int, value: Int) {
        out[offset] = (value and 0xFF).toByte()
        out[offset + 1] = ((value ushr 8) and 0xFF).toByte()
    }

    val byteRate = sampleRate * 2
    putAscii(0, "RIFF")
    putIntLE(4, 36 + dataSize)
    putAscii(8, "WAVE")
    putAscii(12, "fmt ")
    putIntLE(16, 16) // PCM chunk size
    putShortLE(20, 1) // AudioFormat = PCM
    putShortLE(22, 1) // NumChannels = 1 (mono)
    putIntLE(24, sampleRate)
    putIntLE(28, byteRate)
    putShortLE(32, 2) // BlockAlign = 2 bytes
    putShortLE(34, 16) // BitsPerSample = 16
    putAscii(36, "data")
    putIntLE(40, dataSize)

    var writePos = 44
    for (i in 0 until min(sampleCount, samples.size)) {
        val clamped = samples[i].coerceIn(-1f, 1f)
        val pcm16 = (clamped * 32767f).roundToInt().coerceIn(-32768, 32767)
        out[writePos++] = (pcm16 and 0xFF).toByte()
        out[writePos++] = ((pcm16 ushr 8) and 0xFF).toByte()
    }
    return out
}
