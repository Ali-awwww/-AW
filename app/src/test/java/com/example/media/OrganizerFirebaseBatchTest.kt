package com.example.media

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 3070/3362/3363: موافقة العينات، حالة فشل Firebase، وصدق
 * تنفيذ طفرات المنظّم عند غياب الهدف أو النتيجة الصفرية/الجزئية.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OrganizerFirebaseBatchTest {

    private lateinit var app: Application
    private lateinit var mediaVm: MediaPlayerViewModel
    private var folders: List<AiPersonFolder> = emptyList()

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("smart_sort_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()
        app.getSharedPreferences("media_player_storage", Context.MODE_PRIVATE)
            .edit().clear().commit()
        FirebaseInitStatus.resetForTest()
        mediaVm = MediaPlayerViewModel(app)
        folders = emptyList()
    }

    @After
    fun tearDown() {
        FirebaseInitStatus.resetForTest()
    }

    // ---- 3362: consent gate ----

    @Test
    fun `3362 absent argument respects consent switch not true`() {
        assertFalse(resolveIncludeAudioSamples(requested = null, userConsent = false))
        assertTrue(resolveIncludeAudioSamples(requested = null, userConsent = true))
    }

    @Test
    fun `3362 model true cannot override closed consent and false stops upload`() {
        assertFalse(resolveIncludeAudioSamples(requested = true, userConsent = false))
        assertTrue(resolveIncludeAudioSamples(requested = true, userConsent = true))
        assertFalse(resolveIncludeAudioSamples(requested = false, userConsent = true))
        assertFalse(resolveIncludeAudioSamples(requested = false, userConsent = false))
    }

    @Test
    fun `3362 includeAudioSamples defaults false and persists`() {
        val vm1 = SmartSortViewModel(app)
        assertFalse(vm1.includeAudioSamples.value)
        vm1.setIncludeAudioSamples(true)
        val vm2 = SmartSortViewModel(app)
        assertTrue(vm2.includeAudioSamples.value)
        vm2.setIncludeAudioSamples(false)
        assertFalse(SmartSortViewModel(app).includeAudioSamples.value)
    }

    // ---- 3070: firebase failure reaches UI state ----

    @Test
    fun `3070 firebase failure is explained state and blocks organizer`() {
        FirebaseInitStatus.markFailed(FIREBASE_INIT_FAILED_MESSAGE)
        val state = FirebaseInitStatus.state.value
        assertTrue(state is FirebaseInitState.Failed)
        assertTrue((state as FirebaseInitState.Failed).userMessage.contains("Firebase"))

        val vm = SmartSortViewModel(app)
        vm.sendChatMessage("افرز الأصوات", mediaVm)
        val card = vm.chatMessages.value.filterIsInstance<OrganizerChatMessage.ErrorCard>()
            .lastOrNull()
        assertEquals(FIREBASE_INIT_FAILED_MESSAGE, card?.message)
        assertFalse(vm.isSending.value)

        vm.runAudioAutoSort(listOf(track("a1")))
        val audio = vm.audioState.value
        assertTrue(audio is SmartAudioTaskState.Error)
        assertEquals(FIREBASE_INIT_FAILED_MESSAGE, (audio as SmartAudioTaskState.Error).message)
    }

    // ---- 3363: commit honesty ----

    private fun track(id: String) = MediaItemData(
        id = id,
        title = "مقطع $id",
        artistOrDesc = "قارئ",
        mediaUri = "content://media/$id",
        artworkUri = "",
        durationMs = 60_000L,
        mediaType = MediaType.AUDIO
    )

    @Suppress("UNCHECKED_CAST")
    private fun seed(field: String, value: Any) {
        val f = MediaPlayerViewModel::class.java.getDeclaredField(field)
        f.isAccessible = true
        (f.get(mediaVm) as MutableStateFlow<Any>).value = value
    }

    private fun commit(mutation: OrganizerMutation): Result<String> =
        commitOrganizerMutation(
            mutation = mutation,
            mediaViewModel = mediaVm,
            onRenamePersonFolder = { id, newName ->
                folders = folders.map {
                    if (it.id == id) it.copy(name = normalizeAiFolderName(newName)) else it
                }
            },
            onDeletePersonFolder = { id -> folders = folders.filterNot { it.id == id } },
            onDeleteEmptyFolders = { ids ->
                val before = folders.size
                folders = folders.filterNot { it.id in ids.toSet() && it.itemIds.isEmpty() }
                before - folders.size
            },
            onMoveAudioToFolder = { itemId, targetId ->
                folders = folders.map { folder ->
                    val without = folder.itemIds.filterNot { it == itemId }
                    if (folder.id == targetId) folder.copy(itemIds = without + itemId)
                    else folder.copy(itemIds = without)
                }
            },
            getFolders = { folders }
        )

    @Test
    fun `3363 rename and delete of missing playlist fail explicitly`() {
        seed("_playlists", emptyList<Playlist>())
        assertTrue(
            commit(OrganizerMutation.RenamePlaylist("gone", "قديمة", "جديدة")).isFailure
        )
        assertTrue(
            commit(OrganizerMutation.DeletePlaylist("gone", "قديمة", 3)).isFailure
        )
    }

    @Test
    fun `3363 add to playlist missing target or partial items adds nothing`() {
        val a1 = track("a1")
        seed("_allAudios", listOf(a1))
        seed("_playlists", listOf(Playlist(id = "pl1", name = "قائمتي")))

        assertTrue(
            commit(
                OrganizerMutation.AddToPlaylist(
                    "gone", "مفقودة", MediaType.AUDIO, listOf("a1"), listOf(a1.title)
                )
            ).isFailure
        )

        val partial = commit(
            OrganizerMutation.AddToPlaylist(
                "pl1", "قائمتي", MediaType.AUDIO,
                listOf("a1", "missing"), listOf(a1.title, "مفقود")
            )
        )
        assertTrue(partial.isFailure)
        assertTrue(mediaVm.playlists.value.first { it.id == "pl1" }.items.isEmpty())
    }

    @Test
    fun `3363 add to playlist zero added is failure and full add succeeds`() {
        val a1 = track("a1")
        seed("_allAudios", listOf(a1))
        seed("_playlists", listOf(Playlist(id = "pl1", name = "قائمتي", items = listOf(a1))))

        val zero = commit(
            OrganizerMutation.AddToPlaylist(
                "pl1", "قائمتي", MediaType.AUDIO, listOf("a1"), listOf(a1.title)
            )
        )
        assertTrue(zero.isFailure)

        seed("_playlists", listOf(Playlist(id = "pl1", name = "قائمتي")))
        val ok = commit(
            OrganizerMutation.AddToPlaylist(
                "pl1", "قائمتي", MediaType.AUDIO, listOf("a1"), listOf(a1.title)
            )
        )
        assertTrue(ok.isSuccess)
        assertEquals(1, mediaVm.playlists.value.first { it.id == "pl1" }.items.size)
    }

    @Test
    fun `3363 deleting empty folders zero or partial is not success`() {
        folders = listOf(
            AiPersonFolder(id = "f1", name = "فارغ", itemIds = emptyList()),
            AiPersonFolder(id = "f2", name = "ممتلئ", itemIds = listOf("a1"))
        )
        assertTrue(
            commit(OrganizerMutation.DeleteEmptyFolders(listOf("gone"), listOf("مفقود")))
                .isFailure
        )
        val partial = commit(
            OrganizerMutation.DeleteEmptyFolders(listOf("f1", "f2"), listOf("فارغ", "ممتلئ"))
        )
        assertTrue(partial.isFailure)
        assertEquals(listOf("f2"), folders.map { it.id })

        folders = listOf(AiPersonFolder(id = "f3", name = "فارغ", itemIds = emptyList()))
        assertTrue(
            commit(OrganizerMutation.DeleteEmptyFolders(listOf("f3"), listOf("فارغ")))
                .isSuccess
        )
    }

    @Test
    fun `3363 person folder mutations verify target at execution`() {
        seed("_allAudios", listOf(track("a1")))
        folders = listOf(AiPersonFolder(id = "f1", name = "زيد", itemIds = emptyList()))

        assertTrue(
            commit(OrganizerMutation.RenamePersonFolder("gone", "قديم", "جديد")).isFailure
        )
        assertTrue(
            commit(OrganizerMutation.DeletePersonFolder("gone", "قديم", 0)).isFailure
        )
        assertTrue(
            commit(
                OrganizerMutation.MoveAudioToPersonFolder(
                    itemId = "a1", itemTitle = "مقطع a1", sourceFolderName = null,
                    targetFolderId = "gone", targetFolderName = "مفقود"
                )
            ).isFailure
        )
        assertTrue(
            commit(
                OrganizerMutation.MoveAudioToPersonFolder(
                    itemId = "missing", itemTitle = "مفقود", sourceFolderName = null,
                    targetFolderId = "f1", targetFolderName = "زيد"
                )
            ).isFailure
        )
        val moved = commit(
            OrganizerMutation.MoveAudioToPersonFolder(
                itemId = "a1", itemTitle = "مقطع a1", sourceFolderName = null,
                targetFolderId = "f1", targetFolderName = "زيد"
            )
        )
        assertTrue(moved.isSuccess)
        assertEquals(listOf("a1"), folders.first { it.id == "f1" }.itemIds)
    }

    @Test
    fun `3363 remove from playlist verifies playlist and item`() {
        val a1 = track("a1")
        seed(
            "_playlists",
            listOf(Playlist(id = "pl1", name = "قائمتي", items = listOf(a1)))
        )
        assertTrue(
            commit(
                OrganizerMutation.RemoveFromPlaylist(
                    "gone", "مفقودة", MediaType.AUDIO, "a1", a1.title
                )
            ).isFailure
        )
        assertTrue(
            commit(
                OrganizerMutation.RemoveFromPlaylist(
                    "pl1", "قائمتي", MediaType.AUDIO, "missing", "مفقود"
                )
            ).isFailure
        )
        assertTrue(
            commit(
                OrganizerMutation.RemoveFromPlaylist(
                    "pl1", "قائمتي", MediaType.AUDIO, "a1", a1.title
                )
            ).isSuccess
        )
        assertTrue(mediaVm.playlists.value.first { it.id == "pl1" }.items.isEmpty())
    }
}
