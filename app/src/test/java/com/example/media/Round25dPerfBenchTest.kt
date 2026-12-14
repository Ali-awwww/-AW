package com.example.media

import org.junit.Test

/**
 * قياس أداء الجولة 25 (حزمة D): مقارنة عناوين طبيعية
 * بلا تخصيص مقابل الأسلوب القديم المخصِّص، ومفاتيح
 * تجميع دافئة بـCollator مشترك مقابل إنشاء Collator
 * عند كل طلب، وتجميع ألبومات/شجرة مجلدات/فرز عنوان
 * على 10 آلاف. أرقام مطبوعة بلا حدود هشّة، والتكافؤ
 * مختبَر في ContinuousRound25dTest.
 */
class Round25dPerfBenchTest {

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
            "BENCH25D $label medianMs=" +
                "${"%.2f".format(medianMs)} sink=$sink"
        )
    }

    /** الأسلوب القديم حرفياً: سلاسل وسيطة لكل مقطع رقم. */
    private fun oldNaturalCompare(a: String, b: String): Int {
        fun digitValue(ch: Char): Int? = when (ch) {
            in '0'..'9' -> ch - '0'
            in '٠'..'٩' -> ch - '٠'
            in '۰'..'۹' -> ch - '۰'
            else -> null
        }
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val da = digitValue(a[i])
            val db = digitValue(b[j])
            if (da != null && db != null) {
                var endA = i
                while (endA < a.length && digitValue(a[endA]) != null) {
                    endA++
                }
                var endB = j
                while (endB < b.length && digitValue(b[endB]) != null) {
                    endB++
                }
                val numA = a.substring(i, endA)
                    .map { digitValue(it)!! }.joinToString("")
                    .trimStart('0')
                val numB = b.substring(j, endB)
                    .map { digitValue(it)!! }.joinToString("")
                    .trimStart('0')
                if (numA.length != numB.length) {
                    return numA.length.compareTo(numB.length)
                }
                val byNumber = numA.compareTo(numB)
                if (byNumber != 0) return byNumber
                i = endA
                j = endB
            } else {
                val byChar = a[i].lowercaseChar()
                    .compareTo(b[j].lowercaseChar())
                if (byChar != 0) return byChar
                i++
                j++
            }
        }
        val byRemaining = (a.length - i).compareTo(b.length - j)
        return if (byRemaining != 0) byRemaining else a.compareTo(b)
    }

    @Test
    fun `bench round25d library paths`() {
        val titles = (0 until 10_000).map { i ->
            "الدرس ${10000 - i} من سلسلة ${i % 97} باب ${i % 13}"
        }
        bench("naturalSortOldAllocating10k", 7) {
            titles.sortedWith { a, b -> oldNaturalCompare(a, b) }.size
        }
        bench("naturalSortNewInPlace10k", 7) {
            titles.sortedWith { a, b -> naturalTitleCompare(a, b) }.size
        }

        // مفاتيح دافئة: القديم ينشئ Collator عند كل طلب.
        val warmTitles = (0 until 2_000).map { "عنوان محاضرة رقم $it" }
        warmTitles.forEach { cachedCollationKey(it) }
        bench("collationKeyWarmOldNewCollatorEach2k", 7) {
            var sink = 0
            for (title in warmTitles) {
                val collator = java.text.Collator.getInstance(
                    java.util.Locale.forLanguageTag("ar")
                )
                sink += collator.getCollationKey(title).hashCode()
            }
            sink
        }
        bench("collationKeyWarmSharedCache2k", 7) {
            var sink = 0
            for (title in warmTitles) {
                sink += cachedCollationKey(title).hashCode()
            }
            sink
        }

        val items = (0 until 10_000).map { i ->
            MediaItemData(
                id = "id_$i",
                title = "محاضرة رقم ${i % 997} شرح وباب ${i % 31}",
                artistOrDesc = "شيخ ${i % 40}",
                mediaUri = "content://media/external/audio/media/$i",
                artworkUri = "",
                durationMs = 60_000L + i,
                mediaType = MediaType.AUDIO,
                artist = "شيخ ${i % 40}",
                album = "سلسلة ${i % 300}",
                trackNumber = (i % 40) + 1,
                folderPath = "Download/شيخ ${i % 40}/سلسلة ${i % 100}/"
            )
        }
        bench("groupAlbums10k", 7) {
            groupAlbums(items, includeUnknown = true).size
        }
        bench("folderTreeBuild10k", 7) {
            buildFolderTree(items).root.totalCount
        }
        bench("sortTitleWarm10k", 7) {
            sortLibraryItems(items, LibrarySort.TITLE).size
        }
        bench("sortFolderWarm10k", 7) {
            sortLibraryItems(items, LibrarySort.FOLDER).size
        }
    }
}
