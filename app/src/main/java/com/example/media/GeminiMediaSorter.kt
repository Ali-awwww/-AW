package com.example.media

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "GeminiMediaSorter"
private const val PRIMARY_MODEL_NAME = "gemini-4-hydrogen"
private const val FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

private val audioClassificationSchema = Schema.obj(
    properties = mapOf(
        "assignments" to Schema.array(
            items = Schema.obj(
                properties = mapOf(
                    "itemId" to Schema.string(description = "Exact itemId provided in the input"),
                    "personName" to Schema.string(
                        description = "Identified speaker/person/reciter/artist name in Arabic or original language. Use 'غير مصنّف' if genuinely uncertain."
                    ),
                    "reason" to Schema.string(
                        description = "Very short Arabic explanation (max 8 words) of why this clip belongs to that person."
                    ),
                    "confidence" to Schema.double(
                        description = "Honest confidence 0.0-1.0 in this identification. Below 0.55 means genuinely uncertain."
                    )
                )
            ),
            description = "One classification entry per input audio clip"
        )
    )
)

private val videoPlaylistsSchema = Schema.obj(
    properties = mapOf(
        "playlists" to Schema.array(
            items = Schema.obj(
                properties = mapOf(
                    "name" to Schema.string(description = "Short, clear Arabic playlist title"),
                    "description" to Schema.string(description = "Brief Arabic description of what belongs in this playlist"),
                    "videoIds" to Schema.array(
                        items = Schema.string(),
                        description = "Exact video id values taken strictly from the provided video catalog"
                    )
                )
            ),
            description = "Playlists fulfilling the user's sorting request"
        )
    )
)

/**
 * Gemini media sorting repository backed exclusively by Firebase AI Logic (`Firebase.ai`).
 * Uses `gemini-4-hydrogen` (ThinkingLevel.LOW) with split-timeout failover to
 * `gemini-3.5-flash-lite` (ThinkingLevel.MINIMAL) for transient errors only.
 */
class GeminiMediaSorter {

    private fun buildAudioConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = audioClassificationSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private fun buildVideoConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = videoPlaylistsSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val audioSystemInstruction = content {
        text(
            """
            أنت مساعد متخصص في فرز المكتبات الصوتية العربية والإنجليزية وتجميعها في مجلدات أشخاص.
            مهمتك: لكل مقطع صوتي مُعطى، حدّد اسم الشخص المتحدث أو القارئ أو الشيخ أو الفنان أو صاحب القناة.
            القواعد:
            1. ادمج البيانات الوصفية (العنوان، الفنان، اسم القناة، المجلد) مع العينة الصوتية المرفقة (إن وُجدت) للتعرف على المتحدث بدقة.
            2. إن تطابق الصوت أو السياق مع أحد أسماء المجلدات المعروفة مسبقاً، استخدم الاسم نفسه حرفياً لتفادي التكرار.
            3. إذا تعذّر الجزم بهوية الشخص، ضع personName = "$AI_UNASSIGNED_FOLDER_NAME" ولا تخمّن اسماً عشوائياً.
            4. احتفظ بـ itemId كما وصل في المدخلات حرفياً، وأعد مدخلاً واحداً لكل مقطع.
            5. اجعل reason مختصراً جداً بالعربية (مثل: "اسم الشيخ في العنوان والعينة الصوتية").
            6. أعطِ confidence صادقة بين 0 و1؛ إن كان المقطع ممثلاً لعنقود مقاطع متشابهة فحكمك يسري على العنقود كله، فلا ترفع الثقة إن كان الدليل ضعيفاً، وضع "$AI_UNASSIGNED_FOLDER_NAME" مع ثقة منخفضة عند الشك.
            7. إن ذُكر اسم مرشح محلي فأكّده أو صحّحه بالاسم القانوني الكامل، ولا تدمج شخصين مختلفين لتشابه الصوت وحده.
            """.trimIndent()
        )
    }

    private val videoSystemInstruction = content {
        text(
            """
            أنت مساعد ذكي لفرز مكتبة الفيديو وإنشاء قوائم تشغيل تلقائية حسب طلب المستخدم.
            القواعد:
            1. اقرأ طلب المستخدم بعناية ثم حلّل قائمة الفيديوهات المتاحة (العنوان، الوصف، القناة، المجلد، التصنيف، المدة).
            2. أنشئ قائمة تشغيل واحدة أو أكثر تحقق الطلب بدقة، بعناوين عربية واضحة وقصيرة ووصف موجز.
            3. استخدم فقط قيم id الموجودة حرفياً في قائمة الفيديوهات المرفقة. لا تخترع معرّفات أبداً.
            4. تجنّب إنشاء قوائم فارغة.
            5. إن كان الطلب يقسم المكتبة لمجموعات متعددة، رتّب كل فيديو في القائمة الأنسب له.
            """.trimIndent()
        )
    }

    private val primaryAudioModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = buildAudioConfig(ThinkingLevel.LOW),
            systemInstruction = audioSystemInstruction
        )
    }

    private val fallbackAudioModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = buildAudioConfig(ThinkingLevel.MINIMAL),
            systemInstruction = audioSystemInstruction
        )
    }

    private val primaryVideoModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = buildVideoConfig(ThinkingLevel.LOW),
            systemInstruction = videoSystemInstruction
        )
    }

    private val fallbackVideoModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = buildVideoConfig(ThinkingLevel.MINIMAL),
            systemInstruction = videoSystemInstruction
        )
    }

    internal fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T =
        // كما في وكيل المنظّم: تجديد قسري لتوكن App Check
        // وإعادة مرة واحدة عند «token is invalid» فقط.
        runWithAppCheckTokenRefreshOnce(::forceRefreshAppCheckToken) {
            runWithFallbackOnce(primary, fallback, block)
        }

    private suspend fun <T> runWithFallbackOnce(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient failure; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    private suspend fun streamJson(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        prompt: Content
    ): String = runWithFallback(primary, fallback) { model ->
        val buffer = StringBuilder()
        model.generateContentStream(prompt).collect { chunk ->
            val delta = chunk.text
            if (!delta.isNullOrEmpty()) {
                buffer.append(delta)
            }
        }
        buffer.toString()
    }

    suspend fun classifyAudioBatch(
        batch: List<Pair<MediaItemData, ByteArray?>>,
        knownFolderNames: List<String>,
        clusterHints: Map<String, String> = emptyMap()
    ): List<AudioClassificationEntry> {
        if (batch.isEmpty()) return emptyList()

        val usedAudioMap = batch.associate { (item, wav) -> item.id to (wav != null && wav.isNotEmpty()) }

        val prompt = content {
            val knownSection = if (knownFolderNames.isEmpty()) {
                "لا توجد مجلدات معرفة مسبقاً."
            } else {
                "مجلدات الأشخاص المعروفة حالياً (أعد استخدام الاسم نفسه إذا تطابق): " +
                    knownFolderNames.joinToString(" | ")
            }
            text("$knownSection\n\nصنّف المقاطع الصوتية التالية (${batch.size} مقطعاً):")

            batch.forEachIndexed { index, (item, wavBytes) ->
                val meta = buildString {
                    append("\n--- مقطع #${index + 1} ---\n")
                    append("itemId: ${item.id}\n")
                    append("title: ${item.manualTitle ?: item.title}\n")
                    val artist = (item.manualArtist ?: item.artist).ifBlank { item.artistOrDesc }
                    if (artist.isNotBlank()) append("artistOrDesc: $artist\n")
                    if (item.album.isNotBlank()) append("album: ${item.album}\n")
                    if (item.sourceChannel.isNotBlank()) append("channel: ${item.sourceChannel}\n")
                    if (item.folderPath.isNotBlank()) append("folder: ${item.folderPath}\n")
                    append("durationSec: ${item.durationMs / 1000L}\n")
                    clusterHints[item.id]?.let { hint -> append("clusterHint: $hint\n") }
                    append("hasAudioSample: ${wavBytes != null && wavBytes.isNotEmpty()}")
                }
                text(meta)
                if (wavBytes != null && wavBytes.isNotEmpty()) {
                    inlineData(wavBytes, "audio/wav")
                }
            }
        }

        val rawJson = streamJson(primaryAudioModel, fallbackAudioModel, prompt)
        if (rawJson.isBlank()) {
            throw IllegalStateException("أعاد النموذج استجابة فارغة أثناء فرز الأصوات.")
        }

        val root = JSONObject(rawJson)
        val array = root.optJSONArray("assignments")
            ?: throw IllegalStateException("تعذّر قراءة نتائج تصنيف الأصوات من النموذج.")

        return buildList(array.length()) {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString("itemId").trim()
                val person = obj.optString("personName").trim()
                val reason = obj.optString("reason").trim()
                if (id.isNotBlank()) {
                    add(
                        AudioClassificationEntry(
                            itemId = id,
                            personName = person.ifBlank { AI_UNASSIGNED_FOLDER_NAME },
                            usedAudioSample = usedAudioMap[id] == true,
                            reason = reason,
                            confidence = obj.optDouble("confidence", 0.6)
                                .toFloat().coerceIn(0f, 1f)
                        )
                    )
                }
            }
        }
    }

    suspend fun sortVideosIntoPlaylists(
        userRequest: String,
        videos: List<MediaItemData>
    ): List<SmartVideoPlaylistPlan> {
        if (videos.isEmpty()) return emptyList()

        // Cap metadata catalog concisely so prompt stays fast and accurate.
        val limitedVideos = videos.take(MAX_VIDEOS_PER_PROMPT)

        val prompt = content {
            val catalog = buildString {
                append("طلب المستخدم:\n")
                append(userRequest.trim())
                append("\n\nقائمة الفيديوهات المتاحة (${limitedVideos.size} فيديو):\n")
                for (video in limitedVideos) {
                    val title = (video.manualTitle ?: video.title).replace('\n', ' ').take(100)
                    val desc = (video.manualDescription ?: video.artistOrDesc).replace('\n', ' ').take(100)
                    append("- id: ${video.id}")
                    append(" | title: $title")
                    if (desc.isNotBlank()) append(" | desc: $desc")
                    if (video.sourceChannel.isNotBlank()) append(" | channel: ${video.sourceChannel}")
                    if (video.folderPath.isNotBlank()) append(" | folder: ${video.folderPath}")
                    if (video.category.isNotBlank()) append(" | category: ${video.category}")
                    append(" | durationSec: ${video.durationMs / 1000L}\n")
                }
            }
            text(catalog)
        }

        val rawJson = streamJson(primaryVideoModel, fallbackVideoModel, prompt)
        if (rawJson.isBlank()) {
            throw IllegalStateException("أعاد النموذج استجابة فارغة أثناء فرز الفيديوهات.")
        }

        val root = JSONObject(rawJson)
        val array = root.optJSONArray("playlists")
            ?: throw IllegalStateException("تعذّر قراءة قوائم التشغيل المقترحة من النموذج.")

        return buildList(array.length()) {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val name = obj.optString("name").trim()
                val description = obj.optString("description").trim()
                val idsArr = obj.optJSONArray("videoIds") ?: continue
                val ids = buildList(idsArr.length()) {
                    for (j in 0 until idsArr.length()) {
                        val id = idsArr.optString(j).trim()
                        if (id.isNotBlank()) add(id)
                    }
                }
                if (name.isNotBlank() && ids.isNotEmpty()) {
                    add(
                        SmartVideoPlaylistPlan(
                            name = name,
                            description = description,
                            videoIds = ids
                        )
                    )
                }
            }
        }
    }

    companion object {
        private const val MAX_VIDEOS_PER_PROMPT = 180
    }
}
