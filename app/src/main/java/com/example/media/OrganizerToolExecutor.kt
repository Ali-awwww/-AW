package com.example.media

import com.google.firebase.ai.type.FunctionCallPart
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Locale

internal data class SpeakerSortRequest(
    val includeSamples: Boolean,
    val minDurationSec: Long? = null,
    val maxDurationSec: Long? = null,
    val audioIds: List<String> = emptyList()
)

internal data class ToolExecutionHooks(
    val onStatusUpdate: (String) -> Unit,
    val onEmitMessage: (OrganizerChatMessage) -> Unit,
    val onRunSpeakerSort: suspend (SpeakerSortRequest) -> AudioSortSummary,
    val onCreatePersonFolder: (String) -> AiPersonFolder?,
    val onRenamePersonFolder: (folderId: String, newName: String) -> Unit,
    val onDeletePersonFolder: (folderId: String) -> Unit,
    val onDeleteEmptyFolders: (folderIds: List<String>) -> Int,
    val onMoveAudioToFolder: (itemId: String, targetFolderId: String) -> Unit,
    val onMoveAudiosToFolder: (itemIds: List<String>, targetFolderId: String) -> BulkMoveOutcome =
        { _, _ -> BulkMoveOutcome(emptyList(), emptyList(), emptyList()) },
    val getFolders: () -> List<AiPersonFolder>,
    // 3362: موافقة المستخدم الصريحة المحفوظة على رفع العينات.
    val getIncludeAudioSamples: () -> Boolean = { false },
    // أدوات ملفات فيزيائية: محرك التخزين وحذف جماعي وصلاحية شاملة.
    val fileEngine: DeviceFileEngine? = null,
    val onDeletePersonFolders: (folderIds: List<String>) ->
    BulkPersonFolderDeletePlan = {
        BulkPersonFolderDeletePlan(emptyList(), emptyList(), emptyList())
    },
    val hasAllFilesAccess: () -> Boolean = { false }
)

/**
 * 3362: قرار رفع العينات الصوتية. موافقة المستخدم الصريحة شرط
 * لازم: غياب الوسيط في المحادثة يحترم مفتاح الموافقة (لا true)،
 * ووسيط true من النموذج لا يتجاوز مفتاحاً مغلقاً، ووسيط false
 * يوقف الرفع حتى مع مفتاح مفتوح.
 */
internal fun resolveIncludeAudioSamples(requested: Boolean?, userConsent: Boolean): Boolean =
    userConsent && requested != false

internal data class AudioSortSummary(
    val folderCount: Int,
    val assignedCount: Int,
    val unassignedCount: Int,
    val message: String,
    val error: String? = null,
    val errorCode: String? = null,
    val errorHint: String? = null,
    val retryable: Boolean = false,
    val totalSelected: Int = 0,
    val processedCount: Int = 0,
    val remainingCount: Int = 0,
    val geminiRequests: Int = 0,
    val localCount: Int = 0,
    val missingIds: List<String> = emptyList(),
    val excludedByDuration: Int = 0,
    val status: String = "done"
)

/**
 * Routes Gemini tool calls to real MediaPlayerViewModel and AiPersonFolder operations.
 * Read, create, playback, and speaker-sorting tools run immediately.
 * Edit, move, rename, remove, delete, tags, and favorite tools emit in-chat confirmation cards.
 */
internal suspend fun dispatchOrganizerTool(
    call: FunctionCallPart,
    mediaViewModel: MediaPlayerViewModel,
    hooks: ToolExecutionHooks
): JsonObject {
    fun structuredError(info: OrganizerErrorInfo): JsonObject = buildJsonObject {
        put("status", "error")
        put("error", info.arabicMessage)
        put("errorCode", info.code)
        put("retryable", info.retryable)
        put("hint", info.hint)
        put("note", "Tell the user this exact reason and next step; do not claim success.")
    }

    return try {
        dispatchOrganizerToolInner(call, mediaViewModel, hooks)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        // لا خطأ عام خام إلى النموذج/المستخدم أبداً.
        structuredError(organizerErrorInfo(e))
    }
}

private suspend fun dispatchOrganizerToolInner(
    call: FunctionCallPart,
    mediaViewModel: MediaPlayerViewModel,
    hooks: ToolExecutionHooks
): JsonObject {
    val args = call.args
    val allAudios = mediaViewModel.allAudios.value
    val allVideos = mediaViewModel.allVideos.value
    val playlists = mediaViewModel.playlists.value
    val folders = hooks.getFolders()

    fun findMedia(mediaType: MediaType, id: String): MediaItemData? =
        if (mediaType == MediaType.AUDIO) {
            allAudios.firstOrNull { it.id == id }
        } else {
            allVideos.firstOrNull { it.id == id }
        }

    fun parseMediaType(raw: String?): MediaType? = when (raw?.uppercase(Locale.ROOT)) {
        "AUDIO" -> MediaType.AUDIO
        "VIDEO" -> MediaType.VIDEO
        else -> null
    }

    fun awaitingConfirmation(action: PendingToolAction): JsonObject {
        hooks.onEmitMessage(OrganizerChatMessage.ConfirmationCard(action = action))
        return buildJsonObject {
            put("status", "awaiting_user_confirmation")
            put("actionId", action.id)
            put("note", "A confirmation card was shown to the user. Wait for them to tap Confirm or Cancel; do not claim it is done yet.")
        }
    }

    fun errorJson(reason: String): JsonObject = buildJsonObject {
        put("status", "error")
        put("error", reason)
    }

    /** خطأ عربي مصنف بخطوة تالية يصل النموذج لينقله حرفياً. */
    fun classifiedErrorJson(
        code: String,
        message: String,
        hint: String
    ): JsonObject = buildJsonObject {
        put("status", "error")
        put("error", message)
        put("errorCode", code)
        put("hint", hint)
        put("note", "Tell the user this exact Arabic reason and next step; do not claim success.")
    }

    fun pathErrorJson(rejected: DevicePathResult.Rejected): JsonObject =
        classifiedErrorJson(
            rejected.errorCode, rejected.arabicMessage,
            "صحّح المسار داخل جذور مسموحة مثل Music/Sheiks/اسم الشيخ ثم أعد الطلب."
        )

    return when (call.name) {
        "get_library_overview" -> {
            hooks.onStatusUpdate("جارٍ قراءة ملخص المكتبة…")
            buildJsonObject {
                put("status", "ok")
                put("audioCount", allAudios.size)
                put("videoCount", allVideos.size)
                put("playlistCount", playlists.size)
                put("personFolderCount", folders.size)
                put("playlists", buildJsonArray {
                    playlists.take(25).forEach { pl ->
                        add(buildJsonObject {
                            put("id", pl.id)
                            put("name", pl.name)
                            put("itemCount", pl.items.size)
                            put("isSystem", pl.id == "fav_playlist" || pl.id == "downloads_playlist")
                        })
                    }
                })
                put("personFolders", buildJsonArray {
                    folders.take(25).forEach { f ->
                        add(buildJsonObject {
                            put("id", f.id)
                            put("name", f.name)
                            put("itemCount", f.itemIds.size)
                            put("source", f.matchSource.arabicLabel)
                        })
                    }
                })
                put("sampleAudios", buildJsonArray {
                    allAudios.take(8).forEach { a ->
                        add(buildJsonObject {
                            put("id", a.id)
                            put("title", a.title)
                            put("artist", a.artist)
                            put("durationSec", a.durationMs / 1000L)
                        })
                    }
                })
                put("sampleVideos", buildJsonArray {
                    allVideos.take(8).forEach { v ->
                        add(buildJsonObject {
                            put("id", v.id)
                            put("title", v.title)
                            put("channel", v.sourceChannel)
                            put("durationSec", v.durationMs / 1000L)
                        })
                    }
                })
            }
        }

        "search_media" -> {
            val query = args.argString("query").orEmpty().trim()
            val artistFilter = args.argString("artist").orEmpty().trim()
            val filterType = args.argString("mediaType")?.uppercase(Locale.ROOT) ?: "ALL"
            val minDurationSec = args.argInt("minDurationSec")?.toLong()
            val maxDurationSec = args.argInt("maxDurationSec")?.toLong()
            if (minDurationSec != null && minDurationSec < 0 ||
                maxDurationSec != null && maxDurationSec < 0
            ) {
                return errorJson("Duration filters must be zero or positive seconds.")
            }
            if (minDurationSec != null && maxDurationSec != null &&
                minDurationSec > maxDurationSec
            ) {
                return errorJson(
                    "minDurationSec ($minDurationSec) is greater than " +
                        "maxDurationSec ($maxDurationSec); swap or fix them."
                )
            }
            val limit = (args.argInt("limit") ?: SEARCH_MEDIA_DEFAULT_LIMIT)
                .coerceIn(1, SEARCH_MEDIA_MAX_LIMIT)
            val offset = (args.argInt("offset") ?: 0).coerceAtLeast(0)
            val sort = when (args.argString("sort")?.uppercase(Locale.ROOT)) {
                "TITLE" -> MediaSearchSort.TITLE
                "DURATION_DESC" -> MediaSearchSort.DURATION_DESC
                "DURATION_ASC" -> MediaSearchSort.DURATION_ASC
                else -> MediaSearchSort.RECENT
            }
            hooks.onStatusUpdate(
                if (query.isBlank()) "جارٍ استعراض المكتبة…" else "جارٍ البحث عن «$query»…"
            )
            val page = searchMediaPage(
                audios = allAudios,
                videos = allVideos,
                query = query,
                mediaType = filterType,
                minDurationSec = minDurationSec,
                maxDurationSec = maxDurationSec,
                limit = limit,
                offset = offset,
                sort = sort,
                artist = artistFilter
            )
            if (page.items.isNotEmpty()) {
                hooks.onEmitMessage(
                    OrganizerChatMessage.SearchResultsCard(
                        query = query,
                        results = page.items.map { item ->
                            MediaSearchPreviewItem(
                                id = item.id,
                                mediaType = item.mediaType,
                                title = item.title,
                                subtitle = when (item.mediaType) {
                                    MediaType.AUDIO -> item.artist.ifBlank { item.album.ifBlank { "صوت" } }
                                    MediaType.VIDEO -> item.sourceChannel.ifBlank { item.artistOrDesc.ifBlank { "فيديو" } }
                                },
                                durationMs = item.durationMs,
                                isFavorite = item.isFavorite
                            )
                        }
                    )
                )
            }
            buildJsonObject {
                put("status", "ok")
                put("total", page.total)
                put("returned", page.items.size)
                put("count", page.items.size)
                put("offset", page.offset)
                put("limit", page.limit)
                put("hasMore", page.hasMore)
                page.nextOffset?.let { put("nextOffset", it) }
                put(
                    "note",
                    if (page.hasMore) {
                        "More results exist: call search_media again with " +
                            "offset=${page.nextOffset} and the same filters. " +
                            "Do not claim you saw the whole library."
                    } else {
                        "This is the last page for these filters."
                    }
                )
                put("items", buildJsonArray {
                    page.items.forEach { item ->
                        add(buildJsonObject {
                            put("id", item.id)
                            put("mediaType", item.mediaType.name)
                            put("title", item.title)
                            put("artist", item.artist)
                            put("album", item.album)
                            put("description", item.artistOrDesc.take(120))
                            put("channel", item.sourceChannel)
                            put("durationSec", item.durationMs / 1000L)
                            put("isFavorite", item.isFavorite)
                        })
                    }
                })
            }
        }

        "play_media" -> {
            val targetType = args.argString("targetType")?.uppercase(Locale.ROOT)
            val id = args.argString("id").orEmpty()
            hooks.onStatusUpdate("جارٍ بدء التشغيل…")
            when (targetType) {
                "AUDIO" -> {
                    val audio = allAudios.firstOrNull { it.id == id }
                        ?: return errorJson("Audio track not found for id: $id")
                    mediaViewModel.playAudio(audio)
                    hooks.onEmitMessage(
                        OrganizerChatMessage.ToolResultCard(
                            title = "بدأ تشغيل الصوت",
                            subtitle = audio.title
                        )
                    )
                    buildJsonObject {
                        put("status", "ok")
                        put("played", audio.title)
                    }
                }
                "VIDEO" -> {
                    val video = allVideos.firstOrNull { it.id == id }
                        ?: return errorJson("Video not found for id: $id")
                    mediaViewModel.playVideo(video)
                    hooks.onEmitMessage(
                        OrganizerChatMessage.ToolResultCard(
                            title = "بدأ تشغيل الفيديو",
                            subtitle = video.title
                        )
                    )
                    buildJsonObject {
                        put("status", "ok")
                        put("played", video.title)
                    }
                }
                "PLAYLIST" -> {
                    val pl = playlists.firstOrNull { it.id == id }
                        ?: return errorJson("Playlist not found for id: $id")
                    if (pl.items.isEmpty()) return errorJson("Playlist '${pl.name}' is empty.")
                    mediaViewModel.playPlaylistFromStart(pl.id)
                    hooks.onEmitMessage(
                        OrganizerChatMessage.ToolResultCard(
                            title = "بدأ تشغيل القائمة",
                            subtitle = "${pl.name} (${pl.items.size} عنصر)"
                        )
                    )
                    buildJsonObject {
                        put("status", "ok")
                        put("played", pl.name)
                        put("itemCount", pl.items.size)
                    }
                }
                else -> errorJson("Unsupported targetType: $targetType")
            }
        }

        "sort_audio_by_speaker" -> {
            val requestedSamples = args.argBool("includeAudioSamples")
            val useSamples = resolveIncludeAudioSamples(
                requested = requestedSamples,
                userConsent = hooks.getIncludeAudioSamples()
            )
            val minDurationSec = args.argInt("minDurationSec")?.toLong()
            val maxDurationSec = args.argInt("maxDurationSec")?.toLong()
            val audioIds = args.argStringList("audioIds").distinct()
            if (minDurationSec != null && minDurationSec < 0 ||
                maxDurationSec != null && maxDurationSec < 0
            ) {
                return errorJson("Duration filters must be zero or positive seconds.")
            }
            if (minDurationSec != null && maxDurationSec != null &&
                minDurationSec > maxDurationSec
            ) {
                return errorJson(
                    "minDurationSec ($minDurationSec) is greater than " +
                        "maxDurationSec ($maxDurationSec); swap or fix them."
                )
            }
            hooks.onStatusUpdate(
                when {
                    audioIds.isNotEmpty() ->
                        "جارٍ فرز ${audioIds.size} مقطعاً محدداً حسب المتحدث…"
                    minDurationSec != null ->
                        "جارٍ فرز المقاطع الأطول من ${minDurationSec / 60} دقيقة حسب المتحدث…"
                    useSamples -> "جارٍ فرز المكتبة بالبيانات والعينات الصوتية…"
                    else -> "جارٍ فرز المكتبة حسب البيانات…"
                }
            )
            val summary = hooks.onRunSpeakerSort(
                SpeakerSortRequest(
                    includeSamples = useSamples,
                    minDurationSec = minDurationSec,
                    maxDurationSec = maxDurationSec,
                    audioIds = audioIds
                )
            )
            if (summary.error != null) {
                hooks.onEmitMessage(
                    OrganizerChatMessage.ToolResultCard(
                        title = "تعذّر فرز الأصوات",
                        subtitle = summary.error +
                            (summary.errorHint?.let { " $it" } ?: ""),
                        isSuccess = false
                    )
                )
                return buildJsonObject {
                    put("status", "error")
                    put("error", summary.error)
                    summary.errorCode?.let { put("errorCode", it) }
                    summary.errorHint?.let { put("hint", it) }
                    put("retryable", summary.retryable)
                    put("processedCount", summary.processedCount)
                    put("remainingCount", summary.remainingCount)
                    put("totalSelected", summary.totalSelected)
                    put(
                        "note",
                        "Tell the user this exact reason and next step. " +
                            "Finished batches are saved and resumable; do not claim success."
                    )
                }
            }
            hooks.onEmitMessage(
                OrganizerChatMessage.ToolResultCard(
                    title = "اكتمل فرز الأصوات",
                    subtitle = summary.message
                )
            )
            buildJsonObject {
                put("status", "ok")
                put("sortStatus", summary.status)
                put("includeAudioSamples", useSamples)
                if (requestedSamples == true && !useSamples) {
                    put(
                        "note",
                        "Audio samples were NOT uploaded: the user has not enabled " +
                            "the include-audio-samples consent switch. Sorting used metadata only."
                    )
                }
                put("folderCount", summary.folderCount)
                put("assignedCount", summary.assignedCount)
                put("unassignedCount", summary.unassignedCount)
                put("totalSelected", summary.totalSelected)
                put("processedCount", summary.processedCount)
                put("remainingCount", summary.remainingCount)
                put("geminiRequests", summary.geminiRequests)
                put("localCount", summary.localCount)
                put("excludedByDuration", summary.excludedByDuration)
                if (summary.missingIds.isNotEmpty()) {
                    put("missingIds", buildJsonArray {
                        summary.missingIds.forEach { add(JsonPrimitive(it)) }
                    })
                }
                put("message", summary.message)
                put("folders", buildJsonArray {
                    hooks.getFolders().take(50).forEach { f ->
                        add(buildJsonObject {
                            put("id", f.id)
                            put("name", f.name)
                            put("itemCount", f.itemIds.size)
                        })
                    }
                })
            }
        }

        "create_playlist" -> {
            val name = args.argString("name").orEmpty().trim()
            val description = args.argString("description").orEmpty().trim()
            if (name.isBlank()) return errorJson("Playlist name cannot be empty.")
            hooks.onStatusUpdate("جارٍ إنشاء قائمة «$name»…")
            val created = mediaViewModel.createPlaylist(name, description)
                ?: return errorJson("Could not create playlist with name '$name'.")

            val audioIds = args.argStringList("audioIds").toSet()
            val videoIds = args.argStringList("videoIds").toSet()
            val matchedItems = buildList {
                if (audioIds.isNotEmpty()) addAll(allAudios.filter { it.id in audioIds })
                if (videoIds.isNotEmpty()) addAll(allVideos.filter { it.id in videoIds })
            }
            val addedCount = if (matchedItems.isNotEmpty()) {
                mediaViewModel.addItemsToPlaylist(created.id, matchedItems)
            } else {
                0
            }

            hooks.onEmitMessage(
                OrganizerChatMessage.ToolResultCard(
                    title = "تم إنشاء قائمة التشغيل",
                    subtitle = if (addedCount > 0) "${created.name} • $addedCount عنصر" else "${created.name} (فارغة)"
                )
            )
            buildJsonObject {
                put("status", "ok")
                put("playlistId", created.id)
                put("name", created.name)
                put("addedCount", addedCount)
            }
        }

        "create_person_folder" -> {
            val name = args.argString("name").orEmpty().trim()
            if (name.isBlank()) return errorJson("Folder name cannot be empty.")
            hooks.onStatusUpdate("جارٍ إنشاء مجلد «$name»…")
            val folder = hooks.onCreatePersonFolder(name)
                ?: return errorJson("Could not create folder '$name'.")
            hooks.onEmitMessage(
                OrganizerChatMessage.ToolResultCard(
                    title = "تم إنشاء مجلد شخص",
                    subtitle = folder.name
                )
            )
            buildJsonObject {
                put("status", "ok")
                put("folderId", folder.id)
                put("name", folder.name)
            }
        }

        "rename_playlist" -> {
            val plId = args.argString("playlistId").orEmpty()
            val newName = args.argString("newName").orEmpty().trim()
            val pl = playlists.firstOrNull { it.id == plId }
                ?: return errorJson("Playlist not found: $plId")
            if (pl.id == "fav_playlist" || pl.id == "downloads_playlist") {
                return errorJson("System playlists cannot be renamed.")
            }
            if (newName.isBlank()) return errorJson("New playlist name cannot be empty.")
            awaitingConfirmation(
                PendingToolAction(
                    title = "إعادة تسمية قائمة تشغيل",
                    description = "من «${pl.name}» إلى «$newName»",
                    badgeLabel = "تعديل",
                    mutation = OrganizerMutation.RenamePlaylist(pl.id, pl.name, newName)
                )
            )
        }

        "delete_playlist" -> {
            val plId = args.argString("playlistId").orEmpty()
            val pl = playlists.firstOrNull { it.id == plId }
                ?: return errorJson("Playlist not found: $plId")
            if (pl.id == "fav_playlist" || pl.id == "downloads_playlist") {
                return errorJson("System playlists cannot be deleted.")
            }
            awaitingConfirmation(
                PendingToolAction(
                    title = "حذف قائمة تشغيل",
                    description = "سيتم حذف «${pl.name}» (${pl.items.size} عنصر) نهائياً من قوائم التشغيل.",
                    badgeLabel = "حذف",
                    isDestructive = true,
                    mutation = OrganizerMutation.DeletePlaylist(pl.id, pl.name, pl.items.size)
                )
            )
        }

        "add_to_playlist" -> {
            val plId = args.argString("playlistId").orEmpty()
            val mediaType = parseMediaType(args.argString("mediaType"))
                ?: return errorJson("Invalid mediaType.")
            val itemIds = args.argStringList("itemIds").distinct()
            val pl = playlists.firstOrNull { it.id == plId }
                ?: return errorJson("Playlist not found: $plId")
            val items = itemIds.mapNotNull { findMedia(mediaType, it) }
            if (items.isEmpty()) return errorJson("No matching media items found to add.")
            val titlesPreview = items.take(3).joinToString("، ") { it.title } +
                if (items.size > 3) " (+${items.size - 3})" else ""
            awaitingConfirmation(
                PendingToolAction(
                    title = "إضافة إلى قائمة تشغيل",
                    description = "إضافة ${items.size} عنصر إلى «${pl.name}»: $titlesPreview",
                    badgeLabel = "نقل/إضافة",
                    mutation = OrganizerMutation.AddToPlaylist(
                        playlistId = pl.id,
                        playlistName = pl.name,
                        mediaType = mediaType,
                        itemIds = items.map { it.id },
                        itemTitles = items.map { it.title }
                    )
                )
            )
        }

        "remove_from_playlist" -> {
            val plId = args.argString("playlistId").orEmpty()
            val mediaType = parseMediaType(args.argString("mediaType"))
                ?: return errorJson("Invalid mediaType.")
            val itemId = args.argString("itemId").orEmpty()
            val pl = playlists.firstOrNull { it.id == plId }
                ?: return errorJson("Playlist not found: $plId")
            val item = pl.items.firstOrNull { it.id == itemId && it.mediaType == mediaType }
                ?: return errorJson("Item not found inside playlist '${pl.name}'.")
            awaitingConfirmation(
                PendingToolAction(
                    title = "إزالة من قائمة تشغيل",
                    description = "إزالة «${item.title}» من قائمة «${pl.name}».",
                    badgeLabel = "إزالة",
                    isDestructive = true,
                    mutation = OrganizerMutation.RemoveFromPlaylist(
                        playlistId = pl.id,
                        playlistName = pl.name,
                        mediaType = mediaType,
                        itemId = item.id,
                        itemTitle = item.title
                    )
                )
            )
        }

        "rename_person_folder" -> {
            val folderId = args.argString("folderId").orEmpty()
            val newName = args.argString("newName").orEmpty().trim()
            val folder = folders.firstOrNull { it.id == folderId }
                ?: return errorJson("Person folder not found: $folderId")
            if (newName.isBlank()) return errorJson("New folder name cannot be empty.")
            awaitingConfirmation(
                PendingToolAction(
                    title = "إعادة تسمية مجلد شخص",
                    description = "من «${folder.name}» إلى «$newName»",
                    badgeLabel = "تعديل",
                    mutation = OrganizerMutation.RenamePersonFolder(folder.id, folder.name, newName)
                )
            )
        }

        "delete_person_folder" -> {
            val folderId = args.argString("folderId").orEmpty()
            val folder = folders.firstOrNull { it.id == folderId }
                ?: return errorJson("Person folder not found: $folderId")
            awaitingConfirmation(
                PendingToolAction(
                    title = "حذف مجلد شخص",
                    description = "سيتم حذف مجلد «${folder.name}» (${folder.itemIds.size} صوت) دون حذف الملفات الأصلية.",
                    badgeLabel = "حذف",
                    isDestructive = true,
                    mutation = OrganizerMutation.DeletePersonFolder(folder.id, folder.name, folder.itemIds.size)
                )
            )
        }

        "move_audio_to_person_folder" -> {
            val itemId = args.argString("itemId").orEmpty()
            val targetFolderId = args.argString("targetFolderId").orEmpty()
            val audio = allAudios.firstOrNull { it.id == itemId }
                ?: return errorJson("Audio track not found: $itemId")
            val target = folders.firstOrNull { it.id == targetFolderId }
                ?: return errorJson("Target person folder not found: $targetFolderId")
            val source = folders.firstOrNull { itemId in it.itemIds }
            awaitingConfirmation(
                PendingToolAction(
                    title = "نقل مقطع صوتي",
                    description = buildString {
                        append("نقل «${audio.title}» إلى مجلد «${target.name}»")
                        if (source != null) append(" (من «${source.name}»)")
                    },
                    badgeLabel = "نقل",
                    mutation = OrganizerMutation.MoveAudioToPersonFolder(
                        itemId = audio.id,
                        itemTitle = audio.title,
                        sourceFolderName = source?.name,
                        targetFolderId = target.id,
                        targetFolderName = target.name
                    )
                )
            )
        }

        "move_audios_to_person_folder" -> {
            val itemIds = args.argStringList("itemIds")
            val targetFolderId = args.argString("targetFolderId").orEmpty()
            val target = folders.firstOrNull { it.id == targetFolderId }
                ?: return errorJson("Target person folder not found: $targetFolderId")
            if (itemIds.isEmpty()) {
                return errorJson("itemIds is empty; pass at least one exact media ID from search_media.")
            }
            if (itemIds.size > BULK_MOVE_MAX_ITEMS) {
                return errorJson(
                    "Too many items (${itemIds.size}); split into batches of at most $BULK_MOVE_MAX_ITEMS."
                )
            }
            val byId = (allAudios + allVideos).associateBy { it.id }
            val distinctIds = itemIds.distinct()
            val valid = distinctIds.mapNotNull { byId[it] }
            val missing = distinctIds.filter { it !in byId }
            val duplicates = itemIds.size - distinctIds.size
            val alreadyThere = valid.count { it.id in target.itemIds }
            if (valid.isEmpty()) {
                return errorJson(
                    "None of the ${distinctIds.size} itemIds exist in the library; " +
                        "search again for exact IDs."
                )
            }
            val titlesPreview = valid.take(3).joinToString("، ") { it.title } +
                if (valid.size > 3) " (+${valid.size - 3})" else ""
            awaitingConfirmation(
                PendingToolAction(
                    title = "نقل جماعي إلى مجلد شخص",
                    description = buildString {
                        append("نقل ${valid.size} مقطعاً إلى مجلد «${target.name}»: $titlesPreview")
                        if (alreadyThere > 0) append(" • $alreadyThere موجود فيه أصلاً")
                        if (missing.isNotEmpty()) {
                            append(" • ${missing.size} معرّف غير موجود سيُتخطى")
                        }
                        if (duplicates > 0) append(" • $duplicates مكرر في الطلب سيُدمج")
                    },
                    badgeLabel = "نقل جماعي",
                    mutation = OrganizerMutation.MoveAudiosToPersonFolder(
                        itemIds = valid.map { it.id },
                        itemTitles = valid.map { it.title },
                        targetFolderId = target.id,
                        targetFolderName = target.name
                    )
                )
            )
        }

        "edit_media_tags" -> {
            val mediaType = parseMediaType(args.argString("mediaType"))
                ?: return errorJson("Invalid mediaType.")
            val itemId = args.argString("itemId").orEmpty()
            val item = findMedia(mediaType, itemId)
                ?: return errorJson("Media item not found: $itemId")
            val newTitle = args.argString("newTitle")?.trim().takeUnless { it.isNullOrBlank() } ?: item.title
            val newArtist = args.argString("newArtist")?.trim()
            val newAlbum = args.argString("newAlbum")?.trim()
            val newDescription = args.argString("newDescription")?.trim()
            val details = buildList {
                if (newTitle != item.title) add("العنوان: «$newTitle»")
                if (mediaType == MediaType.AUDIO && newArtist != null) add("الفنان: «$newArtist»")
                if (mediaType == MediaType.AUDIO && newAlbum != null) add("الألبوم: «$newAlbum»")
                if (mediaType == MediaType.VIDEO && newDescription != null) add("الوصف: «$newDescription»")
            }.ifEmpty { listOf("العنوان: «$newTitle»") }.joinToString(" • ")

            awaitingConfirmation(
                PendingToolAction(
                    title = "تعديل وسوم ${if (mediaType == MediaType.AUDIO) "الصوت" else "الفيديو"}",
                    description = "«${item.title}» ← $details",
                    badgeLabel = "تحرير وسوم",
                    mutation = OrganizerMutation.EditMediaTags(
                        mediaType = mediaType,
                        itemId = item.id,
                        currentTitle = item.title,
                        newTitle = newTitle,
                        newArtist = newArtist,
                        newAlbum = newAlbum,
                        newDescription = newDescription
                    )
                )
            )
        }

        "set_favorite" -> {
            val mediaType = parseMediaType(args.argString("mediaType"))
                ?: return errorJson("Invalid mediaType.")
            val itemId = args.argString("itemId").orEmpty()
            val isFav = args.argBool("isFavorite")
                ?: return errorJson("Missing isFavorite boolean.")
            val item = findMedia(mediaType, itemId)
                ?: return errorJson("Media item not found: $itemId")
            awaitingConfirmation(
                PendingToolAction(
                    title = if (isFav) "إضافة إلى المفضلة" else "إزالة من المفضلة",
                    description = "«${item.title}»",
                    badgeLabel = if (isFav) "مفضلة" else "إزالة مفضلة",
                    mutation = OrganizerMutation.SetFavorite(
                        mediaType = mediaType,
                        itemId = item.id,
                        itemTitle = item.title,
                        isFavorite = isFav
                    )
                )
            )
        }

        "find_duplicates" -> {
            val filterType = args.argString("mediaType")?.uppercase(Locale.ROOT) ?: "ALL"
            hooks.onStatusUpdate("جارٍ فحص الملفات المكررة…")
            val candidates = buildList {
                if (filterType == "ALL" || filterType == "AUDIO") addAll(allAudios)
                if (filterType == "ALL" || filterType == "VIDEO") addAll(allVideos)
            }
            val groups = candidates
                .groupBy { item ->
                    val normalizedTitle = item.title
                        .lowercase(Locale.ROOT)
                        .replace(Regex("[\\s\\-_•]+"), " ")
                        .trim()
                    val durBucket = item.durationMs / 2000L
                    "${item.mediaType.name}|$normalizedTitle|$durBucket"
                }
                .values
                .filter { it.size > 1 }
                .take(15)

            val totalExtras = groups.sumOf { it.size - 1 }
            hooks.onEmitMessage(
                OrganizerChatMessage.ToolResultCard(
                    title = if (groups.isEmpty()) "مكتبتك نظيفة من التكرار" else "تم العثور على $totalExtras ملف مكرر",
                    subtitle = if (groups.isEmpty()) {
                        "لم يُرصد تطابق متكرر بين الملفات المفحوصة."
                    } else {
                        groups.take(3).joinToString(" • ") { "${it.first().title} (×${it.size})" }
                    },
                    isSuccess = true
                )
            )
            buildJsonObject {
                put("status", "ok")
                put("duplicateGroupCount", groups.size)
                put("extraItemCount", totalExtras)
                put("groups", buildJsonArray {
                    groups.forEach { list ->
                        add(buildJsonObject {
                            put("title", list.first().title)
                            put("mediaType", list.first().mediaType.name)
                            put("count", list.size)
                            put("ids", buildJsonArray { list.forEach { add(JsonPrimitive(it.id)) } })
                        })
                    }
                })
            }
        }

        "clean_empty_person_folders" -> {
            hooks.onStatusUpdate("جارٍ فحص المجلدات الفارغة…")
            val emptyFolders = folders.filter { it.itemIds.isEmpty() }
            if (emptyFolders.isEmpty()) {
                hooks.onEmitMessage(
                    OrganizerChatMessage.ToolResultCard(
                        title = "لا توجد مجلدات فارغة",
                        subtitle = "جميع مجلدات الأشخاص تحتوي على مقاطع صوتية."
                    )
                )
                return buildJsonObject {
                    put("status", "ok")
                    put("emptyCount", 0)
                    put("note", "No empty person folders found.")
                }
            }
            val namesPreview = emptyFolders.take(4).joinToString("، ") { it.name } +
                if (emptyFolders.size > 4) " (+${emptyFolders.size - 4})" else ""
            awaitingConfirmation(
                PendingToolAction(
                    title = "حذف المجلدات الفارغة",
                    description = "سيتم حذف ${emptyFolders.size} مجلد فارغ: $namesPreview",
                    badgeLabel = "تنظيف",
                    isDestructive = true,
                    mutation = OrganizerMutation.DeleteEmptyFolders(
                        folderIds = emptyFolders.map { it.id },
                        folderNames = emptyFolders.map { it.name }
                    )
                )
            )
        }

        // ----------------------------------------------------------
        // أدوات ملفات فيزيائية: تحقق مسار أولاً، ثم بطاقة تأكيد
        // واحدة واضحة بالعدد قبل أي لمس للتخزين.
        // ----------------------------------------------------------

        "create_device_folder" -> {
            val validated = validateDeviceRelativePath(
                args.argString("path").orEmpty()
            )
            if (validated is DevicePathResult.Rejected) {
                return pathErrorJson(validated)
            }
            val path = (validated as DevicePathResult.Ok).relativePath
            val inspection = hooks.fileEngine?.let { engine ->
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    engine.inspectFolder(path)
                }
            }
            if (inspection?.exists == true && inspection.isDirectory) {
                return buildJsonObject {
                    put("status", "ok")
                    put("path", path)
                    put("alreadyExists", true)
                    put("note", "Folder already exists on storage; nothing created.")
                }
            }
            awaitingConfirmation(
                PendingToolAction(
                    title = "إنشاء مجلد حقيقي على الهاتف",
                    description = "إنشاء «$path» مجلداً فعلياً يظهر في مدير ملفات الهاتف." +
                        if (!hooks.hasAllFilesAccess()) {
                            " تنبيه: وصول «جميع الملفات» غير مفعّل فقد يُرفض الإنشاء؛ فعّله من قسم حالات واتساب."
                        } else {
                            ""
                        },
                    badgeLabel = "ملفات",
                    mutation = OrganizerMutation.CreateDeviceFolder(path)
                )
            )
        }

        "delete_device_folder" -> {
            val validated = validateDeviceRelativePath(
                args.argString("path").orEmpty(), requireSubfolder = true
            )
            if (validated is DevicePathResult.Rejected) {
                return pathErrorJson(validated)
            }
            val path = (validated as DevicePathResult.Ok).relativePath
            val permanent = args.argBool("permanent") == true
            val engine = hooks.fileEngine
                ?: return classifiedErrorJson(
                    "engine_unavailable", "محرك ملفات التخزين غير متاح الآن.",
                    "أعد فتح المنظّم وحاول مجدداً."
                )
            val inspection = kotlinx.coroutines.withContext(
                kotlinx.coroutines.Dispatchers.IO
            ) { engine.inspectFolder(path) }
            if (!inspection.exists || !inspection.isDirectory) {
                val (msg, hint) = deviceFileError("not_found")
                return classifiedErrorJson("not_found", "المجلد «$path» $msg", hint)
            }
            val sizeMb = inspection.totalBytes / (1024.0 * 1024.0)
            awaitingConfirmation(
                PendingToolAction(
                    title = if (permanent) {
                        "حذف مجلد حقيقي نهائياً"
                    } else {
                        "حذف مجلد حقيقي إلى سلة التطبيق"
                    },
                    description = buildString {
                        append(
                            "المجلد «$path» يحوي ${inspection.fileCount} ملفاً " +
                                "(${String.format(Locale.ROOT, "%.1f", sizeMb)} ميغابايت). "
                        )
                        if (permanent) {
                            append(
                                "سيُحذف نهائياً بمحتوياته كلها ولا يمكن التراجع. " +
                                    "تأكد أن العدد هو ما تقصده قبل التأكيد."
                            )
                        } else {
                            append(
                                "سيُنقل بمحتوياته إلى سلة التطبيق: يختفي من مدير " +
                                    "الملفات والمكتبة، ويمكن التراجع عنه، ويُحذف " +
                                    "نهائياً بعد $FILE_TRASH_RETENTION_DAYS أيام."
                            )
                        }
                    },
                    badgeLabel = "حذف ملفات",
                    isDestructive = true,
                    mutation = OrganizerMutation.DeleteDeviceFolder(
                        relativePath = path,
                        fileCount = inspection.fileCount,
                        totalBytes = inspection.totalBytes,
                        permanent = permanent
                    )
                )
            )
        }

        "move_file_to_folder", "move_file_to_directory", "copy_file" -> {
            val copy = call.name == "copy_file"
            val itemId = args.argString("itemId").orEmpty()
            val item = (allAudios + allVideos).firstOrNull { it.id == itemId }
                ?: return classifiedErrorJson(
                    "not_found", "العنصر $itemId غير موجود في المكتبة.",
                    "ابحث أولاً بـ search_media ومرّر معرّفاً حقيقياً."
                )
            val validated = validateDeviceRelativePath(
                args.argString("destinationPath").orEmpty()
            )
            if (validated is DevicePathResult.Rejected) {
                return pathErrorJson(validated)
            }
            val dest = (validated as DevicePathResult.Ok).relativePath
            awaitingConfirmation(
                PendingToolAction(
                    title = if (copy) "نسخ ملف فعلياً" else "نقل ملف فعلياً",
                    description = buildString {
                        append(
                            "${if (copy) "نسخ" else "نقل"} «${item.title}» " +
                                "(${if (item.mediaType == MediaType.VIDEO) "فيديو" else "صوت"}) " +
                                "من مساره الأصلي إلى المجلد الحقيقي «$dest» على التخزين، " +
                                "وتحديث MediaStore. "
                        )
                        append(
                            "إن وُجد ملف بالاسم نفسه في الوجهة أخذ المنقول لاحقة " +
                                "رقمية دون كتابة فوق الموجود، ويمكن التراجع بعد التنفيذ."
                        )
                        if (!hooks.hasAllFilesAccess()) {
                            append(
                                " وصول «جميع الملفات» غير مفعّل: ينجح فقط لملفات " +
                                    "أنشأها التطبيق عبر MediaStore، وإلا ظهر سبب واضح."
                            )
                        }
                    },
                    badgeLabel = if (copy) "نسخ ملف" else "نقل ملف",
                    mutation = OrganizerMutation.MoveOrCopyFileToFolder(
                        itemId = item.id,
                        itemTitle = item.title,
                        mediaType = item.mediaType,
                        destRelativePath = dest,
                        copy = copy
                    )
                )
            )
        }

        "rename_device_folder" -> {
            val validated = validateDeviceRelativePath(
                args.argString("path").orEmpty(), requireSubfolder = true
            )
            if (validated is DevicePathResult.Rejected) {
                return pathErrorJson(validated)
            }
            val path = (validated as DevicePathResult.Ok).relativePath
            val nameValidated = validateDeviceName(
                args.argString("newName").orEmpty()
            )
            if (nameValidated is DevicePathResult.Rejected) {
                return pathErrorJson(nameValidated)
            }
            val newName = (nameValidated as DevicePathResult.Ok).relativePath
            awaitingConfirmation(
                PendingToolAction(
                    title = "إعادة تسمية مجلد حقيقي",
                    description = "إعادة تسمية «$path» على التخزين إلى «$newName» " +
                        "وتحديث MediaStore لمحتوياته. إن كان الاسم مشغولاً أخذ " +
                        "لاحقة رقمية دون كتابة فوق موجود، ويمكن التراجع.",
                    badgeLabel = "ملفات",
                    mutation = OrganizerMutation.RenameDeviceFolder(path, newName)
                )
            )
        }

        "rename_file" -> {
            val itemId = args.argString("itemId").orEmpty()
            val item = (allAudios + allVideos).firstOrNull { it.id == itemId }
                ?: return classifiedErrorJson(
                    "not_found", "العنصر $itemId غير موجود في المكتبة.",
                    "ابحث أولاً بـ search_media ومرّر معرّفاً حقيقياً."
                )
            val nameValidated = validateDeviceName(
                args.argString("newName").orEmpty()
            )
            if (nameValidated is DevicePathResult.Rejected) {
                return pathErrorJson(nameValidated)
            }
            val newName = (nameValidated as DevicePathResult.Ok).relativePath
            awaitingConfirmation(
                PendingToolAction(
                    title = "إعادة تسمية ملف فعلياً",
                    description = "إعادة تسمية ملف «${item.title}» على التخزين إلى " +
                        "«$newName» (يُحفظ الامتداد إن لم تكتبه) وتحديث MediaStore. " +
                        "إن كان الاسم مشغولاً أخذ لاحقة رقمية، ويمكن التراجع.",
                    badgeLabel = "ملفات",
                    mutation = OrganizerMutation.RenameDeviceFile(
                        itemId = item.id,
                        itemTitle = item.title,
                        mediaType = item.mediaType,
                        newName = newName
                    )
                )
            )
        }

        "delete_person_folders" -> {
            val folderIds = args.argStringList("folderIds")
            if (folderIds.isEmpty()) {
                return classifiedErrorJson(
                    "empty_folder_ids", "قائمة folderIds فارغة.",
                    "مرّر معرّفات مجلدات حقيقية من get_library_overview."
                )
            }
            if (folderIds.size > BULK_DELETE_MAX_FOLDERS) {
                return classifiedErrorJson(
                    "too_many_folders",
                    "عدد المجلدات ${folderIds.size} يتجاوز الحد $BULK_DELETE_MAX_FOLDERS.",
                    "قسّم الحذف إلى دفعات أصغر."
                )
            }
            val plan = planBulkPersonFolderDelete(folders, folderIds)
            if (plan.deleteCount == 0) {
                return classifiedErrorJson(
                    "not_found",
                    "لا مجلد من المعرّفات الممررة موجود (${plan.notFoundCount} غير موجود).",
                    "حدّث القائمة بـ get_library_overview ومرّر معرّفات حقيقية."
                )
            }
            val namesPreview = plan.outcomes
                .filter { it.status == BulkFolderDeleteStatus.WILL_DELETE }
                .take(5)
                .joinToString("، ") { "«${it.folderName}» (${it.itemCount})" } +
                if (plan.deleteCount > 5) " (+${plan.deleteCount - 5})" else ""
            awaitingConfirmation(
                PendingToolAction(
                    title = "حذف ${plan.deleteCount} مجلد شخص دفعة واحدة",
                    description = buildString {
                        append(
                            "حذف ${plan.deleteCount} مجلداً بمجموع ${plan.totalItems} مقطعاً: " +
                                "$namesPreview. "
                        )
                        append(
                            "الحذف لمجلدات التطبيق فقط ولا يمس الملفات الأصلية، " +
                                "ويمكن التراجع عن الدفعة."
                        )
                        if (plan.notFoundCount > 0) {
                            append(" ${plan.notFoundCount} معرّف غير موجود سيُتخطى.")
                        }
                        if (plan.duplicateCount > 0) {
                            append(" ${plan.duplicateCount} مكرر في الطلب دُمج.")
                        }
                    },
                    badgeLabel = "حذف جماعي",
                    isDestructive = true,
                    mutation = OrganizerMutation.DeletePersonFolders(
                        folderIds = plan.outcomes
                            .filter {
                                it.status == BulkFolderDeleteStatus.WILL_DELETE
                            }
                            .map { it.folderId },
                        folderNames = plan.outcomes
                            .filter {
                                it.status == BulkFolderDeleteStatus.WILL_DELETE
                            }
                            .map { it.folderName.orEmpty() },
                        totalItems = plan.totalItems
                    )
                )
            )
        }

        "clean_non_scholar_folders" -> {
            hooks.onStatusUpdate("جارٍ فحص مجلدات لا تمثل علماء…")
            val candidates = findNonScholarFolders(folders)
            if (candidates.isEmpty()) {
                hooks.onEmitMessage(
                    OrganizerChatMessage.ToolResultCard(
                        title = "لا مجلدات غير علماء",
                        subtitle = "كل مجلدات الأشخاص تبدو أسماء علماء/شيوخ أو يدوية."
                    )
                )
                return buildJsonObject {
                    put("status", "ok")
                    put("candidateCount", 0)
                    put("note", "No non-scholar folder candidates; nothing deleted.")
                }
            }
            val preview = candidates.take(5).joinToString("، ") {
                "«${it.folderName}» (${it.itemCount})"
            } + if (candidates.size > 5) " (+${candidates.size - 5})" else ""
            val totalItems = candidates.sumOf { it.itemCount }
            awaitingConfirmation(
                PendingToolAction(
                    title = "تنظيف ${candidates.size} مجلداً لا يمثل علماء",
                    description = buildString {
                        append(
                            "رُصد ${candidates.size} مجلداً يبدو قنوات/منصات/أسماء " +
                                "عشوائية بمجموع $totalItems مقطعاً: $preview. "
                        )
                        append(
                            "أسباب الترشيح: " +
                                candidates.take(3).joinToString("؛ ") {
                                    "«${it.folderName}» ${it.reasonArabic}"
                                } +
                                ". الحذف لمجلدات التطبيق فقط دون الملفات الأصلية، " +
                                "والمجلدات اليدوية مستثناة، ويمكن التراجع. " +
                                "راجع القائمة: ما بدا اسم عالم عندك ألغِ العملية."
                        )
                    },
                    badgeLabel = "تنظيف",
                    isDestructive = true,
                    mutation = OrganizerMutation.DeletePersonFolders(
                        folderIds = candidates.map { it.folderId },
                        folderNames = candidates.map { it.folderName },
                        totalItems = totalItems,
                        reasonLabel = "غير علماء"
                    )
                )
            )
        }

        "undo_last_file_operation" -> {
            val engine = hooks.fileEngine
                ?: return classifiedErrorJson(
                    "engine_unavailable", "محرك ملفات التخزين غير متاح الآن.",
                    "أعد فتح المنظّم وحاول مجدداً."
                )
            val last = kotlinx.coroutines.withContext(
                kotlinx.coroutines.Dispatchers.IO
            ) { engine.lastUndoable() }
                ?: return classifiedErrorJson(
                    "nothing_to_undo",
                    "لا عملية ملفات قابلة للتراجع في السجل.",
                    "الحذف النهائي وحده لا يُستعاد؛ بقية العمليات تُسجَّل للتراجع."
                )
            awaitingConfirmation(
                PendingToolAction(
                    title = "التراجع عن آخر عملية ملفات",
                    description = "التراجع عن: ${last.descriptionArabic}. " +
                        "تُعاد الملفات/المجلدات إلى مواضعها الأصلية ويُحدَّث MediaStore.",
                    badgeLabel = "تراجع",
                    mutation = OrganizerMutation.UndoLastFileOperation(
                        last.descriptionArabic
                    )
                )
            )
        }

        else -> errorJson("Unknown tool: ${call.name}")
    }
}

/**
 * 3363: تنفيذ طفرة مؤكدة من المستخدم مع التحقق من وجود الهدف
 * لحظة التنفيذ (لا لحظة إنشاء البطاقة): هدف غائب أو رفض أو
 * نتيجة صفرية/جزئية = فشل صريح برسالة مفسَّرة، لا نجاح صامت.
 */
internal fun commitOrganizerMutation(
    mutation: OrganizerMutation,
    mediaViewModel: MediaPlayerViewModel,
    onRenamePersonFolder: (folderId: String, newName: String) -> Unit,
    onDeletePersonFolder: (folderId: String) -> Unit,
    onDeleteEmptyFolders: (folderIds: List<String>) -> Int,
    onMoveAudioToFolder: (itemId: String, targetFolderId: String) -> Unit,
    getFolders: () -> List<AiPersonFolder> = { emptyList() },
    onMoveAudiosToFolder: (itemIds: List<String>, targetFolderId: String) -> BulkMoveOutcome =
        { _, _ -> BulkMoveOutcome(emptyList(), emptyList(), emptyList()) },
    fileEngine: DeviceFileEngine? = null,
    onDeletePersonFolders: (folderIds: List<String>) ->
    BulkPersonFolderDeletePlan = {
        BulkPersonFolderDeletePlan(emptyList(), emptyList(), emptyList())
    }
): Result<String> {
    fun findMedia(mediaType: MediaType, id: String): MediaItemData? =
        if (mediaType == MediaType.AUDIO) {
            mediaViewModel.allAudios.value.firstOrNull { it.id == id }
        } else {
            mediaViewModel.allVideos.value.firstOrNull { it.id == id }
        }

    fun findPlaylist(id: String): Playlist? =
        mediaViewModel.playlists.value.firstOrNull { it.id == id }

    fun fail(message: String): Result<String> =
        Result.failure(IllegalStateException(message))

    return when (mutation) {
        is OrganizerMutation.RenamePlaylist -> {
            val playlist = findPlaylist(mutation.playlistId)
                ?: return fail("لم تعد قائمة «${mutation.currentName}» موجودة، فلم تُعد تسميتها.")
            if (playlist.id == "fav_playlist" || playlist.id == "downloads_playlist") {
                return fail("قوائم النظام لا تُعاد تسميتها.")
            }
            if (mutation.newName.isBlank()) return fail("الاسم الجديد فارغ، فلم تُعد تسمية القائمة.")
            mediaViewModel.renamePlaylist(mutation.playlistId, mutation.newName)
            val renamed = findPlaylist(mutation.playlistId)
            if (renamed?.name != mutation.newName.trim()) {
                fail("تعذّرت إعادة تسمية قائمة «${playlist.name}».")
            } else {
                Result.success("تمت إعادة تسمية القائمة إلى «${renamed.name}».")
            }
        }
        is OrganizerMutation.DeletePlaylist -> {
            val playlist = findPlaylist(mutation.playlistId)
                ?: return fail("لم تعد قائمة «${mutation.playlistName}» موجودة، فلم يُحذف شيء.")
            if (playlist.id == "fav_playlist" || playlist.id == "downloads_playlist") {
                return fail("قوائم النظام لا تُحذف.")
            }
            mediaViewModel.deletePlaylist(mutation.playlistId)
            if (findPlaylist(mutation.playlistId) != null) {
                fail("تعذّر حذف قائمة «${mutation.playlistName}».")
            } else {
                Result.success("تم حذف قائمة «${mutation.playlistName}».")
            }
        }
        is OrganizerMutation.AddToPlaylist -> {
            findPlaylist(mutation.playlistId)
                ?: return fail("لم تعد قائمة «${mutation.playlistName}» موجودة، فلم تُضف أي عناصر.")
            if (mutation.itemIds.isEmpty()) {
                return fail("لا عناصر مطلوبة للإضافة إلى «${mutation.playlistName}».")
            }
            val items = mutation.itemIds.map { findMedia(mutation.mediaType, it) }
            val missingCount = items.count { it == null }
            if (missingCount > 0) {
                // لا إضافة جزئية صامتة: غياب أي عنصر يوقف الكل قبل أي تعديل.
                return fail(
                    "$missingCount من ${mutation.itemIds.size} عنصر لم يعد موجوداً في المكتبة، " +
                        "فلم تُضف أي عناصر إلى «${mutation.playlistName}»."
                )
            }
            val present = items.filterNotNull()
            val added = mediaViewModel.addItemsToPlaylist(mutation.playlistId, present)
            when {
                added == present.size ->
                    Result.success("تمت إضافة $added عنصر إلى «${mutation.playlistName}».")
                added == 0 ->
                    fail(
                        "لم تُضف أي عناصر إلى «${mutation.playlistName}»: " +
                            "إما موجودة فيها أصلاً أو القائمة ترفض الإضافة اليدوية."
                    )
                else ->
                    fail(
                        "أُضيف $added من ${present.size} عنصر فقط إلى «${mutation.playlistName}»؛ " +
                            "الباقي موجود فيها أصلاً أو رُفضت إضافته."
                    )
            }
        }
        is OrganizerMutation.RemoveFromPlaylist -> {
            val playlist = findPlaylist(mutation.playlistId)
                ?: return fail("لم تعد قائمة «${mutation.playlistName}» موجودة، فلم تُزل أي عناصر.")
            if (playlist.items.none {
                    it.id == mutation.itemId && it.mediaType == mutation.mediaType
                }
            ) {
                return fail("لم يعد «${mutation.itemTitle}» داخل قائمة «${mutation.playlistName}».")
            }
            mediaViewModel.removeItemFromPlaylist(
                mutation.playlistId,
                mutation.mediaType,
                mutation.itemId
            )
            val stillThere = findPlaylist(mutation.playlistId)?.items?.any {
                it.id == mutation.itemId && it.mediaType == mutation.mediaType
            } == true
            if (stillThere) {
                fail("تعذّرت إزالة «${mutation.itemTitle}» من «${mutation.playlistName}» (قائمة ترفض الإزالة اليدوية).")
            } else {
                Result.success("تمت إزالة «${mutation.itemTitle}» من «${mutation.playlistName}».")
            }
        }
        is OrganizerMutation.RenamePersonFolder -> {
            getFolders().firstOrNull { it.id == mutation.folderId }
                ?: return fail("لم يعد مجلد «${mutation.currentName}» موجوداً، فلم يُعد تسميته.")
            if (mutation.newName.isBlank()) return fail("الاسم الجديد فارغ، فلم يُعد تسمية المجلد.")
            onRenamePersonFolder(mutation.folderId, mutation.newName)
            val renamed = getFolders().firstOrNull { it.id == mutation.folderId }
                ?: return fail("اختفى المجلد أثناء إعادة تسميته إلى «${mutation.newName}».")
            if (renamed.name != normalizeAiFolderName(mutation.newName)) {
                fail("تعذّرت إعادة تسمية مجلد «${mutation.currentName}».")
            } else {
                Result.success("تم تغيير اسم المجلد إلى «${renamed.name}».")
            }
        }
        is OrganizerMutation.DeletePersonFolder -> {
            getFolders().firstOrNull { it.id == mutation.folderId }
                ?: return fail("لم يعد مجلد «${mutation.folderName}» موجوداً، فلم يُحذف شيء.")
            onDeletePersonFolder(mutation.folderId)
            if (getFolders().any { it.id == mutation.folderId }) {
                fail("تعذّر حذف مجلد «${mutation.folderName}».")
            } else {
                Result.success("تم حذف مجلد «${mutation.folderName}».")
            }
        }
        is OrganizerMutation.DeleteEmptyFolders -> {
            if (mutation.folderIds.isEmpty()) {
                return fail("لا مجلدات فارغة مطلوبة للحذف.")
            }
            val removed = onDeleteEmptyFolders(mutation.folderIds)
            when {
                removed == 0 ->
                    fail("لم يُحذف أي مجلد فارغ: المجلدات المطلوبة لم تعد موجودة أو لم تعد فارغة.")
                removed < mutation.folderIds.distinct().size ->
                    fail(
                        "حُذف $removed من ${mutation.folderIds.distinct().size} مجلد فارغ فقط؛ " +
                            "الباقي لم يعد موجوداً أو لم يعد فارغاً."
                    )
                else -> Result.success("تم حذف $removed مجلد فارغ بنجاح.")
            }
        }
        is OrganizerMutation.MoveAudioToPersonFolder -> {
            findMedia(MediaType.AUDIO, mutation.itemId)
                ?: return fail("لم يعد «${mutation.itemTitle}» موجوداً في المكتبة، فلم يُنقل.")
            getFolders().firstOrNull { it.id == mutation.targetFolderId }
                ?: return fail("لم يعد مجلد «${mutation.targetFolderName}» موجوداً، فلم يُنقل «${mutation.itemTitle}».")
            onMoveAudioToFolder(mutation.itemId, mutation.targetFolderId)
            val moved = getFolders()
                .firstOrNull { it.id == mutation.targetFolderId }
                ?.itemIds?.contains(mutation.itemId) == true
            if (!moved) {
                fail("تعذّر نقل «${mutation.itemTitle}» إلى «${mutation.targetFolderName}».")
            } else {
                Result.success("تم نقل «${mutation.itemTitle}» إلى «${mutation.targetFolderName}».")
            }
        }
        is OrganizerMutation.MoveAudiosToPersonFolder -> {
            getFolders().firstOrNull { it.id == mutation.targetFolderId }
                ?: return fail(
                    "لم يعد مجلد «${mutation.targetFolderName}» موجوداً، فلم يُنقل أي مقطع."
                )
            if (mutation.itemIds.isEmpty()) {
                return fail("لا مقاطع مطلوبة للنقل الجماعي.")
            }
            val outcome = onMoveAudiosToFolder(
                mutation.itemIds, mutation.targetFolderId
            )
            val detail = buildString {
                append("نُقل ${outcome.movedCount}")
                if (outcome.alreadyThereCount > 0) {
                    append("، و${outcome.alreadyThereCount} كان في المجلد أصلاً")
                }
                if (outcome.notFoundCount > 0) {
                    append("، و${outcome.notFoundCount} لم يعد موجوداً")
                }
                if (outcome.duplicateCount > 0) {
                    append("، و${outcome.duplicateCount} مكرر دُمج")
                }
                append(" إلى «${mutation.targetFolderName}». يمكن التراجع عن الدفعة من زر التراجع.")
            }
            when {
                outcome.movedCount == 0 && outcome.alreadyThereCount == 0 ->
                    fail("لم يُنقل أي مقطع: $detail")
                outcome.notFoundCount > 0 ->
                    fail("نقل جزئي: $detail")
                else -> Result.success("تم النقل الجماعي: $detail")
            }
        }
        is OrganizerMutation.EditMediaTags -> {
            val item = findMedia(mutation.mediaType, mutation.itemId)
                ?: return fail("لم يعد المقطع موجوداً في المكتبة.")
            val edit = LibraryTagEdit(
                title = mutation.newTitle,
                artist = mutation.newArtist ?: item.artist,
                album = mutation.newAlbum ?: item.album,
                description = mutation.newDescription ?: item.artistOrDesc
            )
            val ok = mediaViewModel.editLibraryItemTags(item, edit)
            if (ok) Result.success("تم حفظ الوسوم الجديدة لـ «${mutation.newTitle}».")
            else fail("تعذّر تحديث الوسوم: تأكد من أن العنوان غير فارغ.")
        }
        is OrganizerMutation.SetFavorite -> {
            val item = findMedia(mutation.mediaType, mutation.itemId)
                ?: return fail("لم يعد المقطع موجوداً في المكتبة.")
            mediaViewModel.setFavorite(item, mutation.isFavorite)
            val updated = findMedia(mutation.mediaType, mutation.itemId)
            if (updated?.isFavorite != mutation.isFavorite) {
                fail("تعذّر تحديث مفضلة «${item.title}».")
            } else {
                val msg = if (mutation.isFavorite) {
                    "تمت إضافة «${item.title}» إلى المفضلة."
                } else {
                    "تمت إزالة «${item.title}» من المفضلة."
                }
                Result.success(msg)
            }
        }

        // ---- أدوات ملفات فيزيائية: إعادة تحقق المسار لحظة
        // التنفيذ، ونتيجة صريحة لكل عملية بلا نجاح صامت.

        is OrganizerMutation.CreateDeviceFolder -> {
            val engine = fileEngine
                ?: return fail("محرك ملفات التخزين غير متاح، فلم يُنشأ المجلد.")
            val validated = validateDeviceRelativePath(mutation.relativePath)
            if (validated is DevicePathResult.Rejected) {
                return fail(validated.arabicMessage)
            }
            val outcome = engine.createFolder(
                (validated as DevicePathResult.Ok).relativePath
            )
            if (outcome.ok) {
                Result.success("تم: ${outcome.detailArabic}.")
            } else {
                fail("${outcome.detailArabic} ${outcome.hintArabic.orEmpty()}".trim())
            }
        }
        is OrganizerMutation.DeleteDeviceFolder -> {
            val engine = fileEngine
                ?: return fail("محرك ملفات التخزين غير متاح، فلم يُحذف المجلد.")
            val validated = validateDeviceRelativePath(
                mutation.relativePath, requireSubfolder = true
            )
            if (validated is DevicePathResult.Rejected) {
                return fail(validated.arabicMessage)
            }
            val path = (validated as DevicePathResult.Ok).relativePath
            // العدد لحظة التنفيذ لا لحظة البطاقة: تغيّر كبير
            // يعني محتويات جديدة لم يرها المستخدم في التأكيد.
            val now = engine.inspectFolder(path)
            if (!now.exists) {
                return fail("لم يعد مجلد «$path» موجوداً على التخزين، فلم يُحذف شيء.")
            }
            if (now.fileCount > mutation.fileCount) {
                return fail(
                    "ازدادت محتويات «$path» من ${mutation.fileCount} إلى " +
                        "${now.fileCount} ملفاً منذ بطاقة التأكيد، فأُوقف الحذف؛ " +
                        "اطلب الحذف مجدداً لترى العدد الجديد."
                )
            }
            val outcome = engine.deleteFolder(path, mutation.permanent)
            if (outcome.ok) {
                Result.success("تم: ${outcome.detailArabic}.")
            } else {
                fail("${outcome.detailArabic} ${outcome.hintArabic.orEmpty()}".trim())
            }
        }
        is OrganizerMutation.MoveOrCopyFileToFolder -> {
            val engine = fileEngine
                ?: return fail("محرك ملفات التخزين غير متاح، فلم يُنفَّذ ${if (mutation.copy) "النسخ" else "النقل"}.")
            val item = findMedia(mutation.mediaType, mutation.itemId)
                ?: return fail("لم يعد «${mutation.itemTitle}» موجوداً في المكتبة.")
            val validated = validateDeviceRelativePath(mutation.destRelativePath)
            if (validated is DevicePathResult.Rejected) {
                return fail(validated.arabicMessage)
            }
            val outcome = engine.moveOrCopyFile(
                item,
                (validated as DevicePathResult.Ok).relativePath,
                mutation.copy
            )
            if (outcome.ok) {
                Result.success("تم: ${outcome.detailArabic}.")
            } else {
                fail("${outcome.detailArabic} ${outcome.hintArabic.orEmpty()}".trim())
            }
        }
        is OrganizerMutation.RenameDeviceFolder -> {
            val engine = fileEngine
                ?: return fail("محرك ملفات التخزين غير متاح، فلم تُعد تسمية المجلد.")
            val validated = validateDeviceRelativePath(
                mutation.relativePath, requireSubfolder = true
            )
            if (validated is DevicePathResult.Rejected) {
                return fail(validated.arabicMessage)
            }
            val nameValidated = validateDeviceName(mutation.newName)
            if (nameValidated is DevicePathResult.Rejected) {
                return fail(nameValidated.arabicMessage)
            }
            val outcome = engine.renameFolder(
                (validated as DevicePathResult.Ok).relativePath,
                (nameValidated as DevicePathResult.Ok).relativePath
            )
            if (outcome.ok) {
                Result.success("تم: ${outcome.detailArabic}.")
            } else {
                fail("${outcome.detailArabic} ${outcome.hintArabic.orEmpty()}".trim())
            }
        }
        is OrganizerMutation.RenameDeviceFile -> {
            val engine = fileEngine
                ?: return fail("محرك ملفات التخزين غير متاح، فلم تُعد تسمية الملف.")
            val item = findMedia(mutation.mediaType, mutation.itemId)
                ?: return fail("لم يعد «${mutation.itemTitle}» موجوداً في المكتبة.")
            val nameValidated = validateDeviceName(mutation.newName)
            if (nameValidated is DevicePathResult.Rejected) {
                return fail(nameValidated.arabicMessage)
            }
            val outcome = engine.renameFile(
                item,
                (nameValidated as DevicePathResult.Ok).relativePath
            )
            if (outcome.ok) {
                Result.success("تم: ${outcome.detailArabic}.")
            } else {
                fail("${outcome.detailArabic} ${outcome.hintArabic.orEmpty()}".trim())
            }
        }
        is OrganizerMutation.DeletePersonFolders -> {
            if (mutation.folderIds.isEmpty()) {
                return fail("لا مجلدات مطلوبة للحذف الجماعي.")
            }
            val plan = onDeletePersonFolders(mutation.folderIds)
            val detail = buildString {
                append("حُذف ${plan.deleteCount} مجلداً (${plan.totalItems} مقطعاً)")
                if (plan.notFoundCount > 0) {
                    append("، و${plan.notFoundCount} لم يعد موجوداً")
                }
                if (plan.duplicateCount > 0) {
                    append("، و${plan.duplicateCount} مكرر دُمج")
                }
                append(". الملفات الأصلية لم تُمس، ويمكن التراجع عن الدفعة.")
            }
            when {
                plan.deleteCount == 0 ->
                    fail("لم يُحذف أي مجلد: $detail")
                plan.notFoundCount > 0 ->
                    fail("حذف جزئي: $detail")
                else -> Result.success("تم الحذف الجماعي: $detail")
            }
        }
        is OrganizerMutation.UndoLastFileOperation -> {
            val engine = fileEngine
                ?: return fail("محرك ملفات التخزين غير متاح، فلم يُنفَّذ التراجع.")
            val result = engine.undoLast()
            val summary = result.arabicSummary("التراجع عن آخر عملية ملفات")
            if (result.allOk) Result.success(summary) else fail(summary)
        }
    }
}
