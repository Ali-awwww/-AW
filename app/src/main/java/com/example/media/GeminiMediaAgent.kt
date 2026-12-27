package com.example.media

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.FunctionCallPart
import com.google.firebase.ai.type.FunctionDeclaration
import com.google.firebase.ai.type.FunctionResponsePart
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

private const val TAG = "GeminiMediaAgent"
private const val AGENT_PRIMARY_MODEL = "gemini-4-hydrogen"
private const val AGENT_FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val AGENT_PRIMARY_TIMEOUT_MS = 25_000L
private const val AGENT_FALLBACK_TIMEOUT_MS = 35_000L
private const val MAX_TOOL_ITERATIONS = 6

private val AGENT_TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
private val AGENT_NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
private val AGENT_TRANSIENT_PHRASES = listOf(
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

data class AgentTurnResult(
    val replyText: String,
    val updatedHistory: List<Content>
)

/**
 * Conversational tool-calling agent backing "منظّم الوسائط".
 * Uses Firebase AI Logic exclusively with `gemini-4-hydrogen` (LOW) and
 * `gemini-3.5-flash-lite` (MINIMAL) split-timeout failover.
 */
class GeminiMediaAgent {

    private val organizerTools: List<Tool> = listOf(
        Tool.functionDeclarations(
            listOf(
                FunctionDeclaration(
                    name = "get_library_overview",
                    description = "Get counts and brief listings of audio tracks, videos, playlists, and AI person folders with their real IDs.",
                    parameters = emptyMap()
                ),
                FunctionDeclaration(
                    name = "search_media",
                    description = "Search the user's audio/video library (670+ audio, 857+ video) by keyword with duration filters and stable pagination. Returns one page plus total/hasMore/nextOffset; never the whole library. Always call this before referencing an item ID. For 'longer than 15 minutes' use minDurationSec=900.",
                    parameters = mapOf(
                        "query" to Schema.string(description = "Search keyword (empty string browses by filters)"),
                        "mediaType" to Schema.enumeration(
                            values = listOf("ALL", "AUDIO", "VIDEO"),
                            description = "Filter by media type"
                        ),
                        "minDurationSec" to Schema.integer(description = "Only items at least this many seconds long (900 = 15 minutes)"),
                        "maxDurationSec" to Schema.integer(description = "Only items at most this many seconds long"),
                        "limit" to Schema.integer(description = "Page size 1..100, default 20"),
                        "offset" to Schema.integer(description = "Pagination offset; pass nextOffset from the previous page with identical filters"),
                        "sort" to Schema.enumeration(
                            values = listOf("RECENT", "TITLE", "DURATION_DESC", "DURATION_ASC"),
                            description = "Stable sort order, default RECENT"
                        )
                    ),
                    optionalParameters = listOf(
                        "mediaType", "minDurationSec", "maxDurationSec",
                        "limit", "offset", "sort"
                    )
                ),
                FunctionDeclaration(
                    name = "play_media",
                    description = "Immediately play an audio track, a video, or a playlist by its exact real ID.",
                    parameters = mapOf(
                        "targetType" to Schema.enumeration(
                            values = listOf("AUDIO", "VIDEO", "PLAYLIST"),
                            description = "Type of item to play"
                        ),
                        "id" to Schema.string(description = "Exact ID from search_media or get_library_overview")
                    )
                ),
                FunctionDeclaration(
                    name = "sort_audio_by_speaker",
                    description = "Classify audio/video by speaker into person folders in resumable batches with local clustering first (only cluster representatives go to Gemini). Optionally restrict to items at least minDurationSec long (900 = only longer than 15 minutes) and/or to specific audioIds from search_media. Reports processed/remaining and clear Arabic errors with a next step.",
                    parameters = mapOf(
                        "includeAudioSamples" to Schema.boolean(
                            description = "True to request short voice samples along with metadata. Samples are uploaded ONLY if the user has explicitly enabled the include-audio-samples consent switch in the app (default off); otherwise sorting is metadata-only regardless of this value."
                        ),
                        "minDurationSec" to Schema.integer(
                            description = "Only sort items at least this many seconds long (900 = 15 minutes)"
                        ),
                        "maxDurationSec" to Schema.integer(
                            description = "Only sort items at most this many seconds long"
                        ),
                        "audioIds" to Schema.array(
                            items = Schema.string(),
                            description = "Optional exact item IDs from search_media to sort only those"
                        )
                    ),
                    optionalParameters = listOf(
                        "includeAudioSamples", "minDurationSec",
                        "maxDurationSec", "audioIds"
                    )
                ),
                FunctionDeclaration(
                    name = "create_playlist",
                    description = "Immediately create a new saved playlist, optionally populated with exact video or audio IDs from search_media.",
                    parameters = mapOf(
                        "name" to Schema.string(description = "Playlist name"),
                        "description" to Schema.string(description = "Short description"),
                        "audioIds" to Schema.array(
                            items = Schema.string(),
                            description = "Optional list of exact audio IDs to include"
                        ),
                        "videoIds" to Schema.array(
                            items = Schema.string(),
                            description = "Optional list of exact video IDs to include"
                        )
                    ),
                    optionalParameters = listOf("description", "audioIds", "videoIds")
                ),
                FunctionDeclaration(
                    name = "create_person_folder",
                    description = "Immediately create a new AI person folder for organizing audio tracks.",
                    parameters = mapOf(
                        "name" to Schema.string(description = "Person/speaker folder name")
                    )
                ),
                FunctionDeclaration(
                    name = "rename_playlist",
                    description = "Request user confirmation to rename an existing playlist.",
                    parameters = mapOf(
                        "playlistId" to Schema.string(description = "Exact playlist ID"),
                        "newName" to Schema.string(description = "New playlist name")
                    )
                ),
                FunctionDeclaration(
                    name = "delete_playlist",
                    description = "Request user confirmation to delete a user-created playlist.",
                    parameters = mapOf(
                        "playlistId" to Schema.string(description = "Exact playlist ID")
                    )
                ),
                FunctionDeclaration(
                    name = "add_to_playlist",
                    description = "Request user confirmation to add one or more media items to an existing playlist.",
                    parameters = mapOf(
                        "playlistId" to Schema.string(description = "Exact playlist ID"),
                        "mediaType" to Schema.enumeration(
                            values = listOf("AUDIO", "VIDEO"),
                            description = "Type of media items"
                        ),
                        "itemIds" to Schema.array(
                            items = Schema.string(),
                            description = "Exact media item IDs"
                        )
                    )
                ),
                FunctionDeclaration(
                    name = "remove_from_playlist",
                    description = "Request user confirmation to remove one item from an existing playlist.",
                    parameters = mapOf(
                        "playlistId" to Schema.string(description = "Exact playlist ID"),
                        "mediaType" to Schema.enumeration(
                            values = listOf("AUDIO", "VIDEO"),
                            description = "Type of media item"
                        ),
                        "itemId" to Schema.string(description = "Exact media item ID")
                    )
                ),
                FunctionDeclaration(
                    name = "rename_person_folder",
                    description = "Request user confirmation to rename an AI person folder.",
                    parameters = mapOf(
                        "folderId" to Schema.string(description = "Exact person folder ID"),
                        "newName" to Schema.string(description = "New folder name")
                    )
                ),
                FunctionDeclaration(
                    name = "delete_person_folder",
                    description = "Request user confirmation to delete an AI person folder.",
                    parameters = mapOf(
                        "folderId" to Schema.string(description = "Exact person folder ID")
                    )
                ),
                FunctionDeclaration(
                    name = "move_audio_to_person_folder",
                    description = "Request user confirmation to move an audio track into a person folder.",
                    parameters = mapOf(
                        "itemId" to Schema.string(description = "Exact audio ID"),
                        "targetFolderId" to Schema.string(description = "Exact target person folder ID")
                    )
                ),
                FunctionDeclaration(
                    name = "move_audios_to_person_folder",
                    description = "Request ONE user confirmation to bulk-move many items (itemIds from search_media pages) into a person folder, with a per-item result and batch undo. Prefer this over repeated single moves.",
                    parameters = mapOf(
                        "itemIds" to Schema.array(
                            items = Schema.string(),
                            description = "Exact media item IDs to move (max 500)"
                        ),
                        "targetFolderId" to Schema.string(description = "Exact target person folder ID")
                    )
                ),
                FunctionDeclaration(
                    name = "edit_media_tags",
                    description = "Request user confirmation to edit in-app tags (title, artist, album, or description) for an audio or video item.",
                    parameters = mapOf(
                        "mediaType" to Schema.enumeration(
                            values = listOf("AUDIO", "VIDEO"),
                            description = "Media type of the item"
                        ),
                        "itemId" to Schema.string(description = "Exact item ID"),
                        "newTitle" to Schema.string(description = "Updated title (required; keep current if unchanged)"),
                        "newArtist" to Schema.string(description = "Updated artist/speaker for audio (optional)"),
                        "newAlbum" to Schema.string(description = "Updated album for audio (optional)"),
                        "newDescription" to Schema.string(description = "Updated description for video (optional)")
                    ),
                    optionalParameters = listOf("newArtist", "newAlbum", "newDescription")
                ),
                FunctionDeclaration(
                    name = "set_favorite",
                    description = "Request user confirmation to mark or unmark a media item as favorite.",
                    parameters = mapOf(
                        "mediaType" to Schema.enumeration(
                            values = listOf("AUDIO", "VIDEO"),
                            description = "Media type of the item"
                        ),
                        "itemId" to Schema.string(description = "Exact item ID"),
                        "isFavorite" to Schema.boolean(description = "True to favorite, false to unfavorite")
                    )
                ),
                FunctionDeclaration(
                    name = "find_duplicates",
                    description = "Scan audio and video libraries for potential duplicate entries (matching normalized title and duration or identical URI).",
                    parameters = mapOf(
                        "mediaType" to Schema.enumeration(
                            values = listOf("ALL", "AUDIO", "VIDEO"),
                            description = "Optional filter"
                        )
                    ),
                    optionalParameters = listOf("mediaType")
                ),
                FunctionDeclaration(
                    name = "clean_empty_person_folders",
                    description = "Detect empty AI person folders and show a confirmation card to delete them safely.",
                    parameters = emptyMap()
                )
            )
        )
    )

    private val systemPrompt = content {
        text(
            """
            أنت «منظّم الوسائط»، المساعد الذكي داخل تطبيق مشغّل وسائط أندرويد.
            تحدّث دائماً بالعربية الطبيعية والمختصرة والواضحة.

            قواعد العمل الأساسية:
            1) استخدم دائماً الأدوات للوصول إلى مكتبة المستخدم الفعلية. لا تخترع معرّفات (IDs) أو أسماء ملفات أو قوائم غير موجودة.
            2) إذا طلب المستخدم تعديل أو نقل أو حذف أو تشغيل مقطع أو قائمة، ابحث أولاً باستخدام get_library_overview أو search_media للحصول على المعرّفات الحقيقية.
            3) أدوات الإنشاء والبحث والتشغيل والفرز التلقائي وفحص التكرار (create_playlist, create_person_folder, sort_audio_by_speaker, play_media, search_media, get_library_overview, find_duplicates) تُنفَّذ فوراً.
            4) أدوات التعديل والنقل وإعادة التسمية والإضافة/الإزالة والحذف وتنظيف المجلدات الفارغة والمفضلة والوسوم (rename_playlist, delete_playlist, add_to_playlist, remove_from_playlist, rename_person_folder, delete_person_folder, clean_empty_person_folders, move_audio_to_person_folder, move_audios_to_person_folder, edit_media_tags, set_favorite) لا تُنفَّذ قبل موافقة المستخدم؛ ستُعيد لك حالة "awaiting_user_confirmation". عندها أخبر المستخدم بوضوح أن بطاقة التأكيد ظهرت له وينتظر تأكيده أو إلغاءه، ولا تقل إنه تم تنفيذها بعد.
            5) عند إنشاء قائمة تشغيل لفيديوهات حسب موضوع/طلب، ابحث في المكتبة واجمع المعرّفات المناسبة ثم مرّرها مباشرة في videoIds إلى create_playlist.
            6) البحث والتصفح: المكتبة كبيرة (مئات الصوتيات والفيديوهات) فلا تدّعِ أنك رأيتها كلها من صفحة واحدة. استخدم minDurationSec/maxDurationSec لفلترة المدة (15 دقيقة = 900 ثانية)، وlimit حتى 100، وتابع الصفحات بـ offset=nextOffset مع نفس الفلاتر ما دام hasMore=true، واذكر total للمستخدم. رتّب بـ sort عند الحاجة (DURATION_DESC للأطول أولاً).
            7) الفرز: لفرز الطويلة فقط مرّر minDurationSec=900 إلى sort_audio_by_speaker، ولمجموعة محددة مرّر audioIds من نتائج البحث. الفرز دفعات قابلة للاستئناف ويعيد processedCount/remainingCount؛ إن عاد خطأ فانقل سببه العربي وخطوته التالية حرفياً ولا تدّعِ نجاحاً.
            8) النقل الجماعي: لنقل مجموعة إلى مجلد شخص استخدم move_audios_to_person_folder مرة واحدة بـ itemIds كلها (بطاقة تأكيد واحدة) بدل تكرار النقل المفرد، واجمع المعرّفات من صفحات البحث عند الحاجة.
            9) لا تدّعِ إنجازاً بلا نتيجة أداة ناجحة، واذكر الأرقام كما عادت (total/processed/remaining) دون تقريب مخلّ.
            10) حافظ على إجاباتك قصيرة ومنظمة ومفيدة.
            """.trimIndent()
        )
    }

    private fun createModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                maxOutputTokens = 8192
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = systemPrompt,
            tools = organizerTools
        )

    private val primaryModel by lazy {
        createModel(AGENT_PRIMARY_MODEL, ThinkingLevel.LOW)
    }

    private val fallbackModel by lazy {
        createModel(AGENT_FALLBACK_MODEL, ThinkingLevel.MINIMAL)
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || AGENT_NON_TRANSIENT_HTTP_REGEX.containsMatchIn(msg)) {
                return false
            }
            return AGENT_TRANSIENT_HTTP_REGEX.containsMatchIn(msg) ||
                AGENT_TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun <T> sendWithFailover(
        useFallback: Boolean,
        block: suspend (GenerativeModel) -> T
    ): Pair<T, Boolean> {
        if (useFallback) {
            val result = withTimeout(AGENT_FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
            return result to true
        }
        try {
            val result = withTimeout(AGENT_PRIMARY_TIMEOUT_MS) { block(primaryModel) }
            return result to false
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary agent model timed out; failing over", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) throw e
            Log.w(TAG, "Primary agent model hit transient failure; failing over", e)
        }
        val result = withTimeout(AGENT_FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
        return result to true
    }

    /**
     * Runs one conversational user turn including up to [MAX_TOOL_ITERATIONS] tool call rounds.
     * Note: Tool execution runs outside the model timeout so long tasks like audio sample sorting
     * never fail prematurely due to the LLM call timeout.
     */
    suspend fun sendTurn(
        history: List<Content>,
        userMessage: String,
        onPhaseChange: (OrganizerMood) -> Unit = {},
        onStreamText: (String) -> Unit = {},
        onToolCall: suspend (FunctionCallPart) -> JsonObject
    ): AgentTurnResult {
        val workingHistory = history.toMutableList()
        var pendingContent = content("user") { text(userMessage) }
        var usingFallback = false
        var finalText = ""

        for (iteration in 0 until MAX_TOOL_ITERATIONS) {
            onPhaseChange(OrganizerMood.THINKING)
            val streamText = StringBuilder()
            val collectedCalls = mutableListOf<FunctionCallPart>()
            var lastCandidateContent: Content? = null

            val (_, switchedToFallback) = sendWithFailover(usingFallback) { model ->
                streamText.clear()
                collectedCalls.clear()
                lastCandidateContent = null
                val chat = model.startChat(history = workingHistory.toList())
                chat.sendMessageStream(pendingContent).collect { chunk ->
                    val chunkCalls = chunk.functionCalls
                    if (chunkCalls.isNotEmpty()) {
                        collectedCalls.addAll(chunkCalls)
                    }
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        streamText.append(delta)
                        onStreamText(streamText.toString())
                    }
                    chunk.candidates.firstOrNull()?.content?.let { content ->
                        lastCandidateContent = content
                    }
                }
            }
            usingFallback = switchedToFallback

            workingHistory.add(pendingContent)

            val candidate = lastCandidateContent
            if (candidate != null) {
                workingHistory.add(candidate)
            } else if (streamText.isNotEmpty() && collectedCalls.isEmpty()) {
                workingHistory.add(content("model") { text(streamText.toString()) })
            }

            if (collectedCalls.isEmpty()) {
                finalText = streamText.toString().trim()
                break
            }

            onPhaseChange(OrganizerMood.TOOL_RUNNING)
            val responseParts = collectedCalls.map { call ->
                val resultJson = onToolCall(call)
                FunctionResponsePart(call.name, resultJson)
            }
            // Gemini Developer API via Firebase AI Logic only accepts 'user' and 'model' roles.
            pendingContent = content("user") {
                for (part in responseParts) {
                    part(part)
                }
            }

            val interimText = streamText.toString().trim()
            if (interimText.isNotBlank()) {
                finalText = interimText
            }
        }

        if (finalText.isBlank()) {
            finalText = "تمت معالجة طلبك."
        }

        val trimmedHistory = trimSafeHistory(workingHistory, maxEntries = 36)

        return AgentTurnResult(
            replyText = finalText,
            updatedHistory = trimmedHistory
        )
    }

    private fun trimSafeHistory(history: List<Content>, maxEntries: Int): List<Content> {
        if (history.size <= maxEntries) return history
        val sliced = history.takeLast(maxEntries)
        val firstSafeUserIndex = sliced.indexOfFirst { entry ->
            entry.role == "user" && entry.parts.none { it is FunctionResponsePart }
        }
        return if (firstSafeUserIndex >= 0) sliced.drop(firstSafeUserIndex) else emptyList()
    }
}

internal fun Map<String, JsonElement>.argString(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull

internal fun Map<String, JsonElement>.argBool(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.booleanOrNull

internal fun Map<String, JsonElement>.argInt(key: String): Int? {
    val primitive = this[key] as? JsonPrimitive ?: return null
    return primitive.intOrNull
        ?: primitive.contentOrNull?.toDoubleOrNull()?.toInt()
}

internal fun Map<String, JsonElement>.argStringList(key: String): List<String> {
    val arr = this[key] as? JsonArray ?: return emptyList()
    return arr.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }
}
