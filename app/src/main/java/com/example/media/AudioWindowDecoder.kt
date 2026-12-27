package com.example.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * فكّ نوافذ صوت قصيرة من مقطع (الجولة 13، حزمة A؛
 * تصميم §4): `MediaExtractor.seekTo` لبداية النافذة ثم
 * `MediaCodec` لمسار الصوت فقط حتى نهايتها — لا فك
 * للمقطع كله، وبلا FFmpeg وبلا إنترنت. يعمل على
 * mp3/aac/opus داخل mp4/mkv/webm وogg/wav/flac/amr
 * الشائعة، ومن `content://` (MediaStore/SAF).
 *
 * صيغة لا يفكها الجهاز = فشل بسبب صادق يعرضه «غير
 * مصنّف»، وسقوط للفرز النصي — لا تخمين ولا انهيار.
 * الخرج mono ‏16kHz جاهز للنموذج ([mixToMono] +
 * [resampleMono] النقيتان في AudioWindows.kt).
 */
class AudioWindowDecoder(private val context: Context) {

    /** نتيجة فك نافذة: عيّنات mono 16kHz أو سبب صادق. */
    sealed interface Result {
        data class Success(
            val samples16k: FloatArray,
            /**
             * نسبة إطارات الخام التالفة (غير منتهية)
             * قبل الدمج وإعادة العيّنة (مهمة 768) —
             * الخرج منظَّف منها، وبوابة الطاقة تحسبها
             * قصّاً على الخام فتبقى الكثرة مقصوصة.
             */
            val rawCorruptRatio: Float = 0f
        ) : Result {
            override fun equals(other: Any?): Boolean =
                other is Success &&
                    rawCorruptRatio == other.rawCorruptRatio &&
                    samples16k.contentEquals(other.samples16k)

            override fun hashCode(): Int =
                31 * samples16k.contentHashCode() +
                    rawCorruptRatio.hashCode()
        }

        data class Failure(val reason: String) : Result
    }

    /**
     * بصمة ملف «حجم:مدة» لكشف تغيّره: الحجم من
     * OpenableColumns أو ملف محلي، والمدة من العنصر.
     * مجهول الحجم = -1 (يبقى كشف التغيّر بالمدة وحدها).
     */
    fun fileFingerprint(item: MediaItemData): String {
        val size = runCatching { querySize(Uri.parse(item.mediaUri)) }
            .getOrNull() ?: -1L
        return "$size:${item.durationMs}"
    }

    private fun querySize(uri: Uri): Long? {
        if (uri.scheme == "file") {
            val path = uri.path ?: return null
            val file = File(path)
            return if (file.isFile) file.length() else null
        }
        context.contentResolver.query(
            uri, arrayOf(OpenableColumns.SIZE), null, null, null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (index >= 0 && !cursor.isNull(index)) {
                    return cursor.getLong(index)
                }
            }
        }
        return null
    }

    /** مدة المقطع من حاويته إن لم تُعرَف في المكتبة. */
    fun probeDurationMs(mediaUri: String): Long? {
        val extractor = MediaExtractor()
        return try {
            setDataSource(extractor, Uri.parse(mediaUri))
            var durationUs = 0L
            var audioDurationUs = 0L
            for (track in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(track)
                if (format.containsKey(MediaFormat.KEY_DURATION)) {
                    val trackDuration =
                        format.getLong(MediaFormat.KEY_DURATION)
                    durationUs = maxOf(durationUs, trackDuration)
                    // الجولة 30: مدة المسار الصوتي أولاً —
                    // فيديو أطول من صوته (شاشة ختامية
                    // صامتة) كان يضع النوافذ بعد نهاية
                    // الصوت فيفشل الفك بلا سبب حقيقي.
                    val mime = format.getString(MediaFormat.KEY_MIME)
                    if (mime?.startsWith("audio/") == true) {
                        audioDurationUs =
                            maxOf(audioDurationUs, trackDuration)
                    }
                }
            }
            val chosenUs =
                if (audioDurationUs > 0) audioDurationUs else durationUs
            if (chosenUs > 0) chosenUs / 1000 else null
        } catch (_: Exception) {
            null
        } finally {
            extractor.release()
        }
    }

    private fun setDataSource(extractor: MediaExtractor, uri: Uri) {
        if (uri.scheme == "file") {
            extractor.setDataSource(uri.path ?: uri.toString())
        } else {
            extractor.setDataSource(context, uri, null)
        }
    }

    /**
     * يفك نافذة واحدة إلى mono ‏16kHz. لا يرمي: كل فشل
     * [Result.Failure] بسبب عربي صادق للعرض.
     */
    fun decodeWindow(mediaUri: String, window: VoiceWindow): Result {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            try {
                setDataSource(extractor, Uri.parse(mediaUri))
            } catch (_: Exception) {
                return Result.Failure("تعذّر الوصول إلى ملف المقطع")
            }
            var audioTrack = -1
            var audioFormat: MediaFormat? = null
            for (track in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(track)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrack = track
                    audioFormat = format
                    break
                }
            }
            if (audioTrack < 0 || audioFormat == null) {
                return Result.Failure("لا مسار صوت في المقطع")
            }
            extractor.selectTrack(audioTrack)
            val mime = audioFormat.getString(MediaFormat.KEY_MIME)
                ?: return Result.Failure("صيغة صوت لا يفكّها الجهاز")
            codec = try {
                MediaCodec.createDecoderByType(mime)
            } catch (_: Exception) {
                return Result.Failure("صيغة صوت لا يفكّها الجهاز")
            }
            try {
                codec.configure(audioFormat, null, null, 0)
                codec.start()
            } catch (_: Exception) {
                return Result.Failure("صيغة صوت لا يفكّها الجهاز")
            }

            extractor.seekTo(
                window.startMs * 1000, MediaExtractor.SEEK_TO_CLOSEST_SYNC
            )
            val endUs = window.endMs * 1000
            // سقف عيّنات النافذة + هامش إطار مزامنة
            // سابق (الجولة 30: بمعدل مصدر حتى
            // 192kHz وبحد مطلق — انظر الدالة).
            val maxFrames = voiceWindowMaxFrames(window.durationMs)
            val pcm = PcmCollector(maxFrames)
            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var sampleRate = audioFormat
                .takeIf { it.containsKey(MediaFormat.KEY_SAMPLE_RATE) }
                ?.getInteger(MediaFormat.KEY_SAMPLE_RATE) ?: VOICE_SAMPLE_RATE
            var channels = audioFormat
                .takeIf { it.containsKey(MediaFormat.KEY_CHANNEL_COUNT) }
                ?.getInteger(MediaFormat.KEY_CHANNEL_COUNT) ?: 1
            var pcmEncoding = if (audioFormat.containsKey(
                    MediaFormat.KEY_PCM_ENCODING
                )
            ) {
                audioFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else {
                android.media.AudioFormat.ENCODING_PCM_16BIT
            }
            // الجولة 31: معدل/قنوات عبثية من حاوية
            // تالفة فشل صادق لهذا المقطع، لا مرشح
            // إعادة عيّنة عملاق يسقط المسح كله.
            if (!voiceDecodeFormatUsable(sampleRate, channels)) {
                return Result.Failure("صيغة صوت لا يفكّها الجهاز")
            }

            // مهلة توقف: مفكّ عالق لا يعلّق المسح كله.
            val decodeStartedNs = System.nanoTime()
            var lastProgressNs = decodeStartedNs
            while (!outputDone) {
                val nowNs = System.nanoTime()
                if (decodeWindowStalled(
                        elapsedMs = (nowNs - decodeStartedNs) / 1_000_000,
                        sinceProgressMs =
                            (nowNs - lastProgressNs) / 1_000_000
                    )
                ) {
                    return Result.Failure(
                        "توقف فكّ صوت المقطع على هذا الجهاز"
                    )
                }
                if (!inputDone) {
                    val inputIndex = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inputIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inputIndex)
                        val sampleTimeUs = extractor.sampleTime
                        val read = if (inputBuffer == null ||
                            sampleTimeUs < 0 || sampleTimeUs > endUs
                        ) {
                            -1
                        } else {
                            extractor.readSampleData(inputBuffer, 0)
                        }
                        if (read < 0) {
                            codec.queueInputBuffer(
                                inputIndex, 0, 0, 0,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputDone = true
                            // مهلة التصريف تبدأ من نهاية
                            // التيار لا من آخر مدخل قبلها.
                            lastProgressNs = System.nanoTime()
                        } else {
                            codec.queueInputBuffer(
                                inputIndex, 0, read, sampleTimeUs, 0
                            )
                            extractor.advance()
                            lastProgressNs = System.nanoTime()
                        }
                    }
                }
                val outputIndex = codec.dequeueOutputBuffer(
                    bufferInfo, TIMEOUT_US
                )
                when {
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val format = codec.outputFormat
                        if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = format.getInteger(
                                MediaFormat.KEY_SAMPLE_RATE
                            )
                        }
                        if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = format.getInteger(
                                MediaFormat.KEY_CHANNEL_COUNT
                            )
                        }
                        if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            pcmEncoding = format.getInteger(
                                MediaFormat.KEY_PCM_ENCODING
                            )
                        }
                        if (!voiceDecodeFormatUsable(
                                sampleRate, channels
                            )
                        ) {
                            return Result.Failure(
                                "صيغة صوت لا يفكّها الجهاز"
                            )
                        }
                    }
                    outputIndex >= 0 -> {
                        lastProgressNs = System.nanoTime()
                        val outputBuffer = codec.getOutputBuffer(outputIndex)
                        if (outputBuffer != null && bufferInfo.size > 0) {
                            outputBuffer.position(bufferInfo.offset)
                            outputBuffer.limit(
                                bufferInfo.offset + bufferInfo.size
                            )
                            // قصّ ما قبل النافذة (إطار مزامنة
                            // سابق) وما بعدها بإطارات دقيقة.
                            // الجولة 30: ترميز PCM لا نعرفه
                            // (24/32-بت) فشل صادق لهذا
                            // المقطع، لا قراءته 16-بت
                            // ضجيجاً تُبصَم بصمته.
                            val bytesPerSample =
                                pcmBytesPerSample(pcmEncoding)
                                    ?: return Result.Failure(
                                        "صيغة صوت لا يفكّها الجهاز"
                                    )
                            val bytesPerFrame =
                                channels.coerceAtLeast(1) *
                                    bytesPerSample
                            val frameCount =
                                bufferInfo.size / bytesPerFrame
                            val trim = windowFrameTrim(
                                presentationUs =
                                    bufferInfo.presentationTimeUs,
                                frameCount = frameCount,
                                sampleRate = sampleRate,
                                windowStartUs = window.startMs * 1000,
                                windowEndUs = endUs
                            )
                            if (trim != null) {
                                pcm.append(
                                    outputBuffer, channels, pcmEncoding,
                                    skipFrames = trim.first,
                                    takeFrames = trim.last - trim.first + 1
                                )
                            }
                        }
                        codec.releaseOutputBuffer(outputIndex, false)
                        if (bufferInfo.flags and
                            MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        ) {
                            outputDone = true
                        }
                        if (pcm.frameCount >= maxFrames) outputDone = true
                    }
                    // الجولة 32: لا إنهاء عند أول
                    // «حاول لاحقاً» بعد نهاية التيار —
                    // تصريف الخرج يُنتظر بمهلته
                    // (انظر [decodeOutputDrained]).
                    outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER &&
                        decodeOutputDrained(
                            inputDone,
                            (System.nanoTime() - lastProgressNs) /
                                1_000_000
                        ) -> outputDone = true
                }
            }

            val interleaved = pcm.toFloatArray()
            if (interleaved.isEmpty()) {
                return Result.Failure("لا صوت قابل للفك حول منتصف المقطع")
            }
            val channelCount = channels.coerceAtLeast(1)
            // مهمة 768: نسبة التالف على الخام قبل أن
            // يستبعد mixToMono غيرَ المنتهي ويمنع
            // انتشاره في مرشح إعادة العيّنة.
            val corruptRatio = rawCorruptRatio(interleaved, channelCount)
            val mono = mixToMono(interleaved, channelCount)
            val resampled = resampleMono(mono, sampleRate)
            if (resampled.size < VOICE_SAMPLE_RATE / 2) {
                return Result.Failure("صوت أقصر من أن يُبصَم")
            }
            return Result.Success(resampled, corruptRatio)
        } catch (_: Exception) {
            return Result.Failure("تعذّر فكّ صوت المقطع على هذا الجهاز")
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extractor.release()
        }
    }

    /** مجمّع PCM متداخل بسقف إطارات — لا نمو بلا حد. */
    private class PcmCollector(private val maxFrames: Int) {
        private var buffer = FloatArray(16_384)
        private var size = 0
        var frameCount = 0
            private set

        fun append(
            source: ByteBuffer,
            channels: Int,
            pcmEncoding: Int,
            skipFrames: Int = 0,
            takeFrames: Int = Int.MAX_VALUE
        ) {
            val ordered = source.duplicate().order(ByteOrder.nativeOrder())
            val channelCount = channels.coerceAtLeast(1)
            val skipSamples = skipFrames.coerceAtLeast(0) * channelCount
            val takeSamples = takeFrames.coerceAtLeast(0)
                .toLong() * channelCount
            when (pcmEncoding) {
                android.media.AudioFormat.ENCODING_PCM_FLOAT -> {
                    val floats = ordered.asFloatBuffer()
                    if (skipSamples >= floats.remaining()) return
                    floats.position(floats.position() + skipSamples)
                    val count = minOf(
                        floats.remaining().toLong(),
                        takeSamples,
                        (maxFrames - frameCount).toLong() * channelCount
                    ).toInt()
                    if (count <= 0) return
                    ensureCapacity(size + count)
                    floats.get(buffer, size, count)
                    size += count
                    frameCount += count / channelCount
                }
                android.media.AudioFormat.ENCODING_PCM_8BIT -> {
                    if (skipSamples >= ordered.remaining()) return
                    ordered.position(ordered.position() + skipSamples)
                    val count = minOf(
                        ordered.remaining().toLong(),
                        takeSamples,
                        (maxFrames - frameCount).toLong() * channelCount
                    ).toInt()
                    if (count <= 0) return
                    ensureCapacity(size + count)
                    for (i in 0 until count) {
                        buffer[size + i] =
                            ((ordered.get().toInt() and 0xFF) - 128) / 128f
                    }
                    size += count
                    frameCount += count / channelCount
                }
                else -> { // PCM 16-bit، الافتراضي الشائع
                    val shorts = ordered.asShortBuffer()
                    if (skipSamples >= shorts.remaining()) return
                    shorts.position(shorts.position() + skipSamples)
                    val count = minOf(
                        shorts.remaining().toLong(),
                        takeSamples,
                        (maxFrames - frameCount).toLong() * channelCount
                    ).toInt()
                    if (count <= 0) return
                    ensureCapacity(size + count)
                    for (i in 0 until count) {
                        buffer[size + i] = shorts.get() / 32768f
                    }
                    size += count
                    frameCount += count / channelCount
                }
            }
        }

        private fun ensureCapacity(needed: Int) {
            if (needed <= buffer.size) return
            var capacity = buffer.size
            while (capacity < needed) capacity *= 2
            buffer = buffer.copyOf(capacity)
        }

        fun toFloatArray(): FloatArray = buffer.copyOf(size)
    }

    private companion object {
        const val TIMEOUT_US = 10_000L
    }
}
