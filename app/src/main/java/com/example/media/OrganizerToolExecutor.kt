package com.example.media

import com.google.firebase.ai.type.FunctionCallPart
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Locale

internal data class ToolExecutionHooks(
    val onStatusUpdate: (String) -> Unit,
    val onEmitMessage: (OrganizerChatMessage) -> Unit,
    val onRunSpeakerSort: suspend (includeSamples: Boolean) -> AudioSortSummary,
    val onCreatePersonFolder: (String) -> AiPersonFolder?,
    val onRenamePersonFolder: (folderId: String, newName: String) -> Unit,
    val onDeletePersonFolder: (folderId: String) -> Unit,
    val onDeleteEmptyFolders: (folderIds: List<String>) -> Int,
    val onMoveAudioToFolder: (itemId: String, targetFolderId: String) -> Unit,
    val getFolders: () -> List<AiPersonFolder>
)

internal data class AudioSortSummary(
    val folderCount: Int,
    val assignedCount: Int,
    val unassignedCount: Int,
    val message: String,
    val error: String? = null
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
            val filterType = args.argString("mediaType")?.uppercase(Locale.ROOT) ?: "ALL"
            val limit = (args.argInt("limit") ?: 10).coerceIn(1, 20)
            hooks.onStatusUpdate(
                if (query.isBlank()) "جارٍ استعراض أحدث المقاطع…" else "جارٍ البحث عن «$query»…"
            )

            val qLower = query.lowercase(Locale.ROOT)
            fun matches(item: MediaItemData): Boolean {
                if (qLower.isBlank()) return true
                return item.title.lowercase(Locale.ROOT).contains(qLower) ||
                    item.artist.lowercase(Locale.ROOT).contains(qLower) ||
                    item.album.lowercase(Locale.ROOT).contains(qLower) ||
                    item.artistOrDesc.lowercase(Locale.ROOT).contains(qLower) ||
                    item.sourceChannel.lowercase(Locale.ROOT).contains(qLower) ||
                    item.folderPath.lowercase(Locale.ROOT).contains(qLower)
            }

            val candidates = buildList {
                if (filterType == "ALL" || filterType == "AUDIO") addAll(allAudios)
                if (filterType == "ALL" || filterType == "VIDEO") addAll(allVideos)
            }.filter(::matches).take(limit)

            if (candidates.isNotEmpty()) {
                hooks.onEmitMessage(
                    OrganizerChatMessage.SearchResultsCard(
                        query = query,
                        results = candidates.map { item ->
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
                put("count", candidates.size)
                put("items", buildJsonArray {
                    candidates.forEach { item ->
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
            val useSamples = args.argBool("includeAudioSamples") ?: true
            hooks.onStatusUpdate(
                if (useSamples) "جارٍ فرز الأصوات بالبيانات والعينات الصوتية…"
                else "جارٍ فرز الأصوات حسب البيانات…"
            )
            val summary = hooks.onRunSpeakerSort(useSamples)
            if (summary.error != null) {
                hooks.onEmitMessage(
                    OrganizerChatMessage.ToolResultCard(
                        title = "تعذّر فرز الأصوات",
                        subtitle = summary.error,
                        isSuccess = false
                    )
                )
                return errorJson(summary.error)
            }
            hooks.onEmitMessage(
                OrganizerChatMessage.ToolResultCard(
                    title = "اكتمل فرز الأصوات",
                    subtitle = summary.message
                )
            )
            buildJsonObject {
                put("status", "ok")
                put("folderCount", summary.folderCount)
                put("assignedCount", summary.assignedCount)
                put("unassignedCount", summary.unassignedCount)
                put("message", summary.message)
                put("folders", buildJsonArray {
                    hooks.getFolders().forEach { f ->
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

        else -> errorJson("Unknown tool: ${call.name}")
    }
}

internal fun commitOrganizerMutation(
    mutation: OrganizerMutation,
    mediaViewModel: MediaPlayerViewModel,
    onRenamePersonFolder: (folderId: String, newName: String) -> Unit,
    onDeletePersonFolder: (folderId: String) -> Unit,
    onDeleteEmptyFolders: (folderIds: List<String>) -> Int,
    onMoveAudioToFolder: (itemId: String, targetFolderId: String) -> Unit
): Result<String> {
    fun findMedia(mediaType: MediaType, id: String): MediaItemData? =
        if (mediaType == MediaType.AUDIO) {
            mediaViewModel.allAudios.value.firstOrNull { it.id == id }
        } else {
            mediaViewModel.allVideos.value.firstOrNull { it.id == id }
        }

    return when (mutation) {
        is OrganizerMutation.RenamePlaylist -> {
            mediaViewModel.renamePlaylist(mutation.playlistId, mutation.newName)
            Result.success("تمت إعادة تسمية القائمة إلى «${mutation.newName}».")
        }
        is OrganizerMutation.DeletePlaylist -> {
            mediaViewModel.deletePlaylist(mutation.playlistId)
            Result.success("تم حذف قائمة «${mutation.playlistName}».")
        }
        is OrganizerMutation.AddToPlaylist -> {
            val items = mutation.itemIds.mapNotNull { findMedia(mutation.mediaType, it) }
            if (items.isEmpty()) {
                Result.failure(IllegalStateException("لم تعد العناصر المطلوبة موجودة في المكتبة."))
            } else {
                val added = mediaViewModel.addItemsToPlaylist(mutation.playlistId, items)
                Result.success("تمت إضافة $added عنصر إلى «${mutation.playlistName}».")
            }
        }
        is OrganizerMutation.RemoveFromPlaylist -> {
            mediaViewModel.removeItemFromPlaylist(
                mutation.playlistId,
                mutation.mediaType,
                mutation.itemId
            )
            Result.success("تمت إزالة «${mutation.itemTitle}» من «${mutation.playlistName}».")
        }
        is OrganizerMutation.RenamePersonFolder -> {
            onRenamePersonFolder(mutation.folderId, mutation.newName)
            Result.success("تم تغيير اسم المجلد إلى «${mutation.newName}».")
        }
        is OrganizerMutation.DeletePersonFolder -> {
            onDeletePersonFolder(mutation.folderId)
            Result.success("تم حذف مجلد «${mutation.folderName}».")
        }
        is OrganizerMutation.DeleteEmptyFolders -> {
            val removed = onDeleteEmptyFolders(mutation.folderIds)
            Result.success("تم حذف $removed مجلد فارغ بنجاح.")
        }
        is OrganizerMutation.MoveAudioToPersonFolder -> {
            onMoveAudioToFolder(mutation.itemId, mutation.targetFolderId)
            Result.success("تم نقل «${mutation.itemTitle}» إلى «${mutation.targetFolderName}».")
        }
        is OrganizerMutation.EditMediaTags -> {
            val item = findMedia(mutation.mediaType, mutation.itemId)
                ?: return Result.failure(IllegalStateException("لم يعد المقطع موجوداً في المكتبة."))
            val edit = LibraryTagEdit(
                title = mutation.newTitle,
                artist = mutation.newArtist ?: item.artist,
                album = mutation.newAlbum ?: item.album,
                description = mutation.newDescription ?: item.artistOrDesc
            )
            val ok = mediaViewModel.editLibraryItemTags(item, edit)
            if (ok) Result.success("تم حفظ الوسوم الجديدة لـ «${mutation.newTitle}».")
            else Result.failure(IllegalStateException("تعذّر تحديث الوسوم: تأكد من أن العنوان غير فارغ."))
        }
        is OrganizerMutation.SetFavorite -> {
            val item = findMedia(mutation.mediaType, mutation.itemId)
                ?: return Result.failure(IllegalStateException("لم يعد المقطع موجوداً في المكتبة."))
            mediaViewModel.setFavorite(item, mutation.isFavorite)
            val msg = if (mutation.isFavorite) {
                "تمت إضافة «${item.title}» إلى المفضلة."
            } else {
                "تمت إزالة «${item.title}» من المفضلة."
            }
            Result.success(msg)
        }
    }
}
