package com.example.media

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

const val AI_UNASSIGNED_FOLDER_NAME = "غير مصنّف"

enum class SmartSortSection {
    AUDIO_PEOPLE,
    VIDEO_REQUEST
}

enum class AiAudioMatchSource {
    METADATA_AND_AUDIO,
    METADATA_ONLY,
    MANUAL;

    val arabicLabel: String
        get() = when (this) {
            METADATA_AND_AUDIO -> "بيانات + عينة صوتية"
            METADATA_ONLY -> "بيانات فقط"
            MANUAL -> "يدوي"
        }
}

data class AiPersonFolder(
    val id: String,
    val name: String,
    val itemIds: List<String>,
    val matchSource: AiAudioMatchSource = AiAudioMatchSource.METADATA_ONLY,
    val summary: String = "",
    val createdAtMs: Long = System.currentTimeMillis()
)

data class AudioClassificationEntry(
    val itemId: String,
    val personName: String,
    val usedAudioSample: Boolean,
    val reason: String,
    /** ثقة النموذج الصادقة 0..1؛ تُقارن بعتبات محافظة قبل القبول. */
    val confidence: Float = 0.6f
)

data class SmartVideoPlaylistPlan(
    val name: String,
    val description: String,
    val videoIds: List<String>
)

data class CreatedSmartPlaylistRecord(
    val playlistId: String,
    val name: String,
    val description: String,
    val prompt: String,
    val videoCount: Int,
    val createdAtMs: Long = System.currentTimeMillis()
)

sealed interface SmartAudioTaskState {
    data object Idle : SmartAudioTaskState
    data class Working(
        val stageLabel: String,
        val progress: Float,
        val processedCount: Int,
        val totalCount: Int,
        /** متبقٍ لم يُحسم بعد (عناصر) ووقت متبقٍ تقديري. */
        val remainingCount: Int = 0,
        val etaMs: Long? = null,
        val geminiRequestsDone: Int = 0,
        val geminiRequestsRemaining: Int = 0,
        val paused: Boolean = false,
        val resumable: Boolean = false,
        val canRollback: Boolean = false
    ) : SmartAudioTaskState
    data class Success(
        val folderCount: Int,
        val assignedCount: Int,
        val unassignedCount: Int,
        val message: String
    ) : SmartAudioTaskState
    data class Error(val message: String) : SmartAudioTaskState
}

sealed interface SmartVideoTaskState {
    data object Idle : SmartVideoTaskState
    data class Working(val stageLabel: String) : SmartVideoTaskState
    data class Success(
        val created: List<CreatedSmartPlaylistRecord>,
        val message: String
    ) : SmartVideoTaskState
    data class Error(val message: String) : SmartVideoTaskState
}

internal fun normalizeAiFolderName(raw: String): String {
    val cleaned = raw
        .trim()
        .replace(Regex("\\s+"), " ")
        .trim('"', '\'', '«', '»', '.', ':', '-')
    return if (cleaned.isBlank()) AI_UNASSIGNED_FOLDER_NAME else cleaned
}

private fun folderMatchKey(name: String): String =
    normalizeAiFolderName(name).lowercase(Locale.ROOT)

/**
 * Pure helper that merges Gemini audio classification entries into durable person folders.
 * Validates all IDs against [validAudioIds] and ensures each audio belongs to one folder.
 */
internal fun mergeAudioFolderAssignments(
    existing: List<AiPersonFolder>,
    assignments: List<AudioClassificationEntry>,
    validAudioIds: Set<String>
): List<AiPersonFolder> {
    if (assignments.isEmpty()) return existing

    val validAssignments = assignments.filter { it.itemId in validAudioIds }
    if (validAssignments.isEmpty()) return existing

    val reassignedIds = validAssignments.map { it.itemId }.toSet()
    val foldersByKey = linkedMapOf<String, AiPersonFolder>()

    for (folder in existing) {
        val remaining = folder.itemIds.filter { it in validAudioIds && it !in reassignedIds }
        if (remaining.isNotEmpty() || folder.matchSource == AiAudioMatchSource.MANUAL) {
            foldersByKey[folderMatchKey(folder.name)] = folder.copy(itemIds = remaining)
        }
    }

    for (entry in validAssignments) {
        val normalizedName = normalizeAiFolderName(entry.personName)
        val key = folderMatchKey(normalizedName)
        val current = foldersByKey[key]
        val entrySource = if (entry.usedAudioSample) {
            AiAudioMatchSource.METADATA_AND_AUDIO
        } else {
            AiAudioMatchSource.METADATA_ONLY
        }
        if (current == null) {
            foldersByKey[key] = AiPersonFolder(
                id = UUID.randomUUID().toString(),
                name = normalizedName,
                itemIds = listOf(entry.itemId),
                matchSource = entrySource,
                summary = entry.reason.trim(),
                createdAtMs = System.currentTimeMillis()
            )
        } else {
            val mergedSource = when {
                current.matchSource == AiAudioMatchSource.MANUAL -> AiAudioMatchSource.MANUAL
                current.matchSource == AiAudioMatchSource.METADATA_AND_AUDIO ||
                    entrySource == AiAudioMatchSource.METADATA_AND_AUDIO ->
                    AiAudioMatchSource.METADATA_AND_AUDIO
                else -> AiAudioMatchSource.METADATA_ONLY
            }
            val updatedItems = if (entry.itemId in current.itemIds) {
                current.itemIds
            } else {
                current.itemIds + entry.itemId
            }
            foldersByKey[key] = current.copy(
                itemIds = updatedItems,
                matchSource = mergedSource,
                summary = current.summary.ifBlank { entry.reason.trim() }
            )
        }
    }

    return foldersByKey.values.sortedWith(
        compareBy<AiPersonFolder>(
            { folderMatchKey(it.name) == folderMatchKey(AI_UNASSIGNED_FOLDER_NAME) },
            { -it.itemIds.size },
            { it.name }
        )
    )
}

/**
 * Pure helper that removes hallucinated/invalid IDs and empty playlists from Gemini output.
 */
internal fun sanitizeVideoPlaylistPlans(
    plans: List<SmartVideoPlaylistPlan>,
    validVideoIds: Set<String>
): List<SmartVideoPlaylistPlan> {
    return plans.mapNotNull { plan ->
        val cleanName = plan.name.trim().replace(Regex("\\s+"), " ")
        if (cleanName.isBlank()) return@mapNotNull null
        val uniqueIds = plan.videoIds.filter { it in validVideoIds }.distinct()
        if (uniqueIds.isEmpty()) return@mapNotNull null
        SmartVideoPlaylistPlan(
            name = cleanName.take(80),
            description = plan.description.trim().take(240),
            videoIds = uniqueIds
        )
    }
}

/**
 * Local JSON store for AI-created person folders and AI-created video playlist history.
 * Uses SharedPreferences so Room v11 schema and migrations remain untouched.
 */
class AiPersonFolderStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadFolders(): List<AiPersonFolder> {
        val raw = prefs.getString(KEY_FOLDERS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val name = obj.optString("name").takeIf { it.isNotBlank() } ?: continue
                    val itemsArr = obj.optJSONArray("itemIds") ?: JSONArray()
                    val itemIds = buildList(itemsArr.length()) {
                        for (j in 0 until itemsArr.length()) {
                            val itemId = itemsArr.optString(j)
                            if (itemId.isNotBlank()) add(itemId)
                        }
                    }.distinct()
                    val source = runCatching {
                        AiAudioMatchSource.valueOf(obj.optString("matchSource"))
                    }.getOrDefault(AiAudioMatchSource.METADATA_ONLY)
                    add(
                        AiPersonFolder(
                            id = id,
                            name = name,
                            itemIds = itemIds,
                            matchSource = source,
                            summary = obj.optString("summary", ""),
                            createdAtMs = obj.optLong("createdAtMs", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveFolders(folders: List<AiPersonFolder>) {
        val array = JSONArray()
        for (folder in folders) {
            val obj = JSONObject()
                .put("id", folder.id)
                .put("name", folder.name)
                .put("matchSource", folder.matchSource.name)
                .put("summary", folder.summary)
                .put("createdAtMs", folder.createdAtMs)
                .put("itemIds", JSONArray(folder.itemIds))
            array.put(obj)
        }
        prefs.edit().putString(KEY_FOLDERS, array.toString()).apply()
    }

    fun loadVideoHistory(): List<CreatedSmartPlaylistRecord> {
        val raw = prefs.getString(KEY_VIDEO_HISTORY, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val playlistId = obj.optString("playlistId").takeIf { it.isNotBlank() } ?: continue
                    val name = obj.optString("name").takeIf { it.isNotBlank() } ?: continue
                    add(
                        CreatedSmartPlaylistRecord(
                            playlistId = playlistId,
                            name = name,
                            description = obj.optString("description", ""),
                            prompt = obj.optString("prompt", ""),
                            videoCount = obj.optInt("videoCount", 0),
                            createdAtMs = obj.optLong("createdAtMs", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveVideoHistory(records: List<CreatedSmartPlaylistRecord>) {
        val array = JSONArray()
        for (rec in records.take(MAX_HISTORY_RECORDS)) {
            val obj = JSONObject()
                .put("playlistId", rec.playlistId)
                .put("name", rec.name)
                .put("description", rec.description)
                .put("prompt", rec.prompt)
                .put("videoCount", rec.videoCount)
                .put("createdAtMs", rec.createdAtMs)
            array.put(obj)
        }
        prefs.edit().putString(KEY_VIDEO_HISTORY, array.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "aw_smart_sort_prefs"
        private const val KEY_FOLDERS = "ai_person_folders_v1"
        private const val KEY_VIDEO_HISTORY = "ai_video_playlist_history_v1"
        private const val MAX_HISTORY_RECORDS = 40
    }
}
