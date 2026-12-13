package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 22 (حزمة C، خطة التفوق 4 + باقي 21) —
 * تحرير وسوم جماعي (شخص/ألبوم بختم يدوي v11)،
 * «إعادة للوسوم الأصلية» عنصراً وجماعياً، تراجع
 * من لقطة، صدق العدّ عند غياب/عدم تغيير، وفصل
 * الصوت/الفيديو الصارم في التحديد ومجلد الشخص.
 */
class ContinuousRound22cTest {

    private fun audio(
        id: String = "mediastore_audio_7",
        title: String = "عنوان المسح",
        artist: String = "فنان المسح",
        album: String = "ألبوم المسح"
    ) = MediaItemData(
        id = id,
        title = title,
        artistOrDesc = formatArtistAlbumDesc(artist, album, false),
        mediaUri = "content://media/external/audio/media/7",
        artworkUri = "",
        durationMs = 60_000L,
        mediaType = MediaType.AUDIO,
        category = MEDIASTORE_CATEGORY,
        isLocal = true,
        artist = artist,
        album = album,
        folderPath = "Download/دروس/"
    )

    private fun video(
        id: String = "mediastore_video_9",
        title: String = "محاضرة مصورة"
    ) = MediaItemData(
        id = id,
        title = title,
        artistOrDesc = "فيديو من الجهاز",
        mediaUri = "content://media/external/video/media/9",
        artworkUri = "",
        durationMs = 120_000L,
        mediaType = MediaType.VIDEO,
        category = MEDIASTORE_CATEGORY,
        isLocal = true,
        folderPath = "Download/دروس/"
    )

    @Test
    fun `bulk person and album stamp manual and rebuild desc`() {
        val item = audio().copy(isFavorite = true)
        val edited = bulkEditedLibraryItem(
            item,
            BulkLibraryTagEdit(artist = " سمير مصطفى ", album = "سلسلة")
        )
        assertEquals("سمير مصطفى", edited.artist)
        assertEquals("سلسلة", edited.album)
        assertEquals("سمير مصطفى — سلسلة", edited.artistOrDesc)
        assertEquals("سمير مصطفى", edited.manualArtist)
        assertEquals("سلسلة", edited.manualAlbum)
        // العنوان والمفضلة وبقية الحقول لا تُمسّ جماعياً.
        assertEquals(item.title, edited.title)
        assertTrue(edited.isFavorite)
        assertNull(edited.manualTitle)
    }

    @Test
    fun `bulk person only leaves album and its manual stamp`() {
        val item = audio().copy(manualAlbum = "ألبوم يدوي")
        val edited = bulkEditedLibraryItem(
            item, BulkLibraryTagEdit(artist = "شخص")
        )
        assertEquals("شخص", edited.artist)
        assertEquals(item.album, edited.album)
        assertEquals("ألبوم يدوي", edited.manualAlbum)
        assertEquals("شخص — ألبوم المسح", edited.artistOrDesc)
    }

    @Test
    fun `bulk clear person stays cleared after rescan`() {
        val edited = bulkEditedLibraryItem(
            audio(), BulkLibraryTagEdit(artist = "", album = "")
        )
        assertEquals("", edited.manualArtist)
        assertEquals("", edited.manualAlbum)
        val reconciled = reconcileScannedLibrary(
            listOf(edited), listOf(audio()), authoritative = true
        ).items.single()
        assertEquals("", reconciled.artist)
        assertEquals("", reconciled.album)
    }

    @Test
    fun `bulk explicit same value still stamps manual`() {
        // قرار جماعي مقصود «هؤلاء لهذا الشخص» يجمّد
        // الشخص ضد مسح لاحق بوسم مختلف.
        val edited = bulkEditedLibraryItem(
            audio(), BulkLibraryTagEdit(artist = "فنان المسح")
        )
        assertEquals("فنان المسح", edited.manualArtist)
        val reconciled = reconcileScannedLibrary(
            listOf(edited),
            listOf(audio(artist = "فنان آخر")),
            authoritative = true
        ).items.single()
        assertEquals("فنان المسح", reconciled.artist)
    }

    @Test
    fun `bulk edit survives rescan reconciliation`() {
        val edited = bulkEditedLibraryItem(
            audio(),
            BulkLibraryTagEdit(artist = "سمير", album = "سلسلة")
        )
        val reconciled = reconcileScannedLibrary(
            listOf(edited),
            listOf(audio(title = "raw", artist = "x", album = "y")),
            authoritative = true
        ).items.single()
        assertEquals("سمير", reconciled.artist)
        assertEquals("سلسلة", reconciled.album)
        // العنوان غير المحرَّر يتبع المسح الجديد.
        assertEquals("raw", reconciled.title)
    }

    @Test
    fun `video bulk person stamps artist only album ignored`() {
        val item = video()
        val edited = bulkEditedLibraryItem(
            item,
            BulkLibraryTagEdit(artist = "سمير مصطفى", album = "سلسلة")
        )
        assertEquals("سمير مصطفى", edited.artist)
        assertEquals("سمير مصطفى", edited.manualArtist)
        // فصل النوعين: لا ألبوم للفيديو ولا ختم له،
        // ووصفه لا يمسّه تعيين الشخص.
        assertEquals("", edited.album)
        assertNull(edited.manualAlbum)
        assertEquals(item.artistOrDesc, edited.artistOrDesc)
        // ألبوم وحده للفيديو = لا تغيير إطلاقاً.
        assertEquals(
            item,
            bulkEditedLibraryItem(
                item, BulkLibraryTagEdit(album = "سلسلة")
            )
        )
    }

    @Test
    fun `bulk transform never crosses media type with same id`() {
        val sameIdAudio = audio(id = "shared_1")
        val sameIdVideo = video(id = "shared_1")
        val items = listOf(sameIdAudio, sameIdVideo)
        val audioOnly = transformLibraryTagCopies(
            items,
            setOf(LibraryItemKey(MediaType.AUDIO, "shared_1"))
        ) {
            bulkEditedLibraryItem(
                it, BulkLibraryTagEdit(artist = "سمير")
            )
        }
        assertEquals("سمير", audioOnly[0].artist)
        assertEquals(sameIdVideo, audioOnly[1])
        val videoOnly = transformLibraryTagCopies(
            items,
            setOf(LibraryItemKey(MediaType.VIDEO, "shared_1"))
        ) {
            bulkEditedLibraryItem(
                it, BulkLibraryTagEdit(artist = "سمير")
            )
        }
        assertEquals(sameIdAudio, videoOnly[0])
        assertEquals("سمير", videoOnly[1].artist)
    }

    @Test
    fun `reset with fresh scan tags restores display clears manual`() {
        val edited = editedLibraryItem(
            audio(),
            LibraryTagEdit("عنوان يدوي", "شخص يدوي", "ألبوم يدوي")
        )!!
        val reset = resetManualTags(edited, audio())
        assertEquals("عنوان المسح", reset.title)
        assertEquals("فنان المسح", reset.artist)
        assertEquals("ألبوم المسح", reset.album)
        assertEquals(
            formatArtistAlbumDesc("فنان المسح", "ألبوم المسح", false),
            reset.artistOrDesc
        )
        assertFalse(hasManualTags(reset))
        // وبعد الإعادة يتبع العنصر مسحه من جديد.
        val reconciled = reconcileScannedLibrary(
            listOf(reset),
            listOf(audio(artist = "فنان جديد")),
            authoritative = true
        ).items.single()
        assertEquals("فنان جديد", reconciled.artist)
    }

    @Test
    fun `reset without fresh clears manual only display stays`() {
        val edited = bulkEditedLibraryItem(
            audio(), BulkLibraryTagEdit(artist = "سمير")
        )
        val reset = resetManualTags(edited, fresh = null)
        assertFalse(hasManualTags(reset))
        // لا أصل معروف الآن: العرض يبقى حتى المسح
        // التالي فيعود للممسوح وحده.
        assertEquals("سمير", reset.artist)
        val reconciled = reconcileScannedLibrary(
            listOf(reset), listOf(audio()), authoritative = true
        ).items.single()
        assertEquals("فنان المسح", reconciled.artist)
    }

    @Test
    fun `reset item without manual tags is untouched`() {
        val item = audio()
        // حتى مع أصل مختلف: الإعادة تمسح اليدوي فقط،
        // لا تحدّث وسوماً تتبع مصدرها أصلاً.
        assertEquals(
            item,
            resetManualTags(item, audio(artist = "آخر"))
        )
    }

    @Test
    fun `reset ignores fresh of other type or id`() {
        val edited = bulkEditedLibraryItem(
            video(), BulkLibraryTagEdit(artist = "سمير")
        )
        val wrongType = audio(id = edited.id)
        val reset = resetManualTags(edited, wrongType)
        assertFalse(hasManualTags(reset))
        assertEquals("سمير", reset.artist)
        val wrongId = video(id = "mediastore_video_10")
        assertEquals(
            "سمير", resetManualTags(edited, wrongId).artist
        )
    }

    @Test
    fun `undo restore returns tag fields keeps current rest`() {
        val before = audio()
        val keys = setOf(before.libraryKey())
        val snapshot = tagSnapshotOf(listOf(before), keys)
        val edited = bulkEditedLibraryItem(
            before, BulkLibraryTagEdit(artist = "سمير", album = "س")
        ).copy(isFavorite = true, artworkUri = "file:///cover.jpg")
        val restored = restoreTagFields(
            edited, snapshot.getValue(before.libraryKey())
        )
        assertEquals(before.title, restored.title)
        assertEquals(before.artist, restored.artist)
        assertEquals(before.album, restored.album)
        assertEquals(before.artistOrDesc, restored.artistOrDesc)
        assertFalse(hasManualTags(restored))
        // مفضلة وغلاف بدّلهما المستخدم بعد العملية يبقيان.
        assertTrue(restored.isFavorite)
        assertEquals("file:///cover.jpg", restored.artworkUri)
    }

    @Test
    fun `bulk counts changed unchanged and missing honestly`() {
        val a = audio(id = "a1")
        val b = bulkEditedLibraryItem(
            audio(id = "a2"), BulkLibraryTagEdit(artist = "سمير")
        )
        val keys = setOf(
            LibraryItemKey(MediaType.AUDIO, "a1"),
            LibraryItemKey(MediaType.AUDIO, "a2"),
            LibraryItemKey(MediaType.AUDIO, "gone"),
            // معرّف a1 بنوع آخر غائب عن هذه القائمة.
            LibraryItemKey(MediaType.VIDEO, "a1")
        )
        val counts = countBulkTagTransform(
            listOf(a, b), keys
        ) {
            bulkEditedLibraryItem(
                it, BulkLibraryTagEdit(artist = "سمير")
            )
        }
        assertEquals(4, counts.requested)
        assertEquals(1, counts.changed)
        assertEquals(1, counts.unchanged)
        assertEquals(2, counts.missing)
    }

    @Test
    fun `outcome message carries partial counts`() {
        val message = bulkTagOutcomeMessage(
            BulkTagOutcome(
                operation = BulkTagOperation.RESET,
                mediaType = MediaType.AUDIO,
                requested = 10,
                changed = 7,
                unchanged = 1,
                missing = 2,
                notRestored = 3,
                failedLists = 1,
                canUndo = true
            )
        )
        assertTrue(message.contains("7 من 10"))
        assertTrue(message.contains("1 بلا تغيير"))
        assertTrue(message.contains("2 لم يعد في المكتبة"))
        assertTrue(message.contains("3 مُسح تحريره"))
        assertTrue(message.contains("تعذّر حفظ 1 قائمة"))
        val clean = bulkTagOutcomeMessage(
            BulkTagOutcome(
                BulkTagOperation.APPLY, MediaType.AUDIO,
                requested = 3, changed = 3, unchanged = 0,
                missing = 0
            )
        )
        assertEquals("طُبّقت الوسوم على 3 من 3", clean)
    }

    @Test
    fun `pending encode decode round trip clear vs untouched`() {
        val params = encodeBulkTagPending(
            MediaType.AUDIO,
            listOf("a1", "a2"),
            BulkLibraryTagEdit(artist = "", album = null)
        )
        val decoded = decodeBulkTagPending(params)!!
        assertEquals(MediaType.AUDIO, decoded.first)
        assertEquals(listOf("a1", "a2"), decoded.second)
        assertEquals("", decoded.third!!.artist)
        assertNull(decoded.third!!.album)
        // الإعادة: بلا تحرير.
        val reset = decodeBulkTagPending(
            encodeBulkTagPending(
                MediaType.VIDEO, listOf("v1"), null
            )
        )!!
        assertEquals(MediaType.VIDEO, reset.first)
        assertNull(reset.third)
        // وصف تالف لا يُفكّ.
        assertNull(decodeBulkTagPending(listOf("AUDIO")))
        assertNull(
            decodeBulkTagPending(
                listOf("BOGUS", "0", "0", "a1")
            )
        )
    }

    @Test
    fun `bulk person keeps person folders split by type`() {
        // صوت وفيديو للشخص نفسه بعد تطبيق جماعي على
        // الصوت: مجلدا شخص منفصلان بالنوع لا مجموعة
        // مختلطة، والفيديو لا يُسحب لمجلد الصوت.
        val audios = listOf(
            bulkEditedLibraryItem(
                audio(id = "a1", artist = "", album = ""),
                BulkLibraryTagEdit(artist = "سمير مصطفى")
            ),
            bulkEditedLibraryItem(
                audio(id = "a2", artist = "", album = ""),
                BulkLibraryTagEdit(artist = "سمير مصطفى")
            )
        )
        val videos = listOf(
            bulkEditedLibraryItem(
                video(id = "v1"),
                BulkLibraryTagEdit(artist = "سمير مصطفى")
            )
        )
        val mixed = groupPersonFolders(audios + videos)
        val samirGroups = mixed.groups.filter {
            it.name.contains("سمير")
        }
        assertEquals(2, samirGroups.size)
        assertTrue(
            samirGroups.all { group ->
                group.tracks.all {
                    it.mediaType == group.mediaType
                }
            }
        )
        assertEquals(
            setOf(MediaType.AUDIO, MediaType.VIDEO),
            samirGroups.map { it.mediaType }.toSet()
        )
        // طلب نوع بعينه يصفّي له وحده ولو خُلطت القائمة.
        val audioOnly = groupPersonFolders(
            audios + videos, mediaType = MediaType.AUDIO
        )
        assertTrue(
            audioOnly.groups.all { group ->
                group.tracks.all {
                    it.mediaType == MediaType.AUDIO
                }
            }
        )
    }

    @Test
    fun `parse media store id respects type prefix`() {
        assertEquals(7L, parseMediaStoreItemId(audio()))
        assertEquals(9L, parseMediaStoreItemId(video()))
        // معرّف صوت على عنصر فيديو لا يُستعلَم في الصوت.
        assertNull(
            parseMediaStoreItemId(
                video(id = "mediastore_audio_7")
            )
        )
        assertNull(
            parseMediaStoreItemId(audio(id = "dl_123"))
        )
    }

    @Test
    fun `dialog fields builder untouched vs clear vs video`() {
        // غير مفعَّل = null لا يُمسّ، مفعَّل فارغ = مسح.
        val untouched = bulkEditFromFields(
            setArtist = false, artist = "سمير",
            setAlbum = false, album = "سلسلة",
            mediaType = MediaType.AUDIO
        )
        assertNull(untouched.artist)
        assertNull(untouched.album)
        val clear = bulkEditFromFields(
            setArtist = true, artist = "",
            setAlbum = true, album = "",
            mediaType = MediaType.AUDIO
        )
        assertEquals("", clear.artist)
        assertEquals("", clear.album)
        // ألبوم الفيديو لا يُرسَل ولو فُعِّل.
        val videoEdit = bulkEditFromFields(
            setArtist = true, artist = "سمير",
            setAlbum = true, album = "سلسلة",
            mediaType = MediaType.VIDEO
        )
        assertEquals("سمير", videoEdit.artist)
        assertNull(videoEdit.album)
    }
}
