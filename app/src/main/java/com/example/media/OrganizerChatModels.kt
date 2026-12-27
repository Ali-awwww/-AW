package com.example.media

import java.util.UUID

/**
 * Models for the "منظّم الوسائط" conversational assistant powered by Gemini tool calling.
 */
enum class PendingActionStatus {
    PENDING,
    APPROVED,
    CANCELLED,
    FAILED
}

/**
 * Live reasoning state of the "منظّم الوسائط" assistant used to shift
 * the animated glass background colors and ambient motion smoothly.
 */
enum class OrganizerMood {
    IDLE,
    THINKING,
    TOOL_RUNNING,
    SUCCESS,
    ERROR
}

data class MediaSearchPreviewItem(
    val id: String,
    val mediaType: MediaType,
    val title: String,
    val subtitle: String,
    val durationMs: Long,
    val isFavorite: Boolean
)

/**
 * Typed mutation payload that requires explicit in-chat user confirmation before executing.
 */
sealed interface OrganizerMutation {
    data class RenamePlaylist(
        val playlistId: String,
        val currentName: String,
        val newName: String
    ) : OrganizerMutation

    data class DeletePlaylist(
        val playlistId: String,
        val playlistName: String,
        val itemCount: Int
    ) : OrganizerMutation

    data class AddToPlaylist(
        val playlistId: String,
        val playlistName: String,
        val mediaType: MediaType,
        val itemIds: List<String>,
        val itemTitles: List<String>
    ) : OrganizerMutation

    data class RemoveFromPlaylist(
        val playlistId: String,
        val playlistName: String,
        val mediaType: MediaType,
        val itemId: String,
        val itemTitle: String
    ) : OrganizerMutation

    data class RenamePersonFolder(
        val folderId: String,
        val currentName: String,
        val newName: String
    ) : OrganizerMutation

    data class DeletePersonFolder(
        val folderId: String,
        val folderName: String,
        val itemCount: Int
    ) : OrganizerMutation

    data class DeleteEmptyFolders(
        val folderIds: List<String>,
        val folderNames: List<String>
    ) : OrganizerMutation

    data class MoveAudioToPersonFolder(
        val itemId: String,
        val itemTitle: String,
        val sourceFolderName: String?,
        val targetFolderId: String,
        val targetFolderName: String
    ) : OrganizerMutation

    /** نقل جماعي ببطاقة تأكيد واحدة ونتيجة لكل عنصر. */
    data class MoveAudiosToPersonFolder(
        val itemIds: List<String>,
        val itemTitles: List<String>,
        val targetFolderId: String,
        val targetFolderName: String
    ) : OrganizerMutation

    data class EditMediaTags(
        val mediaType: MediaType,
        val itemId: String,
        val currentTitle: String,
        val newTitle: String,
        val newArtist: String?,
        val newAlbum: String?,
        val newDescription: String?
    ) : OrganizerMutation

    data class SetFavorite(
        val mediaType: MediaType,
        val itemId: String,
        val itemTitle: String,
        val isFavorite: Boolean
    ) : OrganizerMutation
}

data class PendingToolAction(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val description: String,
    val badgeLabel: String,
    val isDestructive: Boolean = false,
    val mutation: OrganizerMutation,
    val status: PendingActionStatus = PendingActionStatus.PENDING,
    val resultMessage: String? = null
)

sealed interface OrganizerChatMessage {
    val id: String
    val timestampMs: Long

    data class UserText(
        val text: String,
        override val id: String = UUID.randomUUID().toString(),
        override val timestampMs: Long = System.currentTimeMillis()
    ) : OrganizerChatMessage

    data class AssistantText(
        val text: String,
        override val id: String = UUID.randomUUID().toString(),
        override val timestampMs: Long = System.currentTimeMillis()
    ) : OrganizerChatMessage

    data class ToolResultCard(
        val title: String,
        val subtitle: String,
        val isSuccess: Boolean = true,
        override val id: String = UUID.randomUUID().toString(),
        override val timestampMs: Long = System.currentTimeMillis()
    ) : OrganizerChatMessage

    data class ConfirmationCard(
        val action: PendingToolAction,
        override val id: String = action.id,
        override val timestampMs: Long = System.currentTimeMillis()
    ) : OrganizerChatMessage

    data class SearchResultsCard(
        val query: String,
        val results: List<MediaSearchPreviewItem>,
        override val id: String = UUID.randomUUID().toString(),
        override val timestampMs: Long = System.currentTimeMillis()
    ) : OrganizerChatMessage

    data class ErrorCard(
        val message: String,
        val retryPrompt: String? = null,
        override val id: String = UUID.randomUUID().toString(),
        override val timestampMs: Long = System.currentTimeMillis()
    ) : OrganizerChatMessage
}

data class OrganizerQuickPrompt(
    val label: String,
    val prompt: String
)

val ORGANIZER_QUICK_PROMPTS = listOf(
    OrganizerQuickPrompt(
        label = "افرز الأصوات حسب المتحدث",
        prompt = "افرز ملفات الصوت تلقائياً حسب المتحدث مع استخدام العينات الصوتية وأنشئ مجلدات الأشخاص."
    ),
    OrganizerQuickPrompt(
        label = "أنشئ قائمة لفيديوهات الشروحات",
        prompt = "ابحث عن الفيديوهات التعليمية والشروحات في مكتبتي وأنشئ قائمة تشغيل جديدة لها."
    ),
    OrganizerQuickPrompt(
        label = "اعرض ملخص مكتبتي",
        prompt = "أعطني ملخصاً سريعاً عن مكتبتي: عدد الصوتيات والفيديوهات وقوائم التشغيل ومجلدات الأشخاص."
    ),
    OrganizerQuickPrompt(
        label = "فحص التكرار والمجلدات الفارغة",
        prompt = "افحص مكتبتي لاكتشاف الملفات المكررة والمجلدات الفارغة وساعدني في تنظيمها."
    )
)
