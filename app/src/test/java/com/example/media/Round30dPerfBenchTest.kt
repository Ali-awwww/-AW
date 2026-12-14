package com.example.media

import org.junit.Test

/**
 * قياس أداء الجولة 30 (حزمة D): بحث مكتبة 10 آلاف
 * بدلو محارف الكلمات، وفرز عنوان/فنان/ألبوم/مجلد
 * بمذكرة مفاتيح محلية، وإزالة تكرار حالات واتساب
 * بالمطابقة المتسامحة. أرقام مطبوعة بلا حدود هشّة،
 * والتكافؤ مختبَر في ContinuousRound30dTest.
 */
class Round30dPerfBenchTest {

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
        println(
            "BENCH30D $label medianMs=" +
                "${"%.2f".format(medianMs)} sink=$sink"
        )
    }

    @Test
    fun `bench round30d library search and sort`() {
        val items = (0 until 10_000).map { i ->
            MediaItemData(
                id = "id_$i",
                title = "محاضرة رقم ${i % 997} شرح وباب " +
                    "${i % 31} درس ${i % 101}",
                artistOrDesc = "شيخ ${i % 40}",
                mediaUri = "content://media/external/audio/media/$i",
                artworkUri = "",
                durationMs = 60_000L + i,
                mediaType = MediaType.AUDIO,
                artist = "شيخ ${i % 40}",
                album = "سلسلة ${i % 300}",
                trackNumber = (i % 40) + 1,
                folderPath = "Download/شيخ ${i % 40}/" +
                    "سلسلة ${i % 100}/"
            )
        }
        val index = LibrarySearchIndex(items)
        bench("searchCommonToken10k", 9) {
            index.filter("محاضرة").size
        }
        bench("searchTwoTokens10k", 9) {
            index.filter("محاضرة شيخ").size
        }
        bench("searchRareToken10k", 9) {
            index.filter("غيرموجود").size
        }
        bench("sortTitleWarm10k", 7) {
            sortLibraryItems(items, LibrarySort.TITLE).size
        }
        bench("sortArtistWarm10k", 7) {
            sortLibraryItems(items, LibrarySort.ARTIST).size
        }
        bench("sortAlbumWarm10k", 7) {
            sortLibraryItems(items, LibrarySort.ALBUM).size
        }
        bench("sortFolderWarm10k", 7) {
            sortLibraryItems(items, LibrarySort.FOLDER).size
        }

        val statuses = (0 until 500).map { i ->
            WhatsAppStatusItem(
                uri = "content://wa/$i",
                name = "status_${i % 250}.mp4",
                kind = WhatsAppStatusKind.VIDEO,
                sizeBytes = if (i % 2 == 0) -1L else 1000L + i,
                modifiedMs = 1_000_000L + (i % 250)
            )
        }
        bench("whatsappDedupe500", 9) {
            dedupeWhatsAppStatuses(statuses).size
        }
    }
}
