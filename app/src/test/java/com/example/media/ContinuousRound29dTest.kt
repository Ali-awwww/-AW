package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.acos
import kotlin.math.sin

/**
 * الجولة 29 (حزمة D) — مجلد الشخص وبصمة الصوت
 * والمكتبة وحالات واتساب:
 * - «حالات واتساب» وسم تطبيق (مجلد + قناة) كان
 *   يُحسَب شخصاً فيخلط حالات أشخاص مختلفين.
 * - اقتراحات تعارض إشارة واحدة (قناة/غلاف مع اسم
 *   مختلف) وتقريبي غير وحيد ودمج ألبومين بالاسم
 *   وحده: أسئلة غريبة خلاف قاعدة علي (لا اقتراح
 *   إلا بثقة عالية) — قياس قبل/بعد بعدد الأسئلة.
 */
class ContinuousRound29dTest {

    private fun item(
        id: String,
        title: String = "مقطع $id",
        artist: String = "",
        mediaType: MediaType = MediaType.AUDIO,
        channel: String = "",
        folderPath: String = ""
    ) = MediaItemData(
        id = id, title = title, artistOrDesc = "",
        mediaUri = "content://media/$id", artworkUri = "",
        mediaType = mediaType, artist = artist,
        sourceChannel = channel, folderPath = folderPath
    )

    private fun vec(vararg entries: Pair<Int, Float>): FloatArray {
        val vector = FloatArray(192)
        for ((index, value) in entries) vector[index] = value
        return l2Normalize(vector)
    }

    private fun atAngle(
        axis: Int,
        toward: Int,
        cosine: Float
    ): FloatArray {
        val sine = sin(acos(cosine.toDouble())).toFloat()
        return vec(axis to cosine, toward to sine)
    }

    // ---- «حالات واتساب» ليست شخصاً ----

    @Test
    fun `saved whatsapp statuses do not form a fake person`() {
        // كما يبنيها addWhatsAppStatusToLibrary حرفياً:
        // مجلد وقناة وفئة «حالات واتساب» لكل حالة.
        val items = (1..3).map { index ->
            item(
                id = "wa_$index",
                title = "VID-20261214-WA000$index",
                mediaType = MediaType.VIDEO,
                channel = "حالات واتساب",
                folderPath = "Download/MediaPlayer/حالات واتساب/"
            )
        }
        for (status in items) {
            assertEquals("", resolveArtistName(status).first)
        }
        assertEquals("", personChannelKey("حالات واتساب"))
        // قناة حقيقية تعود موحَّدة كما كانت.
        assertEquals(
            normalizePersonName("قناة سمير مصطفى"),
            personChannelKey("قناة سمير مصطفى")
        )
        val result = groupPersonFolders(
            items, mediaType = MediaType.VIDEO
        )
        // مجموعة «غير معروف» واحدة بلا اسم ولا ثقة
        // مدّعاة، ولا مجلد «شخص» اسمه حالات واتساب.
        assertEquals(1, result.groups.size)
        assertEquals("", result.groups.single().name)
        assertEquals(
            PersonFolderConfidence.UNKNOWN,
            result.groups.single().confidence
        )
        assertTrue(result.suggestions.isEmpty())
    }

    @Test
    fun `whatsapp channel gives no speaker album bonus`() {
        val seeds = (0 until 4).map {
            item(id = "seed$it", channel = "حالات واتساب")
        }
        val stranger = item(id = "stranger", channel = "حالات واتساب")
        val prints = seeds.associate {
            personTrackKey(it) to TrackVoiceprint(
                personTrackKey(it), vec(0 to 1f), 0.9f
            )
        } + mapOf(
            personTrackKey(stranger) to TrackVoiceprint(
                personTrackKey(stranger),
                // درجة صوت 0.435: دون عتبة السؤال 0.45،
                // ومكافأة قناة 0.035 كانت ترفعها سؤالاً.
                atAngle(0, 1, 0.435f), 0.9f
            )
        )
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_1", name = "شخص",
                    seedTrackKeys = seeds.map { personTrackKey(it) },
                    mediaType = MediaType.AUDIO
                )
            ),
            seeded = true
        )
        val result = assignSpeakerAlbums(
            seeds + stranger, prints, state,
            mediaType = MediaType.AUDIO
        )
        val assignment = result.unclassified
            .first { it.track.id == "stranger" }
        assertEquals(
            AlbumAssignReason.UNCLASSIFIED, assignment.reason
        )
        assertNull(assignment.suggestedAlbumId)
    }

    // ---- لا سؤال بثقة منخفضة ----

    @Test
    fun `one channel many named people asks nothing`() {
        val names = listOf(
            "سمير مصطفى", "صالح الفوزان", "مشاري العفاسي",
            "عبد الرحمن السديس", "محمد أيوب"
        )
        val items = names.mapIndexed { index, name ->
            item(
                id = "$index", artist = name,
                channel = "قناة سمير مصطفى"
            )
        }
        val result = groupPersonFolders(items)
        assertEquals(5, result.groups.size)
        // قبل الجولة 29: سؤال لكل زوج = 10 أسئلة.
        assertTrue(result.suggestions.isEmpty())
    }

    @Test
    fun `one cover many named people asks nothing`() {
        val hash = 0x123456789L
        val names = listOf(
            "سمير مصطفى", "صالح الفوزان", "مشاري العفاسي",
            "عبد الرحمن السديس", "محمد أيوب"
        )
        val items = names.mapIndexed { index, name ->
            item(id = "$index", artist = name)
        }
        val hashes = items.associate { personTrackKey(it) to hash }
        val result = groupPersonFolders(items, coverHashes = hashes)
        assertEquals(5, result.groups.size)
        assertTrue(result.suggestions.isEmpty())
    }

    @Test
    fun `same channel and same cover with alias name still asks`() {
        val hash = 0x123456789L
        val items = listOf(
            item(
                id = "1", artist = "سمير مصطفى",
                channel = "قناة سمير مصطفى"
            ),
            item(
                id = "2", artist = "أبو معاذ",
                channel = "قناة سمير مصطفى"
            )
        )
        val hashes = items.associate { personTrackKey(it) to hash }
        val result = groupPersonFolders(items, coverHashes = hashes)
        assertEquals(2, result.groups.size)
        // إشارتان متفقتان والاسم وحده مختلف: سؤال واحد.
        assertEquals(1, result.suggestions.size)
    }

    @Test
    fun `fuzzy name matching several people asks nothing`() {
        val items = listOf(
            item(id = "1", artist = "عبد الرحمن الحلبي"),
            item(id = "2", artist = "عبد الرحمن الحلابي"),
            item(id = "3", artist = "عبد الرحمن الحلبيي")
        )
        val result = groupPersonFolders(items)
        assertEquals(3, result.groups.size)
        assertTrue(result.suggestions.isEmpty())
    }

    @Test
    fun `same album name without voice evidence asks nothing`() {
        val seedsA = (0 until 3).map { item(id = "sa$it") }
        val seedsB = (0 until 3).map { item(id = "sb$it") }
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_1", name = "محمد أحمد",
                    seedTrackKeys = seedsA.map { personTrackKey(it) },
                    mediaType = MediaType.AUDIO
                ),
                SpeakerAlbumDef(
                    id = "album_2", name = "محمد أحمد",
                    seedTrackKeys = seedsB.map { personTrackKey(it) },
                    mediaType = MediaType.AUDIO
                )
            ),
            seeded = true
        )
        // بلا أي بصمة: كان الاسم وحده يولّد سؤال دمج.
        val noPrints = assignSpeakerAlbums(
            seedsA + seedsB, emptyMap(), state,
            mediaType = MediaType.AUDIO
        )
        assertTrue(noPrints.mergeSuggestions.isEmpty())
        // بصمات طرف واحد فقط: لا دليل مقارن أيضاً.
        val oneSide = seedsA.associate {
            personTrackKey(it) to TrackVoiceprint(
                personTrackKey(it), vec(0 to 1f), 0.9f
            )
        }
        val halfPrints = assignSpeakerAlbums(
            seedsA + seedsB, oneSide, state,
            mediaType = MediaType.AUDIO
        )
        assertTrue(halfPrints.mergeSuggestions.isEmpty())
    }

    // ---- قصّ مسح المجلد معلن لا صامت ----

    @Test
    fun `folder scan depth and cap truncation are announced`() {
        fun dir(id: String) = FolderDocEntry(
            id, id, "vnd.android.document/directory", true
        )
        fun file(id: String) = FolderDocEntry(
            id, "$id.mp3", "audio/mpeg", false
        )
        // عمق: جذر/أ/ب/ج بحد عمق 1 — ب وراء الحد.
        val tree = mapOf(
            "root" to listOf(dir("a")),
            "a" to listOf(dir("b"), file("f1")),
            "b" to listOf(file("f2"))
        )
        var truncated = false
        val found = collectFolderMediaDocs(
            "root", maxDepth = 1,
            onTruncated = { truncated = true }
        ) { tree[it].orEmpty() }
        assertEquals(listOf("f1"), found.map { it.docId })
        assertTrue(truncated)

        // عدد: سقف 2 وثلاثة ملفات — قصّ.
        truncated = false
        val capped = collectFolderMediaDocs(
            "root", maxFiles = 2,
            onTruncated = { truncated = true }
        ) { listOf(file("x1"), file("x2"), file("x3")) }
        assertEquals(2, capped.size)
        assertTrue(truncated)

        // بلوغ السقف تماماً عند آخر ملف: كامل لا قصّ.
        truncated = false
        val exact = collectFolderMediaDocs(
            "root", maxFiles = 2,
            onTruncated = { truncated = true }
        ) { listOf(file("y1"), file("y2")) }
        assertEquals(2, exact.size)
        assertTrue(!truncated)
    }

    // ---- تقدم حفظ/قراءة حالات واتساب ----

    @Test
    fun `whatsapp save percent moves inside one large status`() {
        // حالة واحدة: 0 ثم نصف البايتات ثم كاملة.
        assertEquals(0, whatsAppSavePercent(0, 1, 0L, 1000L))
        assertEquals(50, whatsAppSavePercent(0, 1, 500L, 1000L))
        assertEquals(99, whatsAppSavePercent(0, 1, 999L, 1000L))
        assertEquals(100, whatsAppSavePercent(1, 1, 0L, 1000L))
        // دفعة 4: ثانية في منتصفها = 37.
        assertEquals(37, whatsAppSavePercent(1, 4, 500L, 1000L))
        // حجم مجهول: لا تقدم مخترع داخل الحالة.
        assertEquals(25, whatsAppSavePercent(1, 4, 500L, -1L))
        // منسوخ أكبر من المعروف يُقصّ عند حصة الحالة.
        assertEquals(50, whatsAppSavePercent(1, 4, 5000L, 1000L))
    }

    @Test
    fun `whatsapp stream copy reports copied bytes`() {
        val data = ByteArray(200_000) { (it % 251).toByte() }
        val out = java.io.ByteArrayOutputStream()
        val reports = mutableListOf<Long>()
        val copied = copyWhatsAppStreamWithProgress(
            java.io.ByteArrayInputStream(data), out
        ) { reports.add(it) }
        assertEquals(data.size.toLong(), copied)
        assertTrue(out.toByteArray().contentEquals(data))
        assertTrue(reports.size > 1)
        assertEquals(data.size.toLong(), reports.last())
        assertTrue(reports.zipWithNext().all { (a, b) -> b > a })
    }

    @Test
    fun `whatsapp scan percent covers folders then durations`() {
        assertEquals(0, whatsAppScanPercent(0, 2, 0, 1))
        assertEquals(25, whatsAppScanPercent(1, 2, 0, 1))
        assertEquals(50, whatsAppScanPercent(2, 2, 0, 10))
        assertEquals(75, whatsAppScanPercent(2, 2, 5, 10))
        assertEquals(100, whatsAppScanPercent(2, 2, 10, 10))
        assertEquals(100, whatsAppScanPercent(0, 0, 0, 0))
    }

    // ---- وسوم/غلاف يدوي لا يعبر النوعين ----

    @Test
    fun `manual tags and artwork stay with their media type`() {
        val uri = "content://media/same"
        val oldAudio = item(
            id = "same", mediaType = MediaType.AUDIO
        ).copy(
            mediaUri = uri, manualArtist = "سمير مصطفى",
            artworkUri = "file:///cache/manual_same.jpg"
        )
        val oldVideo = item(
            id = "same", mediaType = MediaType.VIDEO
        ).copy(
            mediaUri = uri, manualArtist = "صالح الفوزان",
            artworkUri = "file:///cache/manual_same.jpg"
        )
        // معرّفات جديدة بعد مزامنة: المطابقة بالرابط+النوع.
        val newAudio = item(
            id = "new-a", mediaType = MediaType.AUDIO
        ).copy(mediaUri = uri)
        val newVideo = item(
            id = "new-v", mediaType = MediaType.VIDEO
        ).copy(mediaUri = uri)
        val tagged = preserveManualTags(
            listOf(oldAudio, oldVideo), listOf(newVideo, newAudio)
        )
        assertEquals("صالح الفوزان", tagged[0].manualArtist)
        assertEquals("سمير مصطفى", tagged[1].manualArtist)
        val covered = preserveManualArtwork(
            listOf(oldAudio), listOf(newVideo)
        )
        // غلاف الصوت اليدوي لا يعبر إلى نسخة الفيديو.
        assertEquals("", covered.single().artworkUri)
    }

    // ---- قياس مكتبة كبيرة (أرقام قبل/بعد في التقرير) ----

    @Test
    fun `library scale grouping search and sort stay fast`() {
        val names = (0 until 50).map { "شخص رقم $it الحلبي" }
        val items = (0 until 5000).map { index ->
            item(
                id = "$index",
                title = "محاضرة الصبر واليقين $index",
                artist = names[index % names.size],
                channel = "قناة ${index % 20}"
            )
        }
        var started = System.nanoTime()
        val grouped = groupPersonFolders(items)
        val groupMs = (System.nanoTime() - started) / 1_000_000
        assertEquals(50, grouped.groups.size)

        started = System.nanoTime()
        val index = LibrarySearchIndex(items)
        val indexMs = (System.nanoTime() - started) / 1_000_000
        started = System.nanoTime()
        var hits = 0
        repeat(20) { hits += index.filter("محاضرة الصبر").size }
        val searchMs = (System.nanoTime() - started) / 1_000_000
        assertEquals(5000 * 20, hits)

        started = System.nanoTime()
        val sorted = sortLibraryItems(items, LibrarySort.TITLE)
        val sortMs = (System.nanoTime() - started) / 1_000_000
        assertEquals(5000, sorted.size)
        println(
            "R29D group5000=${groupMs}ms index5000=${indexMs}ms " +
                "search20x5000=${searchMs}ms sort5000=${sortMs}ms"
        )
        // حدود واسعة ضد الانفجار التربيعي لا قياس جهاز.
        assertTrue(groupMs < 10_000)
        assertTrue(searchMs < 10_000)
        assertTrue(sortMs < 10_000)
    }
}
