package com.example.media

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Durable JSON store for "منظّم الوسائط" chat history so conversations and
 * confirmation cards persist across app restarts without touching Room v11 schema.
 */
class OrganizerChatStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadMessages(): List<OrganizerChatMessage> {
        val raw = prefs.getString(KEY_CHAT_HISTORY, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    decodeMessage(obj)?.let(::add)
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveMessages(messages: List<OrganizerChatMessage>) {
        val array = JSONArray()
        for (msg in messages.takeLast(MAX_STORED_MESSAGES)) {
            encodeMessage(msg)?.let(array::put)
        }
        prefs.edit().putString(KEY_CHAT_HISTORY, array.toString()).apply()
    }

    fun clear() {
        prefs.edit().remove(KEY_CHAT_HISTORY).apply()
    }

    private fun encodeMessage(msg: OrganizerChatMessage): JSONObject? {
        return when (msg) {
            is OrganizerChatMessage.UserText -> JSONObject()
                .put("type", "user")
                .put("id", msg.id)
                .put("ts", msg.timestampMs)
                .put("text", msg.text)

            is OrganizerChatMessage.AssistantText -> JSONObject()
                .put("type", "assistant")
                .put("id", msg.id)
                .put("ts", msg.timestampMs)
                .put("text", msg.text)

            is OrganizerChatMessage.ToolResultCard -> JSONObject()
                .put("type", "tool_result")
                .put("id", msg.id)
                .put("ts", msg.timestampMs)
                .put("title", msg.title)
                .put("subtitle", msg.subtitle)
                .put("isSuccess", msg.isSuccess)

            is OrganizerChatMessage.SearchResultsCard -> JSONObject()
                .put("type", "search_results")
                .put("id", msg.id)
                .put("ts", msg.timestampMs)
                .put("query", msg.query)
                .put("results", JSONArray().apply {
                    msg.results.forEach { item ->
                        put(
                            JSONObject()
                                .put("id", item.id)
                                .put("mediaType", item.mediaType.name)
                                .put("title", item.title)
                                .put("subtitle", item.subtitle)
                                .put("durationMs", item.durationMs)
                                .put("isFavorite", item.isFavorite)
                        )
                    }
                })

            is OrganizerChatMessage.ConfirmationCard -> JSONObject()
                .put("type", "confirmation")
                .put("id", msg.id)
                .put("ts", msg.timestampMs)
                .put("title", msg.action.title)
                .put("description", msg.action.description)
                .put("badgeLabel", msg.action.badgeLabel)
                .put("isDestructive", msg.action.isDestructive)
                .put("status", msg.action.status.name)
                .put("resultMessage", msg.action.resultMessage ?: "")
                .put("mutation", encodeMutation(msg.action.mutation))

            is OrganizerChatMessage.ErrorCard -> JSONObject()
                .put("type", "error")
                .put("id", msg.id)
                .put("ts", msg.timestampMs)
                .put("message", msg.message)
                .put("retryPrompt", msg.retryPrompt ?: "")
        }
    }

    private fun decodeMessage(obj: JSONObject): OrganizerChatMessage? {
        val id = obj.optString("id").takeIf { it.isNotBlank() } ?: return null
        val ts = obj.optLong("ts", System.currentTimeMillis())
        return when (obj.optString("type")) {
            "user" -> OrganizerChatMessage.UserText(
                id = id,
                timestampMs = ts,
                text = obj.optString("text")
            )

            "assistant" -> OrganizerChatMessage.AssistantText(
                id = id,
                timestampMs = ts,
                text = obj.optString("text")
            )

            "tool_result" -> OrganizerChatMessage.ToolResultCard(
                id = id,
                timestampMs = ts,
                title = obj.optString("title"),
                subtitle = obj.optString("subtitle"),
                isSuccess = obj.optBoolean("isSuccess", true)
            )

            "search_results" -> {
                val arr = obj.optJSONArray("results") ?: JSONArray()
                val items = buildList {
                    for (i in 0 until arr.length()) {
                        val itemObj = arr.optJSONObject(i) ?: continue
                        val mediaType = runCatching {
                            MediaType.valueOf(itemObj.optString("mediaType"))
                        }.getOrDefault(MediaType.AUDIO)
                        add(
                            MediaSearchPreviewItem(
                                id = itemObj.optString("id"),
                                mediaType = mediaType,
                                title = itemObj.optString("title"),
                                subtitle = itemObj.optString("subtitle"),
                                durationMs = itemObj.optLong("durationMs", 0L),
                                isFavorite = itemObj.optBoolean("isFavorite", false)
                            )
                        )
                    }
                }
                OrganizerChatMessage.SearchResultsCard(
                    id = id,
                    timestampMs = ts,
                    query = obj.optString("query"),
                    results = items
                )
            }

            "confirmation" -> {
                val mutationObj = obj.optJSONObject("mutation") ?: return null
                val mutation = decodeMutation(mutationObj) ?: return null
                val status = runCatching {
                    PendingActionStatus.valueOf(obj.optString("status"))
                }.getOrDefault(PendingActionStatus.CANCELLED)
                val resultMsg = obj.optString("resultMessage").takeIf { it.isNotBlank() }
                OrganizerChatMessage.ConfirmationCard(
                    id = id,
                    timestampMs = ts,
                    action = PendingToolAction(
                        id = id,
                        title = obj.optString("title"),
                        description = obj.optString("description"),
                        badgeLabel = obj.optString("badgeLabel"),
                        isDestructive = obj.optBoolean("isDestructive", false),
                        mutation = mutation,
                        status = status,
                        resultMessage = resultMsg
                    )
                )
            }

            "error" -> OrganizerChatMessage.ErrorCard(
                id = id,
                timestampMs = ts,
                message = obj.optString("message"),
                retryPrompt = obj.optString("retryPrompt").takeIf { it.isNotBlank() }
            )

            else -> null
        }
    }

    private fun encodeMutation(m: OrganizerMutation): JSONObject = when (m) {
        is OrganizerMutation.RenamePlaylist -> JSONObject()
            .put("kind", "rename_playlist")
            .put("playlistId", m.playlistId)
            .put("currentName", m.currentName)
            .put("newName", m.newName)

        is OrganizerMutation.DeletePlaylist -> JSONObject()
            .put("kind", "delete_playlist")
            .put("playlistId", m.playlistId)
            .put("playlistName", m.playlistName)
            .put("itemCount", m.itemCount)

        is OrganizerMutation.AddToPlaylist -> JSONObject()
            .put("kind", "add_to_playlist")
            .put("playlistId", m.playlistId)
            .put("playlistName", m.playlistName)
            .put("mediaType", m.mediaType.name)
            .put("itemIds", JSONArray(m.itemIds))
            .put("itemTitles", JSONArray(m.itemTitles))

        is OrganizerMutation.RemoveFromPlaylist -> JSONObject()
            .put("kind", "remove_from_playlist")
            .put("playlistId", m.playlistId)
            .put("playlistName", m.playlistName)
            .put("mediaType", m.mediaType.name)
            .put("itemId", m.itemId)
            .put("itemTitle", m.itemTitle)

        is OrganizerMutation.RenamePersonFolder -> JSONObject()
            .put("kind", "rename_person_folder")
            .put("folderId", m.folderId)
            .put("currentName", m.currentName)
            .put("newName", m.newName)

        is OrganizerMutation.DeletePersonFolder -> JSONObject()
            .put("kind", "delete_person_folder")
            .put("folderId", m.folderId)
            .put("folderName", m.folderName)
            .put("itemCount", m.itemCount)

        is OrganizerMutation.DeleteEmptyFolders -> JSONObject()
            .put("kind", "delete_empty_folders")
            .put("folderIds", JSONArray(m.folderIds))
            .put("folderNames", JSONArray(m.folderNames))

        is OrganizerMutation.MoveAudioToPersonFolder -> JSONObject()
            .put("kind", "move_audio_to_person_folder")
            .put("itemId", m.itemId)
            .put("itemTitle", m.itemTitle)
            .put("sourceFolderName", m.sourceFolderName ?: "")
            .put("targetFolderId", m.targetFolderId)
            .put("targetFolderName", m.targetFolderName)

        is OrganizerMutation.MoveAudiosToPersonFolder -> JSONObject()
            .put("kind", "move_audios_to_person_folder")
            .put("itemIds", JSONArray(m.itemIds))
            .put("itemTitles", JSONArray(m.itemTitles))
            .put("targetFolderId", m.targetFolderId)
            .put("targetFolderName", m.targetFolderName)

        is OrganizerMutation.EditMediaTags -> JSONObject()
            .put("kind", "edit_media_tags")
            .put("mediaType", m.mediaType.name)
            .put("itemId", m.itemId)
            .put("currentTitle", m.currentTitle)
            .put("newTitle", m.newTitle)
            .put("newArtist", m.newArtist ?: "")
            .put("hasArtist", m.newArtist != null)
            .put("newAlbum", m.newAlbum ?: "")
            .put("hasAlbum", m.newAlbum != null)
            .put("newDescription", m.newDescription ?: "")
            .put("hasDescription", m.newDescription != null)

        is OrganizerMutation.SetFavorite -> JSONObject()
            .put("kind", "set_favorite")
            .put("mediaType", m.mediaType.name)
            .put("itemId", m.itemId)
            .put("itemTitle", m.itemTitle)
            .put("isFavorite", m.isFavorite)

        is OrganizerMutation.CreateDeviceFolder -> JSONObject()
            .put("kind", "create_device_folder")
            .put("relativePath", m.relativePath)

        is OrganizerMutation.DeleteDeviceFolder -> JSONObject()
            .put("kind", "delete_device_folder")
            .put("relativePath", m.relativePath)
            .put("fileCount", m.fileCount)
            .put("totalBytes", m.totalBytes)
            .put("permanent", m.permanent)

        is OrganizerMutation.MoveOrCopyFileToFolder -> JSONObject()
            .put("kind", "move_or_copy_file")
            .put("itemId", m.itemId)
            .put("itemTitle", m.itemTitle)
            .put("mediaType", m.mediaType.name)
            .put("destRelativePath", m.destRelativePath)
            .put("copy", m.copy)

        is OrganizerMutation.RenameDeviceFolder -> JSONObject()
            .put("kind", "rename_device_folder")
            .put("relativePath", m.relativePath)
            .put("newName", m.newName)

        is OrganizerMutation.RenameDeviceFile -> JSONObject()
            .put("kind", "rename_device_file")
            .put("itemId", m.itemId)
            .put("itemTitle", m.itemTitle)
            .put("mediaType", m.mediaType.name)
            .put("newName", m.newName)

        is OrganizerMutation.DeletePersonFolders -> JSONObject()
            .put("kind", "delete_person_folders")
            .put("folderIds", JSONArray(m.folderIds))
            .put("folderNames", JSONArray(m.folderNames))
            .put("totalItems", m.totalItems)
            .put("reasonLabel", m.reasonLabel)

        is OrganizerMutation.UndoLastFileOperation -> JSONObject()
            .put("kind", "undo_last_file_operation")
            .put("descriptionArabic", m.descriptionArabic)
    }

    private fun decodeMutation(obj: JSONObject): OrganizerMutation? {
        fun stringList(key: String): List<String> {
            val arr = obj.optJSONArray(key) ?: return emptyList()
            return buildList {
                for (i in 0 until arr.length()) add(arr.optString(i))
            }
        }
        fun mediaType(key: String): MediaType = runCatching {
            MediaType.valueOf(obj.optString(key))
        }.getOrDefault(MediaType.AUDIO)

        return when (obj.optString("kind")) {
            "rename_playlist" -> OrganizerMutation.RenamePlaylist(
                playlistId = obj.optString("playlistId"),
                currentName = obj.optString("currentName"),
                newName = obj.optString("newName")
            )

            "delete_playlist" -> OrganizerMutation.DeletePlaylist(
                playlistId = obj.optString("playlistId"),
                playlistName = obj.optString("playlistName"),
                itemCount = obj.optInt("itemCount", 0)
            )

            "add_to_playlist" -> OrganizerMutation.AddToPlaylist(
                playlistId = obj.optString("playlistId"),
                playlistName = obj.optString("playlistName"),
                mediaType = mediaType("mediaType"),
                itemIds = stringList("itemIds"),
                itemTitles = stringList("itemTitles")
            )

            "remove_from_playlist" -> OrganizerMutation.RemoveFromPlaylist(
                playlistId = obj.optString("playlistId"),
                playlistName = obj.optString("playlistName"),
                mediaType = mediaType("mediaType"),
                itemId = obj.optString("itemId"),
                itemTitle = obj.optString("itemTitle")
            )

            "rename_person_folder" -> OrganizerMutation.RenamePersonFolder(
                folderId = obj.optString("folderId"),
                currentName = obj.optString("currentName"),
                newName = obj.optString("newName")
            )

            "delete_person_folder" -> OrganizerMutation.DeletePersonFolder(
                folderId = obj.optString("folderId"),
                folderName = obj.optString("folderName"),
                itemCount = obj.optInt("itemCount", 0)
            )

            "delete_empty_folders" -> OrganizerMutation.DeleteEmptyFolders(
                folderIds = stringList("folderIds"),
                folderNames = stringList("folderNames")
            )

            "move_audio_to_person_folder" -> OrganizerMutation.MoveAudioToPersonFolder(
                itemId = obj.optString("itemId"),
                itemTitle = obj.optString("itemTitle"),
                sourceFolderName = obj.optString("sourceFolderName").takeIf { it.isNotBlank() },
                targetFolderId = obj.optString("targetFolderId"),
                targetFolderName = obj.optString("targetFolderName")
            )

            "move_audios_to_person_folder" -> OrganizerMutation.MoveAudiosToPersonFolder(
                itemIds = stringList("itemIds"),
                itemTitles = stringList("itemTitles"),
                targetFolderId = obj.optString("targetFolderId"),
                targetFolderName = obj.optString("targetFolderName")
            )

            "edit_media_tags" -> OrganizerMutation.EditMediaTags(
                mediaType = mediaType("mediaType"),
                itemId = obj.optString("itemId"),
                currentTitle = obj.optString("currentTitle"),
                newTitle = obj.optString("newTitle"),
                newArtist = if (obj.optBoolean("hasArtist", false)) obj.optString("newArtist") else null,
                newAlbum = if (obj.optBoolean("hasAlbum", false)) obj.optString("newAlbum") else null,
                newDescription = if (obj.optBoolean("hasDescription", false)) obj.optString("newDescription") else null
            )

            "set_favorite" -> OrganizerMutation.SetFavorite(
                mediaType = mediaType("mediaType"),
                itemId = obj.optString("itemId"),
                itemTitle = obj.optString("itemTitle"),
                isFavorite = obj.optBoolean("isFavorite", false)
            )

            "create_device_folder" -> OrganizerMutation.CreateDeviceFolder(
                relativePath = obj.optString("relativePath")
            )

            "delete_device_folder" -> OrganizerMutation.DeleteDeviceFolder(
                relativePath = obj.optString("relativePath"),
                fileCount = obj.optInt("fileCount", 0),
                totalBytes = obj.optLong("totalBytes", 0L),
                permanent = obj.optBoolean("permanent", false)
            )

            "move_or_copy_file" -> OrganizerMutation.MoveOrCopyFileToFolder(
                itemId = obj.optString("itemId"),
                itemTitle = obj.optString("itemTitle"),
                mediaType = mediaType("mediaType"),
                destRelativePath = obj.optString("destRelativePath"),
                copy = obj.optBoolean("copy", false)
            )

            "rename_device_folder" -> OrganizerMutation.RenameDeviceFolder(
                relativePath = obj.optString("relativePath"),
                newName = obj.optString("newName")
            )

            "rename_device_file" -> OrganizerMutation.RenameDeviceFile(
                itemId = obj.optString("itemId"),
                itemTitle = obj.optString("itemTitle"),
                mediaType = mediaType("mediaType"),
                newName = obj.optString("newName")
            )

            "delete_person_folders" -> OrganizerMutation.DeletePersonFolders(
                folderIds = stringList("folderIds"),
                folderNames = stringList("folderNames"),
                totalItems = obj.optInt("totalItems", 0),
                reasonLabel = obj.optString("reasonLabel")
            )

            "undo_last_file_operation" ->
                OrganizerMutation.UndoLastFileOperation(
                    descriptionArabic = obj.optString("descriptionArabic")
                )

            else -> null
        }
    }

    companion object {
        private const val PREFS_NAME = "aw_smart_sort_prefs"
        private const val KEY_CHAT_HISTORY = "organizer_chat_history_v1"
        private const val MAX_STORED_MESSAGES = 60
    }
}
