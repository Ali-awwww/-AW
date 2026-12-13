package com.example.media

import org.junit.Test

/**
 * قياس أداء الجولة 24 (حزمة D): مكتبة متنوعة 10 آلاف —
 * بحث انتقائي، شجرة مجلدات، تجميع ألبومات، فرز مقاطع
 * ألبوم كبير، دمج/مصالحة مسح. أرقام مطبوعة بلا حدود هشّة.
 */
class Round24dPerfBenchTest {

    private val words = listOf(
        "الإيمان", "التوحيد", "الصبر", "الصلاة", "الزكاة", "الصيام",
        "الحج", "الأخلاق", "السيرة", "الفقه", "التفسير", "الحديث",
        "العقيدة", "الرقائق", "الأسرة", "الشباب", "القلب", "النفس",
        "الآخرة", "الدنيا", "الجنة", "النار", "التوبة", "الاستغفار",
        "الشكر", "الرضا", "اليقين", "التوكل", "الإخلاص", "الصدق"
    )
    private val speakers = listOf(
        "سمير مصطفى", "محمد حسان", "مشاري العفاسي", "صالح الفوزان",
        "عبد الرزاق البدر", "محمد العريفي", "سعد الغامدي", "ماهر المعيقلي"
    )

    private fun items(n: Int): List<MediaItemData> = (0 until n).map { i ->
        val w1 = words[i % words.size]
        val w2 = words[(i / words.size) % words.size]
        val speaker = speakers[i % speakers.size]
        MediaItemData(
            id = "id_$i",
            title = "محاضرة $w1 و$w2 رقم ${i % 997} شرح وباب",
            artistOrDesc = "$speaker — سلسلة ${i % 120}",
            mediaUri = "content://media/external/audio/media/$i",
            artworkUri = "",
            durationMs = 60_000L + i * 137L,
            mediaType = MediaType.AUDIO,
            category = "محاضرات",
            artist = speaker,
            addedAtMs = 1_700_000_000_000L + i * 1000L,
            album = "سلسلة $w1 ${i % 300}",
            trackNumber = (i % 40) + 1,
            discNumber = (i % 3) + 1,
            folderPath = "Download/$speaker/سلسلة ${i % 100}/",
            sourceChannel = "قناة $speaker"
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
        println("BENCH24D $label medianMs=${"%.2f".format(medianMs)} sink=$sink")
    }

    @Test
    fun `bench library paths at 10k`() {
        val items = items(10_000)
        val index = LibrarySearchIndex(items)
        // بحث انتقائي: كلمة نادرة نسبياً + رقم.
        bench("searchSelective10k", 15) {
            index.filter("الاستغفار ٤٢").size
        }
        bench("searchCommon10k", 15) { index.filter("محاضرة الإيمان").size }
        bench("searchNoMatch10k", 15) { index.filter("البرمجة").size }
        bench("folderTreeBuild10k", 7) {
            buildFolderTree(items).root.totalCount
        }
        bench("groupAlbums10k", 7) {
            groupAlbums(items, includeUnknown = true).size
        }
        bench("sortAlbumTracks10kOneAlbum", 7) {
            sortAlbumTracks(items).size
        }
        bench("mergeScanned10k", 7) {
            mergeScannedTracks(items, items).alreadyPresentCount
        }
        bench("reconcile10k", 7) {
            reconcileScannedLibrary(
                items.map { it.copy(id = "mediastore_audio_${it.id}") },
                items.map { it.copy(id = "mediastore_audio_${it.id}") },
                authoritative = true
            ).items.size
        }
        bench("sortTitleWarm10k", 7) {
            sortLibraryItems(items, LibrarySort.TITLE).size
        }
        // مراجع الأسلوب القديم مكررة هنا للمقارنة قبل/بعد
        // في التشغيل نفسه (تشغيل «قبل» المستقل قُتل OOM
        // تحت حمل الحزم المتوازية — انظر تقرير الحزمة).
        val haystacks = items.map { librarySearchHaystack(it) }
        bench("searchOldFullScanSelective10k", 15) {
            val tokens = librarySearchTokens("الاستغفار ٤٢")
            haystacks.count { h -> tokens.all { it in h } }
        }
        bench("searchOldFullScanNoMatch10k", 15) {
            val tokens = librarySearchTokens("البرمجة")
            haystacks.count { h -> tokens.all { it in h } }
        }
        bench("sortAlbumTracksOldCollatorCompare10k", 7) {
            val collator = java.text.Collator.getInstance(
                java.util.Locale.forLanguageTag("ar")
            )
            items.sortedWith(
                compareBy<MediaItemData> {
                    if (it.discNumber > 0) it.discNumber else 1
                }
                    .thenBy { it.trackNumber == 0 }
                    .thenBy { it.trackNumber }
                    .thenBy(collator) { it.title }
            ).size
        }
        val exclusions = (0 until 200).map {
            folderExclusionKey("Download/مجلد مستبعد $it/")
        }.toSet()
        bench("exclusionsOldPerRow10kx200", 7) {
            items.count {
                isExcludedItem(it.mediaUri, it.folderPath, exclusions)
            }
        }
        val prepared = PreparedExclusions(exclusions)
        bench("exclusionsPrepared10kx200", 7) {
            items.count { prepared.isExcluded(it.mediaUri, it.folderPath) }
        }
        bench("searchIndexBuildWithWordIndex10k", 7) {
            LibrarySearchIndex(items).filter("الاستغفار").size
        }
    }
}
