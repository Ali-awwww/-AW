package com.example.media

import org.junit.Test

/** قياس أداء الجولة 23 (حزمة E): أرقام مطبوعة، بلا حدود زمنية هشّة. */
class Round23ePerfBenchTest {

    private fun items(n: Int): List<MediaItemData> = (0 until n).map { i ->
        MediaItemData(
            id = "id_$i",
            title = "محاضرة الإيمان والتوحيد رقم $i شرح كتاب التوحيد",
            artistOrDesc = "الشيخ محمد بن صالح — سلسلة الدروس ${i % 50}",
            mediaUri = "content://media/external/audio/media/$i",
            artworkUri = "",
            durationMs = 60_000L + i * 137L,
            mediaType = MediaType.AUDIO,
            category = if (i % 7 == 0) "حالات واتساب" else "محاضرات",
            artist = "الشيخ محمد بن صالح ${i % 200}",
            addedAtMs = 1_700_000_000_000L + i * 1000L,
            album = "سلسلة الدروس العلمية ${i % 300}",
            trackNumber = (i % 40) + 1,
            folderPath = "Download/الشيخ محمد/سلسلة ${i % 100}/",
            sourceChannel = "قناة الدروس ${i % 80}"
        )
    }

    private fun bench(label: String, reps: Int, block: () -> Int) {
        var sink = 0
        repeat(2) { sink += block() }
        val times = LongArray(reps)
        repeat(reps) { r ->
            val t0 = System.nanoTime()
            sink += block()
            times[r] = System.nanoTime() - t0
        }
        times.sort()
        val medianMs = times[reps / 2] / 1_000_000.0
        println("BENCH23E $label medianMs=${"%.2f".format(medianMs)} sink=$sink")
    }

    @Test
    fun `bench library search sort backup at 10k`() {
        val items = items(10_000)
        bench("searchIndexBuild10k", 7) { LibrarySearchIndex(items).filter("الايمان").size }
        val index = LibrarySearchIndex(items)
        bench("searchFilterIndexed10k", 15) { index.filter("الايمان التوحيد").size }
        bench("searchRebuildPerKeystroke10k", 7) {
            LibrarySearchIndex(items).filter("الايمان التوحيد").size
        }
        bench("sortTitle10k", 7) { sortLibraryItems(items, LibrarySort.TITLE).size }
        bench("sortFolder10k", 7) { sortLibraryItems(items, LibrarySort.FOLDER).size }
        bench("sortAlbum10k", 7) { sortLibraryItems(items, LibrarySort.ALBUM).size }
        bench("sortDuration10k", 15) { sortLibraryItems(items, LibrarySort.DURATION).size }
        // بديل فرز العنوان: مقارنة Collator مباشرة بلا مفاتيح.
        bench("sortTitleCollatorDirect10k", 7) {
            val collator = java.text.Collator.getInstance(
                java.util.Locale.forLanguageTag("ar")
            )
            items.sortedWith { a, b ->
                collator.compare(a.title, b.title)
            }.size
        }
        // بديل: مفاتيح CollationKey محفوظة عبر الفرزات.
        val keyCache = HashMap<String, java.text.CollationKey>()
        bench("sortTitleKeyCacheWarm10k", 7) {
            val collator = java.text.Collator.getInstance(
                java.util.Locale.forLanguageTag("ar")
            )
            items.map {
                it to keyCache.getOrPut(it.title) {
                    collator.getCollationKey(it.title)
                }
            }.sortedWith { a, b -> a.second.compareTo(b.second) }
                .size
        }
        bench("normalize10kTitles", 7) {
            var s = 0; for (it in items) s += normalizeSearchText(it.title).length; s
        }
        // مرجع ما قبل الجولة 23: split بتعبير منتظم+ترشيح+ضمّ
        // فوق النص الموحَّد نفسه (تقريب محافظ لكلفة الانهيار).
        bench("normalizeCollapseOldStyle10k", 7) {
            var s = 0
            for (it in items) {
                s += normalizeSearchText(it.title)
                    .split(Regex("\\s+")).filter { w -> w.isNotBlank() }
                    .joinToString(" ").length
            }
            s
        }
        val cache = LibrarySearchIndexCache()
        bench("lazyCacheEmptyQuery10k", 15) {
            cache.filter(items, emptyList()).size
        }
        bench("lazyCacheIndexedFilter10k", 15) {
            cache.filter(items, librarySearchTokens("الايمان")).size
        }
        val json = AppBackup.buildJson(
            items, emptyList(), emptyList(), emptyList(), emptyList(),
            emptyMap(), emptyMap(), "1.0.55", 1L
        )
        println("BENCH23E backupJson10k bytes=${json.toByteArray().size}")
        bench("backupBuildJson10k", 5) {
            AppBackup.buildJson(
                items, emptyList(), emptyList(), emptyList(), emptyList(),
                emptyMap(), emptyMap(), "1.0.55", 1L
            ).length
        }
        bench("backupParse10k", 5) { AppBackup.parse(json)?.audios?.size ?: -1 }
    }
}
