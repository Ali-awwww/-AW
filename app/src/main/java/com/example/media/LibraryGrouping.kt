package com.example.media

import java.util.Locale

/**
 * v1.0.20 (557) — تجميع المكتبة الصوتية في ألبومات وفنانين،
 * عرضاً فقط: دوال نقية تُشتَق من قائمة الصوتيات لحظة
 * العرض، بلا قائمة مخزَّنة ثانية (درس عرض المجلدات:
 * مكتبة واحدة، قائمة واحدة بعد إزالة التكرار).
 *
 * - المفتاح اسم الألبوم / الفنان (مقصوصاً، بلا حساسية
 *   لحالة الأحرف اللاتينية). الجولة 15 (تدقيق 46):
 *   ألبوما فنانين مختلفين بالاسم نفسه لا يندمجان إن دلّ
 *   دليل على أنهما ألبومان (تكرار موضع قرص/رقم بين
 *   فنانين، أو مجلدات منفصلة لكل فنان)؛ والألبوم
 *   التجميعي الحقيقي (مواضع مكمّلة بلا تكرار) يبقى
 *   مجموعة واحدة. بلا دليل ولا حقل `albumArtist` لا
 *   يمكن التمييز فيبقى الدمج — حدّ صادق موثق في
 *   [groupAlbums]. الإملاء المعروض من أول ظهور.
 * - صوت فقط: الفيديو `album`/`artist` "" بالبناء فلا
 *   يظهر هنا أبداً.
 * - ترتيب المقطع داخل الألبوم (جوهر 557 وشكوى Retro):
 *   (قرص، رقم، عنوان) — القرص المجهول (0) يُعامَل قرصاً
 *   أول، والرقم المجهول (0) أخيراً لا أولاً؛ فلا ترتيب
 *   أبجدي داخل الألبوم ولا تجاهل لرقم القرص. هذا الترتيب
 *   خاص بعرض الألبوم — لا خيار فرز جديد في `LibrarySort`.
 * - الغلاف لكل مقطع: التجميع لا يمسّ `artworkUri` أبداً —
 *   كل صف يعرض غلافه هو (انظر اختبار «never rewrites
 *   any track artwork uri»)؛ صورة رأس الألبوم في الواجهة
 *   غلاف أول مقطع كصورة رأس فقط، لا كغلاف للصفوف.
 */

/**
 * يرتّب مقاطع ألبوم واحد: قرص تصاعدياً (المجهول 0
 * كقرص 1)، ثم رقم المقطع تصاعدياً (المجهول 0 أخيراً)،
 * ثم العنوان بترتيب لغة عربية؛ والمتساوون يحفظون ترتيب
 * الإدخال (الفرز مستقر). لا يعدّل المدخَلة أبداً.
 */
fun sortAlbumTracks(items: List<MediaItemData>): List<MediaItemData> {
    // الجولة 24 (أداء): مفتاح تجميع لكل عنوان مرة واحدة
    // من الذاكرة المشتركة بدل مقارنة Collator كاملة
    // عند كل مقارنة فرز — ألبوم/سلسلة بآلاف المقاطع
    // كان يدفعها n log n مرة. الترتيب نفسه حرفياً.
    return items
        .map { it to cachedCollationKey(it.title) }
        .sortedWith(
            compareBy<Pair<MediaItemData, java.text.CollationKey>> {
                if (it.first.discNumber > 0) it.first.discNumber else 1
            }
                // الجولة 25: رقم سالب (وسم تالف) مجهول
                // أخيراً كالصفر، لا متصدّراً قبل الأول.
                .thenBy { it.first.trackNumber <= 0 }
                .thenBy { it.first.trackNumber }
                .thenBy { it.second }
        )
        .map { it.first }
}

/**
 * ألبوم واحد: اسمه ("" لمجموعة «بلا ألبوم» داخل عرض
 * فنان) ومقاطعه بترتيب المقطع. الفنانون مشتقون من
 * المقاطع: مميَّزون غير فارغين بترتيب أول ظهور؛ والعرض
 * يضمّهم بـ «، » (ألبوم تجميعي يظهر فنانيه كلهم).
 */
data class AlbumGroup(
    val album: String,
    val tracks: List<MediaItemData>,
    /**
     * الجولة 15: مفتاح مجموعة ثابت فريد حتى عند تشابه
     * الاسم (ألبومان بالاسم نفسه لفنانين، أو «بدون
     * ألبوم») — لحالة التوسيع ووسوم الاختبار في الواجهة
     * فلا تنتقل حالة بطاقة لأخرى. فارغ لمجموعة مبنية
     * يدوياً خارج [groupAlbums].
     */
    val groupKey: String = ""
) {
    // الجولة 21 (أداء): محسوبة مرة ومخبّأة — كانت
    // تُبنى من جديد عند كل قراءة، وفرز المجموعات
    // يقرأ artistDisplay عند كل مقارنة.
    val artists: List<String> by lazy {
        tracks.map { it.artist.trim() }
            .filter { it.isNotBlank() }
            .distinct()
    }

    val artistDisplay: String by lazy {
        artists.joinToString("، ")
    }
}

/**
 * الجولة 20 (حزمة A، باقي الجولة 19): تبديل توسيع
 * ألبوم في عرض الألبومات بمفتاح مجموعته — الحالة
 * تعيش في الـViewModel طوال الجلسة (كحالة مجلد
 * الشخص) فتبقى عند مغادرة العرض والعودة إليه،
 * وكانت `remember` في الشاشة تُنسى عند فكّ تركيبها.
 */
fun toggleAlbumExpansion(
    expanded: Set<String>,
    groupKey: String
): Set<String> =
    if (groupKey in expanded) expanded - groupKey
    else expanded + groupKey

/**
 * يجمّع الصوتيات في ألبومات: الألبوم الفارغ يُستبعَد
 * افتراضياً؛ ومع `includeUnknown` يجتمع في مجموعة
 * أخيرة باسم "" (تعرضها الواجهة «بدون ألبوم» — الجولة
 * 15: عرض الألبومات يطلبها فلا تختفي مقاطع بلا وسم).
 * المجموعات بترتيب اسم عربي (`Collator`)، والمجهولة
 * أخيراً دائماً؛ والمقاطع في كل مجموعة بترتيب المقطع
 * ([sortAlbumTracks]). لا يعدّل المدخَلة أبداً.
 *
 * ألبوما فنانين بالاسم نفسه (تدقيق 46): لا حقل
 * `albumArtist`، فالفصل بدليل لا بتخمين أعمى:
 * - تكرار موضع (قرص، رقم مقطع معروف) بين فنانين
 *   مختلفين: ألبومان — التجميعي الحقيقي مواضعه مكمّلة.
 * - مجلدات معروفة لكل فنان ومنفصلة تماماً بينهم:
 *   ألبومان (مجلد لكل ألبوم على الجهاز).
 * - غير ذلك (مواضع مكمّلة أو مجهولة ومجلد مشترك/مجهول):
 *   مجموعة واحدة — قد يكون تجميعياً، والفصل الأعمى
 *   كان سيفتّته. حدّ صادق: ألبومان بالاسم نفسه بلا
 *   أرقام وفي مجلد واحد يبقيان مدموجين لانعدام الدليل.
 * عند الفصل: مقاطع بلا فنان مجموعة مستقلة بالاسم نفسه
 * (لا تُنسب لأيٍّ منهما تخميناً)، وكل مجموعة بمفتاح
 * [AlbumGroup.groupKey] فريد.
 */
fun groupAlbums(
    items: List<MediaItemData>,
    includeUnknown: Boolean = false
): List<AlbumGroup> {
    val byAlbum = linkedMapOf<String, MutableList<MediaItemData>>()
    val displayName = mutableMapOf<String, String>()
    for (item in items) {
        if (item.mediaType != MediaType.AUDIO) continue
        val name = item.album.trim()
        if (name.isEmpty() && !includeUnknown) continue
        val key = name.lowercase(Locale.ROOT)
        if (key !in byAlbum) {
            byAlbum[key] = mutableListOf()
            displayName[key] = name
        }
        byAlbum.getValue(key).add(item)
    }
    // الجولة 21 (أداء): مفتاح فنان موحَّد مخبّأ باسم
    // الفنان الخام طوال هذا التجميع — فنان واحد بمئات
    // المقاطع كان يُوحَّد اسمه (توحيد عربي + تقسيم)
    // لكل مقطع، ومرتين في فصل الألبوم المتشابه.
    val artistKeyCache = HashMap<String, String>()
    val groups = mutableListOf<AlbumGroup>()
    for ((key, tracks) in byAlbum) {
        val albumName = displayName.getValue(key)
        if (albumName.isBlank()) {
            groups.add(
                AlbumGroup(
                    album = albumName,
                    tracks = sortAlbumTracks(tracks),
                    groupKey = "unknown-album"
                )
            )
            continue
        }
        groups.addAll(splitSameNameAlbum(key, albumName, tracks, artistKeyCache))
    }
    // الجولة 21 (أداء): مفاتيح تجميع محسوبة مرة لكل
    // مجموعة قبل الفرز، لا مقارنة Collator كاملة
    // (وإعادة بناء artistDisplay) عند كل مقارنة.
    // الجولة 25: من الذاكرة المشتركة الدافئة بدل
    // Collator جديد ومفاتيح باردة عند كل تجميع.
    return groups
        .map { group ->
            Triple(
                group,
                cachedCollationKey(group.album),
                cachedCollationKey(group.artistDisplay)
            )
        }
        .sortedWith { a, b ->
            val aBlank = a.first.album.isBlank()
            val bBlank = b.first.album.isBlank()
            when {
                aBlank != bBlank -> if (aBlank) 1 else -1
                else -> {
                    val byAlbum = a.second.compareTo(b.second)
                    if (byAlbum != 0) byAlbum
                    else a.third.compareTo(b.third)
                }
            }
        }
        .map { it.first }
}

/** مفتاح فنان موحَّد لفصل الألبومات؛ "" لبلا فنان. */
private fun albumArtistKey(
    item: MediaItemData,
    cache: MutableMap<String, String>
): String {
    val artist = item.artist.trim()
    if (artist.isBlank()) return ""
    return cache.getOrPut(artist) {
        normalizePersonName(artist).ifBlank {
            artist.lowercase(Locale.ROOT)
        }
    }
}

/** فصل ألبوم واحد بالاسم نفسه بين فنانين عند قيام الدليل. */
private fun splitSameNameAlbum(
    albumKey: String,
    albumName: String,
    tracks: List<MediaItemData>,
    artistKeyCache: MutableMap<String, String>
): List<AlbumGroup> {
    val byArtist = linkedMapOf<String, MutableList<MediaItemData>>()
    for (track in tracks) {
        byArtist.getOrPut(albumArtistKey(track, artistKeyCache)) {
            mutableListOf()
        }.add(track)
    }
    val namedArtists = byArtist.keys.filter { it.isNotBlank() }
    fun singleGroup(): List<AlbumGroup> = listOf(
        AlbumGroup(
            album = albumName,
            tracks = sortAlbumTracks(tracks),
            groupKey = "album:$albumKey|${namedArtists.singleOrNull().orEmpty()}"
        )
    )
    if (namedArtists.size <= 1) return singleGroup()

    // دليل 1: موضع قرص/رقم معروف مكرر بين فنانين.
    val artistsByPosition = mutableMapOf<Pair<Int, Int>, MutableSet<String>>()
    // الجولة 21: من byArtist الجاهز — لا إعادة توحيد
    // اسم كل مقطع مرة ثانية.
    for ((artistKey, artistTracks) in byArtist) {
        if (artistKey.isBlank()) continue
        for (track in artistTracks) {
            if (track.trackNumber <= 0) continue
            val disc = if (track.discNumber > 0) track.discNumber else 1
            artistsByPosition.getOrPut(disc to track.trackNumber) {
                mutableSetOf()
            }.add(artistKey)
        }
    }
    val duplicatedPosition = artistsByPosition.values.any { it.size > 1 }

    // دليل 2: مجلد معروف لكل فنان، منفصل عن مجلدات غيره.
    val foldersByArtist = namedArtists.associateWith { artistKey ->
        byArtist.getValue(artistKey)
            .map { it.folderPath.trim().trim('/').lowercase(Locale.ROOT) }
            .filter { it.isNotBlank() }
            .toSet()
    }
    val separateFolders = foldersByArtist.values.all { it.isNotEmpty() } &&
        namedArtists.indices.all { i ->
            namedArtists.indices.all { j ->
                i == j || foldersByArtist.getValue(namedArtists[i])
                    .intersect(foldersByArtist.getValue(namedArtists[j]))
                    .isEmpty()
            }
        }

    if (!duplicatedPosition && !separateFolders) return singleGroup()
    return byArtist.entries.map { (artistKey, artistTracks) ->
        AlbumGroup(
            album = albumName,
            tracks = sortAlbumTracks(artistTracks),
            groupKey = "album:$albumKey|$artistKey"
        )
    }
}

/**
 * الجولة 15 (تدقيق 36) — توحيد نص البحث عربياً:
 * الهمزات (أ إ آ ٱ ← ا، ؤ ← و، ئ ← ي)، التاء المربوطة
 * ← هاء، الألف المقصورة ← ياء، حذف التشكيل والتطويل،
 * الترقيم والشرطات والمسارات ← مسافات، ولاتيني صغير.
 * توحيد أحرف فقط — لا حذف ألقاب/كلمات قناة كما في
 * [normalizePersonName]، فبحث «الشيخ» أو «قناة» يبقى
 * بحثاً عنهما فعلاً لا عن فراغ.
 */
fun normalizeSearchText(text: String): String {
    // الجولة 23 (أداء): انهيار المسافات بمرور واحد
    // بدل split بتعبير منتظم + ترشيح + ضمّ (ثلاث
    // تخصيصات لكل حقل من حقول كل مقطع عند بناء
    // فهرس البحث). الناتج حرفياً نفسه: كلمات مفصولة
    // بمسافة واحدة بلا أطراف فارغة.
    val normalized = normalizeArabicChars(text)
    val builder = StringBuilder(normalized.length)
    var pendingSpace = false
    for (ch in normalized) {
        // محارف `\s` نفسها حرفياً لا isWhitespace الأوسع.
        if (ch == ' ' || ch == '\t' || ch == '\n' ||
            ch == '\u000B' || ch == '\u000C' || ch == '\r'
        ) {
            pendingSpace = builder.isNotEmpty()
        } else {
            if (pendingSpace) builder.append(' ')
            pendingSpace = false
            builder.append(ch)
        }
    }
    return builder.toString()
}

/** كلمات استعلام موحَّدة؛ فارغة لاستعلام فارغ/ترقيم فقط. */
fun librarySearchTokens(query: String): List<String> =
    normalizeSearchText(query).split(' ').filter { it.isNotBlank() }

/**
 * هل يطابق مقطع كلمات بحث موحَّدة؟ كل كلمة يجب أن تظهر
 * (جزئياً) في أحد الحقول مجتمعة: العنوان، الوصف/الفنان
 * المعروض، الفنان، الألبوم، قناة المصدر، مجلد الملف،
 * الفئة — فبحث اسم قناة أو مجلد أو ألبوم يجد مقاطعه،
 * وبإملاء همزة/تاء مختلف عن الوسم. كلمات فارغة تطابق
 * الكل (لا بحث). لا يعدّل المقطع.
 */
fun matchesLibrarySearch(
    item: MediaItemData,
    tokens: List<String>
): Boolean {
    if (tokens.isEmpty()) return true
    val haystack = librarySearchHaystack(item)
    return tokens.all { it in haystack }
}

/**
 * الجولة 20 (حزمة D، أداء) — نص بحث المقطع الموحَّد
 * وحده، بلا مطابقة. كان يُبنى من جديد لكل مقطع مع كل
 * ضغطة حرف (ضمّ 7 حقول + توحيد عربي + تقسيم وضمّ).
 * الفهرس أدناه يبنيه مرة واحدة عند تغيّر
 * القائمة، والمطابقة بعدها فحص احتواء فقط.
 */
fun librarySearchHaystack(item: MediaItemData): String =
    librarySearchHaystack(item, null)

/**
 * الجولة 21 (أداء) — بصيغة ذاكرة حقول: فنان/ألبوم/
 * قناة/مجلد/فئة تتكرر على آلاف المقاطع، فتوحيدها
 * العربي يُحسَب مرة لكل قيمة مميزة في بناء الفهرس
 * لا لكل مقطع. التكافؤ: توحيد الحقول منفصلة وضمّها
 * بمسافة = توحيد ضمّها بمسافة ثم تقسيمه على
 * المسافات وضمّه — الكلمات نفسها بالترتيب نفسه.
 */
internal fun librarySearchHaystack(
    item: MediaItemData,
    fieldCache: MutableMap<String, String>?
): String {
    fun norm(field: String): String =
        if (fieldCache == null) normalizeSearchText(field)
        else fieldCache.getOrPut(field) { normalizeSearchText(field) }
    return listOf(
        item.title,
        item.artistOrDesc,
        item.artist,
        item.album,
        item.sourceChannel,
        item.folderPath,
        item.category
    ).map { norm(it) }.filter { it.isNotEmpty() }
        .joinToString(" ")
}

/**
 * فهرس بحث قائمة مكتبة: نص موحَّد لكل مقطع محسوب مرة
 * واحدة عند بناء الفهرس (تغيّر القائمة)، لا مع كل حرف
 * بحث. النتيجة مطابقة حرفياً لفلترة
 * [matchesLibrarySearch] مقطعاً مقطعاً — الكلمات نفسها
 * والاحتواء نفسه، والتوقيت فقط يختلف. لا يحتفظ بنسخ
 * من المقاطع بعد الفلترة ولا يعدّل شيئاً.
 */
class LibrarySearchIndex(
    private val items: List<MediaItemData>
) {
    private val haystacks: List<String> = run {
        // ذاكرة حقول لبناء واحد: تُرمى بعده، فلا نمو
        // بلا حدّ ولا قِدم عند تغيّر المكتبة.
        val fieldCache = HashMap<String, String>()
        items.map { librarySearchHaystack(it, fieldCache) }
    }

    /**
     * الجولة 24 (أداء بحث): فهرس كلمات معكوس — كلمة
     * مميزة ← فهارس مقاطعها. كان كل حرف بحث يمسح
     * نص كل مقطع كاملاً (10 آلاف × ~90 محرفاً × كل
     * كلمة استعلام)؛ الآن تُمسح الكلمات المميزة
     * القصيرة وحدها لتوليد مرشحين، ثم يُتحقق من
     * المرشح بنصه الكامل فالنتيجة مطابقة حرفياً
     * للمسح القديم مهما كان. كلمة الاستعلام بلا
     * مسافة دائماً (librarySearchTokens) فاحتواؤها
     * في النص يعني احتواءها في كلمة واحدة منه.
     */
    private val wordPostings: Map<String, IntArray> = run {
        val map = HashMap<String, MutableList<Int>>()
        haystacks.forEachIndexed { index, haystack ->
            if (haystack.isEmpty()) return@forEachIndexed
            // كلمة مكررة في المقطع نفسه مرة واحدة.
            for (word in haystack.split(' ').toSet()) {
                map.getOrPut(word) { mutableListOf() }.add(index)
            }
        }
        map.mapValues { (_, indices) -> indices.toIntArray() }
    }

    /**
     * الجولة 30 (أداء بحث): دلاء محارف — كلمة تحوي
     * كلمة الاستعلام تحوي كل محارفها حتماً، فمسح
     * كلمات دلو أندر محرف في الاستعلام يكفي بدل
     * مسح كل الكلمات المميزة عند كل حرف بحث
     * (عشرات الآلاف في مكتبة كبيرة). المرشحون
     * أنفسهم حرفياً: التحقق الاحتوائي بعده كما هو.
     */
    private val wordsByChar: Map<Char, List<String>> = run {
        val map = HashMap<Char, MutableList<String>>()
        for (word in wordPostings.keys) {
            for (ch in word.toSet()) {
                map.getOrPut(ch) { mutableListOf() }.add(word)
            }
        }
        map
    }

    /** المقاطع المطابقة بترتيب القائمة الأصلي. */
    fun filter(rawTokens: List<String>): List<MediaItemData> {
        // الجولة 25: كلمة فارغة تطابق الكل دلالياً
        // (احتواء فارغ) — فهرس الكلمات كان يعيد
        // فارغاً إن خلت كل النصوص. تُسقَط أولاً.
        val tokens = rawTokens.filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return items
        // كلمة فيها مسافة (مستدعٍ خارجي) لا يغطيها
        // فهرس الكلمات — مسح كامل صادق كما قبل.
        if (tokens.any { ' ' in it }) {
            return items.filterIndexed { index, _ ->
                tokens.all { it in haystacks[index] }
            }
        }
        // عدّاد تطابق لكل مقطع عبر كلمات الاستعلام،
        // وختم يمنع عدّ المقطع مرتين لكلمة واحدة
        // (كلمتا نص مختلفتان تحويانها معاً).
        val matchCounts = IntArray(items.size)
        val seenStamp = IntArray(items.size)
        var stamp = 0
        for (token in tokens) {
            stamp++
            var anyCandidate = false
            // أندر محرف في الكلمة يضيّق المسح؛ محرف
            // غائب من كل الكلمات = لا مرشح أصلاً.
            val bucket = token.toSet()
                .map { wordsByChar[it] }
                .minByOrNull { it?.size ?: 0 }
                ?: emptyList()
            for (word in bucket) {
                if (token !in word) continue
                anyCandidate = true
                for (index in wordPostings.getValue(word)) {
                    if (seenStamp[index] != stamp) {
                        seenStamp[index] = stamp
                        matchCounts[index]++
                    }
                }
            }
            if (!anyCandidate) return emptyList()
        }
        val needed = tokens.size
        return items.filterIndexed { index, _ ->
            matchCounts[index] == needed &&
                tokens.all { it in haystacks[index] }
        }
    }

    /** صيغة الاستعلام الخام. */
    fun filter(query: String): List<MediaItemData> =
        filter(librarySearchTokens(query))
}

/**
 * الجولة 23 (أداء بدء) — ذاكرة فهرس بحث كسولة لقائمة
 * واحدة: كان الفهرس يُبنى عند كل تغيّر قائمة ولو لم
 * يبحث المستخدم أبداً (توحيد 7 حقول × آلاف المقاطع
 * على طريق أول إطار بعد الإقلاع، لقائمتي الصوت
 * والفيديو معاً). الآن يُبنى عند أول بحث فعلي فقط
 * ويُعاد استعماله ما دامت القائمة نفسها (بالهوية —
 * قوائم الحالة تُستبدل لا تُعدَّل)، ويُبنى من جديد
 * عند أول بحث بعد تغيّرها. النتائج مطابقة حرفياً.
 */
class LibrarySearchIndexCache {
    private var cachedItems: List<MediaItemData>? = null
    private var cachedIndex: LibrarySearchIndex? = null

    @Synchronized
    fun filter(
        items: List<MediaItemData>,
        tokens: List<String>
    ): List<MediaItemData> {
        if (tokens.isEmpty()) return items
        val index = cachedIndex?.takeIf { cachedItems === items }
            ?: LibrarySearchIndex(items).also {
                cachedItems = items
                cachedIndex = it
            }
        return index.filter(tokens)
    }
}

/** صيغة الاستعلام الخام؛ للتدفقات استعمل الكلمات الجاهزة. */
fun matchesLibrarySearch(item: MediaItemData, query: String): Boolean =
    matchesLibrarySearch(item, librarySearchTokens(query))

/**
 * فرز الصوتيات في ألبوم لكل شخص (قارئ/شيخ/فنان) —
 * بأمر علي 2026-12-11: «يفرز الملفات الصوتية لكل شخص
 * ألبوم مثلا ألبوم الشيخ كذا».
 *
 * التجميع بالوسم وحده كان يستبعد
 * من لا وسم له، فمحاضرات وتلاوات بلا وسم فنان تختفي
 * من العرض. هنا حلّ اسم الشخص بترتيب ثقة صريح، دون
 * اختراع أسماء:
 * 1. وسم الفنان الوصفي إن وُجد ولم يكن اسماً عاماً
 *    («Unknown» وأخواتها من المسح).
 * 2. مجلد الملف (آخر جزء من مساره النسبي) إن لم يكن
 *    مجلداً عاماً (Music/Download/قرآن/محاضرات…).
 * 3. اسم الملف/العنوان: نمط «الشخص - العنوان» البادئ،
 *    ثم علامة داخلية («بصوت…»/«للشيخ…») في أي موضع،
 *    ثم مقطع أخير بعد فاصل يبدو اسماً وحده.
 * 4. «غير معروف» أخيراً دائماً — لا يُستبعَد مقطع.
 *
 * وتوسعة 2026-12-11 23:05: توحيد صيغ الاسم قبل
 * التجميع ومطابقة تقريبية محافظة ودمج/نقل يدوي محفوظ
 * (انظر [normalizePersonName] و[isFuzzyPersonNameMatch]
 * و[PersonOverrides]).
 *
 * عرضاً فقط كسابقه: يُشتَق من قائمة الصوتيات لحظة
 * العرض، فيشمل المكتبة والمنزّلة (المنزّل يدخل
 * المكتبة بمعرّف dl_) ويتحدث تلقائياً عند الإضافة.
 */
enum class ArtistNameSource { MANUAL, METADATA, FOLDER, FILE_NAME, UNKNOWN }

private val GENERIC_ARTIST_NAMES = setOf(
    "unknown", "<unknown>", "unknown artist", "various artists",
    "غير معروف", "مجهول", "فنان غير معروف",
    // الجولة 29 (حزمة D، صيد أخطاء): «حالات واتساب»
    // وسمٌ يضعه التطبيق نفسه على كل حالة محفوظة
    // (مجلداً وقناة مصدر) — كان يُحسَب اسم شخص فيجمع
    // حالات أشخاص مختلفين في مجلد «شخص» واحد وهمي
    // بثقة عالية (الاسم والقناة متطابقان لأنهما الوسم
    // نفسه)، وهو عين خلط الأصوات الذي شكا منه علي.
    "حالات واتساب"
)

private val GENERIC_FOLDER_NAMES = setOf(
    "music", "download", "downloads", "audio", "audios", "songs",
    "mp3", "media", "ringtones", "notifications", "alarms",
    "podcasts", "recordings", "voice recorder", "whatsapp audio",
    "telegram", "telegram audio", "bluetooth", "documents",
    "quran", "القرآن", "قرآن", "محاضرات", "دروس", "أناشيد",
    "صوتيات", "تسجيلات", "تلاوات", "مقاطع", "ملفات",
    // مجلد الشخص (تشخيص 2026-12-12): مجلدات منصات وأجهزة
    // كانت تُحسَب أسماء أشخاص — «WhatsApp Video» و«Telegram
    // Video» و«MediaPlayer» (مجلد تنزيلات التطبيق نفسه في
    // Download/MediaPlayer) فيتجمع كل شيء تحت «شخص» وهمي.
    "whatsapp video", "whatsapp images", "whatsapp documents",
    "whatsapp", "telegram video", "telegram images",
    "telegram documents", "movies", "dcim", "camera", "pictures",
    "screenshots", "screen recordings", "mediaplayer", "aw player",
    "facebook", "instagram", "tiktok", "snapchat", "youtube",
    "فيديوهات", "صور", "تنزيلات", "تحميلات", "التنزيلات", "جديد",
    // الجولة 29 (حزمة D): مجلد حفظ حالات واتساب
    // (Download/MediaPlayer/حالات واتساب) مجلد تطبيق
    // لا مجلد شخص — انظر GENERIC_ARTIST_NAMES.
    "حالات واتساب"
)

/**
 * مفتاح قناة مصدر صالحة إشارةَ شخص، أو "" لقناة عامة
 * لا تدل على شخص واحد (الجولة 29، حزمة D): «حالات
 * واتساب» وسم التطبيق لكل حالة محفوظة مهما كان
 * صاحبها، فتجميعها قناةً يخلط أشخاصاً مختلفين في
 * مجلد واحد ومكافأةَ قناة في ألبومات الصوت ومعايرةَ
 * أزواج «نفس القناة». القناة الحقيقية تعود موحَّدة
 * كما كانت حرفياً.
 */
fun personChannelKey(channel: String): String {
    val trimmed = channel.trim()
    if (trimmed.isBlank()) return ""
    // الجولة 31: الفحص كان على الخام قبل التوحيد،
    // فصيغة مزيّنة تتسلل: «قناة حالات واتساب» و
    // «حالات واتساب الرسمية» توحيدهما «حالات
    // واتساب» نفسه، و«YouTube Channel» توحيدها
    // منصة لا شخص — تجمع مقاطع غرباء في مجلد
    // «شخص» واحد ومكافأة قناة في ألبومات الصوت.
    // الفحص الآن على الموحَّد ضد العام موحَّداً
    // (أسماء عامة ومجلدات منصات/محتوى معاً: قناة
    // «محاضرات»/«Quran» تنشر لأشخاص كثيرين).
    // الجولة 32: لقب/كلمة قناة وحدها («الشيخ»/
    // «قناة»/«قناة رسمية»/«Official Channel») كانت
    // تنجو من فحص العام لأنها ليست في قوائمه، فتجمع
    // مقاطع غرباء في مجلد «شخص» واحد وتمنح مكافأة
    // قناة في ألبومات الصوت. مفتاح الإشارة وحده
    // يحكم هنا وفي الاسم معاً ([personNameKey]).
    return personNameKey(trimmed)
}

/** مفاتيح قنوات عامة موحَّدة — كسولة بعد التوحيد. */
private val GENERIC_CHANNEL_KEYS: Set<String> by lazy {
    (GENERIC_ARTIST_NAMES + GENERIC_FOLDER_NAMES)
        .map { normalizePersonName(it) }
        .filter { it.isNotBlank() }
        .toSet()
}

/**
 * توحيد صيغ اسم الشخص قبل التجميع (بأمر علي 2026-12-11:
 * محاضرات الشيخ سمير مصطفى منزّلة من أماكن عدة يجب أن
 * تجتمع في مجلد واحد): «الشيخ سمير مصطفى» و«سمير مصطفى»
 * و«سمير مصطفي» مفتاح واحد.
 *
 * التوحيد لمفتاح التجميع فقط — الاسم المعروض أنظف صيغة
 * موجودة فعلاً، لا صيغة مخترعة:
 * - حذف التشكيل (U+064B–U+0652 وU+0670 وعلامات الوقف
 *   القرآنية U+06D6–U+06ED) والتطويل (U+0640).
 * - الهمزات: أ إ آ ٱ ← ا، ؤ ← و، ئ ← ي.
 * - التاء المربوطة ← هاء، الألف المقصورة ← ياء،
 *   والفارسية ی/ک ← ي/ك.
 * - حذف الألقاب البادئة فقط (الشيخ/الدكتور/الأستاذ/
 *   الإمام/القارئ/الحاج/المفتي/العلامة/الداعية/المنشد/
 *   الفنان…، ولو تكررت: «فضيلة الشيخ…») — لقب في وسط
 *   الاسم أو آخره قد يكون اسم عائلة («محمد الشيخ») فلا
 *   يُحذف، محافظةً.
 * - «بن» ← «ابن»، و«عبد X» تُدمج «عبدX» (عبد الرحمن =
 *   عبدالرحمن)، وتوحيد المسافات وحذف الترقيم، وأحرف
 *   لاتينية صغيرة.
 */
private val PERSON_TITLES = setOf(
    "الشيخ", "شيخ", "الشيخه", "الدكتور", "دكتور", "الدكتوره",
    "الاستاذ", "استاذ", "الاستاذه", "الامام", "امام",
    "القاري", "قاري", "الحاج", "الحاجه", "المفتي", "مفتي",
    "العلامه", "علامه", "فضيله", "سماحه", "الداعيه", "داعيه",
    "المنشد", "منشد", "الفنان", "فنان", "المطرب", "مطرب",
    "المعلم", "معلم", "د"
)

private fun normalizeArabicChars(text: String): String {
    val builder = StringBuilder(text.length)
    for (ch in text.lowercase(Locale.ROOT)) {
        when {
            ch in '\u064B'..'\u0652' || ch == '\u0670' ||
                ch in '\u06D6'..'\u06ED' || ch == '\u0640' -> Unit
            ch == 'أ' || ch == 'إ' || ch == 'آ' || ch == 'ٱ' -> builder.append('ا')
            ch == 'ؤ' -> builder.append('و')
            ch == 'ئ' || ch == 'ى' || ch == 'ی' -> builder.append('ي')
            ch == 'ة' -> builder.append('ه')
            ch == 'ک' -> builder.append('ك')
            // الجولة 22: الأرقام العربية المشرقية
            // (٠١٢٣) والفارسية (۰۱۲۳) تُطبَّع إلى
            // الغربية — «الجزء ١» كان لا يجده بحث
            // «الجزء 1» ولا العكس.
            ch in '\u0660'..'\u0669' ->
                builder.append('0' + (ch - '\u0660'))
            ch in '\u06F0'..'\u06F9' ->
                builder.append('0' + (ch - '\u06F0'))
            ch.isLetterOrDigit() || ch.isWhitespace() -> builder.append(ch)
            else -> builder.append(' ')
        }
    }
    return builder.toString()
}

/**
 * كلمات قناة بادئة/لاحقة ليست من اسم الشخص (بصيغتها
 * الموحَّدة): «قناة الشيخ سمير مصطفى الرسمية» و«سمير
 * مصطفى» مفتاح واحد — بهذا تلتقي إشارة القناة بإشارة
 * الاسم في مجلد الشخص.
 */
private val CHANNEL_PREFIX_WORDS = setOf(
    "قناه", "صفحه", "حساب", "مكتبه", "دار", "مركز", "موقع",
    "منصه", "شبكه", "اذاعه", "استوديو", "انتاج", "مؤسسه",
    "channel", "official", "the"
)

private val CHANNEL_SUFFIX_WORDS = setOf(
    "الرسميه", "رسميه", "الرسمي", "رسمي", "official",
    "channel", "tv", "قناه"
)

/** كلمات تبدأ بـ«ال» وليست أداة تعريف — لا تُجرَّد. */
private val AL_STRIP_EXCEPTIONS = setOf(
    "الله", "الياس", "اليسع", "اللات", "العزي", "الان"
)

// الجولة 4: أنماط مجمّعة مرة واحدة — كانت تُبنى من جديد
// لكل مقطع في مسارات حلّ الاسم/التوحيد (آلاف المقاطع).
private val WHITESPACE_REGEX = Regex("\\s+")
private val LEADING_NUMBER_REGEX = Regex("^\\d{1,3}[.\\-_)\\s]+")
private val NAME_TOKEN_SEPARATORS_REGEX =
    Regex("[\\s\\-–—|()\\[\\]{}:،,؛;._/\\\\]+")
private val HASHTAG_NAME_REGEX = Regex("#([\\p{L}]+(?:_[\\p{L}]+){1,3})")

/** مفتاح تجميع الشخص الموحَّد؛ فارغ إن لم يبقَ اسم. */
fun normalizePersonName(name: String): String {
    var tokens = normalizeArabicChars(name)
        .split(WHITESPACE_REGEX)
        .filter { it.isNotBlank() }
        .map { if (it == "بن") "ابن" else it }
    while (tokens.size > 1 && tokens.first() in PERSON_TITLES) {
        tokens = tokens.drop(1)
    }
    // بادئة قناة ثم لقب بعدها: «قناة الشيخ سمير مصطفى».
    while (tokens.size > 1 &&
        (tokens.first() in CHANNEL_PREFIX_WORDS || tokens.first() in PERSON_TITLES)
    ) {
        tokens = tokens.drop(1)
    }
    // لاحقة قناة: «سمير مصطفى الرسمية» / «... Official».
    while (tokens.size > 1 && tokens.last() in CHANNEL_SUFFIX_WORDS) {
        tokens = tokens.dropLast(1)
    }
    // لقب آخر الاسم في اسم من ثلاث كلمات فأكثر لقبٌ لا
    // اسم عائلة غالباً («سمير مصطفى الشيخ» من صفحات
    // فيسبوك)؛ كلمتان («محمد الشيخ») تبقيان كما هما.
    while (tokens.size > 2 && tokens.last() in PERSON_TITLES) {
        tokens = tokens.dropLast(1)
    }
    // كلمة محتوى لاحقة في وسم فنان («سمير مصطفى محاضرات»).
    while (tokens.size > 2 && tokens.last() in CONTENT_WORDS) {
        tokens = tokens.dropLast(1)
    }
    // أدعية لاحقة ليست من الاسم: «سمير مصطفى رحمه الله».
    val honorificTails = listOf(
        listOf("رحمه", "الله", "تعالي"), listOf("حفظه", "الله", "تعالي"),
        listOf("رحمه", "الله"), listOf("حفظه", "الله"),
        listOf("رضي", "الله", "عنه"), listOf("رضي", "الله", "عنها")
    )
    for (tail in honorificTails) {
        if (tokens.size > tail.size && tokens.takeLast(tail.size) == tail) {
            tokens = tokens.dropLast(tail.size)
            break
        }
    }
    // «سمير مصطفى الشيخ رحمه الله»: بعد الدعاء يظهر اللقب.
    while (tokens.size > 2 &&
        (tokens.last() in PERSON_TITLES || tokens.last() in CONTENT_WORDS ||
            tokens.last() in CHANNEL_SUFFIX_WORDS)
    ) {
        tokens = tokens.dropLast(1)
    }
    val merged = mutableListOf<String>()
    var i = 0
    while (i < tokens.size) {
        if (tokens[i] == "عبد" && i + 1 < tokens.size) {
            merged.add("عبد" + tokens[i + 1])
            i += 2
        } else {
            merged.add(tokens[i])
            i++
        }
    }
    // «ال» التعريف تختلف بين المصادر («العفاسي»/«عفاسي»،
    // «السديس»/«سديس») فتُجرَّد من كلمة طولها 5 فأكثر،
    // عدا ما «ال» من أصله (الله/إلياس/اليسع).
    return merged.map { token ->
        if (token.length >= 5 && token.startsWith("ال") &&
            token !in AL_STRIP_EXCEPTIONS
        ) {
            token.drop(2)
        } else {
            token
        }
    }.joinToString(" ")
}

/**
 * مفتاح اسم صالح إشارةَ شخص، أو "" لاسم عام لا يدل
 * على شخص واحد (الجولة 32): لقب وحده («الشيخ»/
 * «الدكتور») أو كلمة قناة وحدها («قناة»/«رسمية»/
 * «Official Channel») أو اسم محتوى/منصة عام
 * («محاضرات»/«حالات واتساب» بصيغة مزيّنة) كان
 * مفتاحه الموحَّد غير فارغ فيجمع غرباء في مجلد
 * «شخص» واحد بثقة الاسم، ويمنح مكافأة اسم/قناة
 * وإسناد «بالاسم» في ألبومات الصوت، وأزواج
 * «نفس الشخص» في المعايرة. [normalizePersonName]
 * نفسه لم يتغيّر: هوية قرارات المستخدم اليدوية
 * (دمج صريح في «الشيخ» مثلاً) تبقى بمفتاحها،
 * والإشارة التخمينية وحدها تُفرَّغ هنا. لقب داخل
 * اسم حقيقي («محمد الشيخ») لا يمسّه شيء.
 */
fun personNameKey(name: String): String =
    if (name.isBlank()) {
        ""
    } else {
        personSignalKey(normalizePersonName(name))
    }

/** [personNameKey] من مفتاح موحَّد جاهز بلا إعادة توحيد. */
internal fun personSignalKey(normalized: String): String {
    if (normalized.isBlank() ||
        normalized in GENERIC_CHANNEL_KEYS
    ) {
        return ""
    }
    val tokens = normalized.split(' ')
    return if (tokens.all { isGenericOnlyToken(it) }) {
        ""
    } else {
        normalized
    }
}

/** كلمة لا تدل وحدها على شخص: لقب أو كلمة قناة. */
private fun isGenericOnlyToken(token: String): Boolean =
    token in PERSON_TITLES || "ال$token" in PERSON_TITLES ||
        token in CHANNEL_PREFIX_WORDS ||
        token in CHANNEL_SUFFIX_WORDS ||
        "ال$token" in CHANNEL_SUFFIX_WORDS

/**
 * عقوبة «قذارة» صيغة الاسم المعروضة: الأقل أنظف. لقب
 * بادئ وتشكيل وتطويل وشرطات سفلية تُعاقَب، والإملاء
 * السليم (ة/ى/همزة) يُكافَأ قليلاً — فبين «سمير مصطفي»
 * و«الشيخ سمير مصطفى» و«سمير مصطفى» تُعرَض الأخيرة.
 */
private fun displayNamePenalty(name: String): Int {
    var penalty = 0
    val firstToken = normalizeArabicChars(name).trim()
        .split(WHITESPACE_REGEX).firstOrNull().orEmpty()
    if (firstToken in PERSON_TITLES) penalty += 100
    penalty += name.count {
        it in '\u064B'..'\u0652' || it == '\u0670' || it == '\u0640'
    } * 10
    if ('_' in name) penalty += 20
    if ("  " in name) penalty += 5
    if (name != name.trim()) penalty += 5
    penalty -= name.count { it == 'ة' || it == 'ى' || it == 'أ' || it == 'إ' || it == 'آ' } * 2
    return penalty
}

/** أنظف صيغة موجودة: عقوبة أقل، ثم تكرار أكثر، ثم أقصر. */
internal fun cleanestDisplayName(variants: List<String>): String {
    val counts = variants.groupingBy { it }.eachCount()
    return variants.distinct().minWithOrNull(
        compareBy<String> { displayNamePenalty(it) }
            .thenByDescending { counts.getValue(it) }
            .thenBy { it.length }
    ).orEmpty()
}

/**
 * أسماء أولى شائعة: اختلاف أيٍّ منها عن آخر اختلافُ شخص
 * لا خطأ إملائي، فلا تُدمج تقريبياً أبداً (محمد ≠ محمود،
 * سليمان ≠ سلمان، أحمد ≠ محمد).
 */
private val COMMON_FIRST_NAMES = setOf(
    "محمد", "محمود", "احمد", "ابراهيم", "اسماعيل", "اسحاق",
    "يعقوب", "يوسف", "سليمان", "سلمان", "عثمان", "علي",
    "حسن", "حسين", "عمر", "عمرو", "خالد", "سعيد", "سمير",
    "مصطفي", "عبدالله", "عبدالرحمن", "كريم", "طارق", "زياد",
    "ناصر", "حسان", "حسام", "رامي", "سامي", "هاني", "وليد",
    "فادي", "شادي", "ماجد", "رائد", "فاطمه", "مريم", "خديجه",
    "عائشه", "حفصه", "زينب", "رقيه", "امينه", "ساره", "هاجر"
)

/**
 * هل الكلمة الموحَّدة اسم أول شائع وحده (الجولة 30)؟
 * «محمد» وحده داخل «محمد أيوب» الوحيد في المكتبة
 * ليس ثقة عالية أنه هو — أسماء أولى شائعة يحملها
 * أشخاص كثيرون خارج المكتبة، فسؤال الدمج عنها
 * تخمين. لقب مميِّز وحده («عفاسي») يبقى سؤالاً.
 */
internal fun isCommonFirstNameToken(normalizedToken: String): Boolean =
    normalizedToken in COMMON_FIRST_NAMES

/** هل يختلف النصان بعملية واحدة: إبدال/إدخال/حذف/قلب جارين؟ */
private fun differsByOneEdit(a: String, b: String): Boolean {
    if (a == b) return false
    if (kotlin.math.abs(a.length - b.length) > 1) return false
    if (a.length == b.length) {
        val diffs = a.indices.filter { a[it] != b[it] }
        if (diffs.size == 1) return true
        if (diffs.size == 2) {
            val (i, j) = diffs
            return j == i + 1 && a[i] == b[j] && a[j] == b[i]
        }
        return false
    }
    val (shorter, longer) = if (a.length < b.length) a to b else b to a
    var i = 0
    var j = 0
    var skipped = false
    while (i < shorter.length && j < longer.length) {
        if (shorter[i] == longer[j]) {
            i++; j++
        } else {
            if (skipped) return false
            skipped = true
            j++
        }
    }
    return true
}

/**
 * مطابقة تقريبية محافظة بين مفتاحين موحَّدين — العتبة:
 * اختلاف حرف واحد (إبدال/إدخال/حذف/قلب جارين) في كلمة
 * واحدة فقط من اسم من كلمتين فأكثر، بشرط:
 * - الكلمة المختلفة طولها 5 أحرف فأكثر في الصيغتين
 *   (محمد/محمود وأحمد/محمد وحسن/حسين وعمر/عمرو كلها
 *   دونه فلا تُدمج)،
 * - الكلمات المطابقة الباقية مجموعها 4 أحرف فأكثر
 *   (مرساة مميِّزة)،
 * - الكلمتان المختلفتان ليستا اسمين أولين شائعين
 *   مختلفين (سليمان/سلمان)، ولا إحداهما الأخرى + «ه»
 *   (كريم/كريمة — شخصان)،
 * - كلمة واحدة مختلفة فقط: اختلاف كلمتين لا يُدمج.
 * اسم من كلمة واحدة لا يُدمج تقريبياً أبداً.
 * مثال يندمج: «سمير مصطفي»/«سمير مصطفا». ولا يندمج:
 * «سمير مصطفي»/«سمير محمود».
 */
fun isFuzzyPersonNameMatch(normalizedA: String, normalizedB: String): Boolean {
    if (normalizedA == normalizedB) return false
    val a = normalizedA.split(' ').filter { it.isNotBlank() }
    val b = normalizedB.split(' ').filter { it.isNotBlank() }
    return isFuzzyPersonNameMatchTokens(a, b)
}

/**
 * الجولة 3 — النسخة بكلمات جاهزة: حلقات الأزواج التربيعية
 * في مجلد الشخص كانت تقسم الاسمين من جديد لكل زوج
 * (عشرات آلاف القسمات لمكتبة كبيرة). القواعد نفسها حرفياً.
 */
fun isFuzzyPersonNameMatchTokens(a: List<String>, b: List<String>): Boolean {
    if (a == b) return false
    if (a.size != b.size || a.size < 2) return false
    val differing = a.indices.filter { a[it] != b[it] }
    if (differing.size != 1) return false
    val idx = differing.single()
    val (wordA, wordB) = a[idx] to b[idx]
    val anchorLength = a.indices.filter { it != idx }.sumOf { a[it].length }
    if (anchorLength < 4) return false
    // كلمة مختلفة من 4 أحرف تُقبل فقط بمرساة قوية (6+):
    // «عبدالرحمن سديس/سديسي» بعد تجريد «ال» يندمج،
    // و«محمد/محمود علي» بمرساة قصيرة لا يندمج.
    if (minOf(wordA.length, wordB.length) < 5 && anchorLength < 6) return false
    if (minOf(wordA.length, wordB.length) < 4) return false
    if (wordA in COMMON_FIRST_NAMES && wordB in COMMON_FIRST_NAMES) return false
    if (wordA == wordB + "ه" || wordB == wordA + "ه") return false
    return differsByOneEdit(wordA, wordB)
}

/**
 * الجولة 4 — أزواج مرشحة للمطابقة التقريبية بلا مسح
 * تربيعي: التقريبي لا يكون إلا باسمين بنفس عدد الكلمات
 * (≥2) وكلمة واحدة مختلفة الموضع، فمفتاح «الكلمات كلها
 * عدا موضعاً واحداً» يجمع كل زوج ممكن حتماً (مجموعة
 * شاملة) والمسند الأصلي يحكم وحده — بلا تغيير دلالة.
 * الأزواج بترتيب (الأول، الثاني) الأصلي نفسه الذي كانت
 * الحلقة التربيعية تمرّ به، فلا يتغير ترتيب الدمج ولا
 * الاقتراحات. قياس قبل: 4000 شخص = 5.7 ث على VM
 * (ContinuousRound4Test).
 */
internal fun <T> fuzzyNameCandidatePairs(
    items: List<T>,
    tokensOf: (T) -> List<String>
): List<Pair<T, T>> {
    val buckets = mutableMapOf<String, MutableList<Int>>()
    items.forEachIndexed { index, item ->
        val tokens = tokensOf(item)
        if (tokens.size < 2) return@forEachIndexed
        for (masked in tokens.indices) {
            val key = buildString {
                append(tokens.size).append(':').append(masked)
                tokens.forEachIndexed { pos, token ->
                    append('\u0001')
                    if (pos != masked) append(token)
                }
            }
            buckets.getOrPut(key) { mutableListOf() }.add(index)
        }
    }
    val packed = sortedSetOf<Long>()
    for (bucket in buckets.values) {
        if (bucket.size < 2) continue
        for (i in bucket.indices) {
            for (j in i + 1 until bucket.size) {
                val (a, b) = if (bucket[i] < bucket[j]) {
                    bucket[i] to bucket[j]
                } else {
                    bucket[j] to bucket[i]
                }
                if (a != b) {
                    packed.add((a.toLong() shl 32) or b.toLong())
                }
            }
        }
    }
    return packed.map { pair ->
        items[(pair shr 32).toInt()] to items[pair.toInt()]
    }
}

private fun isPlausiblePersonName(candidate: String): Boolean {
    val name = candidate.trim()
    if (name.length < 2 || name.length > 48) return false
    if (name.none { it.isLetter() }) return false
    if (name.all { it.isDigit() || it.isWhitespace() }) return false
    if (name.lowercase(Locale.ROOT) in GENERIC_ARTIST_NAMES) return false
    if (name.contains("http", ignoreCase = true)) return false
    return true
}

/**
 * اسم الشخص من مجلد الملف، أو null إن عام/مجهول.
 * يصعد من المجلد الأخير إلى آبائه (حتى 4 مستويات): ملف
 * في «سمير مصطفى/محاضرات/» شخصه سمير لا «محاضرات»،
 * وملف واتساب «WhatsApp/Media/WhatsApp Audio» كل
 * مستوياته عامة فلا شخص. مصدر المجلد: `folderPath` من
 * مسح MediaStore أولاً (مقطع المسح بلا مسار ملف أصلاً)،
 * وإلا مسار الملف من رابطه (file/SAF).
 */
private fun artistNameFromFolder(item: MediaItemData): String? {
    val folder = item.folderPath.trim().trim('/').ifBlank {
        val path = extractMediaPath(item.mediaUri) ?: return null
        folderRelativePathOfMediaPath(path) ?: return null
    }
    val segments = folder.split('/').map { it.trim() }.filter { it.isNotBlank() }
    for (segment in segments.asReversed().take(4)) {
        if (segment.lowercase(Locale.ROOT) in GENERIC_FOLDER_NAMES) continue
        // مجلد سلسلة/موضوع («شرح التوحيد») ليس شخصاً: كلمة
        // محتوى فيه تمنع النسبة، ويُصعَد لما فوقه.
        val normalized = segment.replace('_', ' ')
            .split(WHITESPACE_REGEX)
            .map { normalizeArabicChars(it).trim() }
        if (normalized.any { it in CONTENT_WORDS }) {
            // «محاضرات الشيخ سمير مصطفى» مجلداً: العلامة تنسبه.
            embeddedPersonName(segment.replace('_', ' '))?.let { return it }
            continue
        }
        val candidate = segment.replace('_', ' ').trim()
        if (isPlausiblePersonName(candidate)) return candidate
    }
    return null
}

/** كلمات محتوى لا أسماء أشخاص (بصيغتها الموحَّدة). */
private val CONTENT_WORDS = setOf(
    "سوره", "محاضره", "محاضرات", "درس", "دروس", "خطبه", "خطب",
    "شرح", "تفسير", "تلاوه", "تلاوات", "سلسله", "الجزء", "جزء",
    "الحلقه", "حلقه", "كتاب", "باب", "فصل", "مقدمه", "خاتمه",
    "قصه", "حكايه", "روايه", "فوائد", "احكام", "مسائل", "اسئله",
    "اجوبه", "فتاوي", "اناشيد", "نشيد", "اغنيه", "كلمات", "الحان",
    "توزيع", "فرقه", "مجموعه", "قناه", "اذاعه", "استوديو", "انتاج", "الاول", "الثاني", "الثالث", "الرابع", "الخامس",
    "الاخير", "كامل", "كامله", "جديد", "حصري", "مباشر", "تسجيل"
)

/** كلمات توقف جمع الاسم بعد علامة (بصيغتها الموحَّدة). */
private val NAME_STOP_WORDS = CONTENT_WORDS + setOf(
    "في", "عن", "من", "الي", "مع", "او", "ثم", "بعد", "قبل",
    "عند", "لدي", "بين", "حول", "نحو", "ضد", "اذا", "لما",
    "كل", "ما", "لا", "لم", "لن", "هو", "هي", "كان", "يكون",
    "قال", "يقول", "رحمه", "حفظه", "رضي", "تعالي", "سبحانه",
    "جزاه", "خيرا", "الله", "عنه", "عنها", "عليهما"
)

/** علامات تدل على أن ما بعدها اسم شخص (بصيغتها الموحَّدة). */
private val PERSON_MARKERS = setOf(
    "بصوت", "للشيخ", "الشيخ", "للدكتور", "الدكتور",
    "للاستاذ", "الاستاذ", "للامام", "الامام", "للقاري", "القاري",
    "للداعيه", "الداعيه", "للعلامه", "العلامه", "فضيله", "سماحه",
    "للمنشد", "المنشد", "للفنان", "الفنان", "للمطرب", "المطرب",
    "للحاج", "الحاج", "للمفتي", "المفتي"
)

private val NAME_SEPARATORS = listOf(
    " - ", " – ", " — ", " | ", " : ",
    // صيغ أسماء ملفات واقعية: «سمير مصطفى _ محاضرة»،
    // «سمير_مصطفى_-_محاضرة»، «سمير مصطفى. محاضرة».
    " _ ", "_-_", "__", ". "
)

/** تنظيف مرشّح اسم: ترقيم بادئ وأدعية لاحقة وأقواس. */
private fun cleanPersonCandidate(raw: String): String {
    var name = raw.trim().trim('(', ')', '[', ']', '{', '}', '«', '»', '"', '\'')
        .replace(LEADING_NUMBER_REGEX, "")
        .trim()
    val honorifics = listOf(
        "رحمه الله", "حفظه الله", "رضي الله عنه", "رضي الله عنها",
        "جزاه الله خيرا", "حفظه الله تعالى", "رحمه الله تعالى"
    )
    for (honorific in honorifics) {
        if (name.endsWith(honorific)) {
            name = name.removeSuffix(honorific).trim().trim('-', '،', ',')
        }
    }
    return name.trim()
}

private fun nameTokens(text: String): List<String> =
    text.replace('_', ' ')
        .split(NAME_TOKEN_SEPARATORS_REGEX)
        .filter { it.isNotBlank() }

/** نمط «الشخص - العنوان» البادئ بفاصل صريح. */
private fun leadingPersonName(text: String): String? {
    for (sep in NAME_SEPARATORS) {
        val idx = text.indexOf(sep)
        if (idx <= 0) continue
        val left = cleanPersonCandidate(text.substring(0, idx))
        val tokens = nameTokens(left).map { normalizeArabicChars(it).trim() }
        // بداية بعنوان محتوى أو علامة داخلية — لا تخمين هنا؛
        // البحث الداخلي يتولى العلامات. لقب بادئ وحده مقبول.
        if (tokens.any { it in CONTENT_WORDS }) continue
        if (tokens.firstOrNull() in PERSON_MARKERS &&
            tokens.firstOrNull() !in PERSON_TITLES
        ) continue
        if (tokens.drop(1).any { it in PERSON_MARKERS }) continue
        if (tokens.size > 5) continue
        // كلمة واحدة قبل «الجزء الأول» عنوان محتوى لا شخص:
        // «الصبر - الجزء الأول» لا تُنسب، و«سمير مصطفى -
        // الدرس الأول» تُنسب (كلمتان).
        val rightFirst = nameTokens(text.substring(idx + sep.length))
            .firstOrNull()?.let { normalizeArabicChars(it).trim() }
        if (tokens.size == 1 && rightFirst in CONTENT_WORDS) continue
        if (isPlausiblePersonName(left)) return left
    }
    return null
}

/**
 * بحث الاسم داخل العنوان/اسم الملف لا في بدايته فقط:
 * «محاضرة في الصبر - الشيخ سمير مصطفى» و«سورة الكهف
 * بصوت مشاري العفاسي» و«شرح التوحيد للشيخ صالح الفوزان»
 * تُنسب لأصحابها. العلامة (بصوت/للشيخ/الشيخ…) شرط —
 * عنوان محتوى بلا علامة لا يُنسب لشخص خطأ. الجمع يقف
 * عند كلمة محتوى/توقف أو رقم، وبحد أربع كلمات؛ واسم
 * من كلمة واحدة يُقبل فقط بعد علامة صريحة (بصوت العفاسي).
 */
private fun embeddedPersonName(text: String): String? {
    val tokens = nameTokens(text)
    val normalized = tokens.map { normalizeArabicChars(it).trim() }
    for (i in tokens.indices) {
        if (normalized[i] !in PERSON_MARKERS) continue
        // «قصة الشيخ والذئب» سرد لا نسبة — علامة بعد كلمة قصصية تُتخطى.
        if (i > 0 && normalized[i - 1] in setOf("قصه", "حكايه", "روايه")) continue
        val collected = mutableListOf<String>()
        var j = i + 1
        while (j < tokens.size && collected.size < 4) {
            val token = tokens[j]
            val norm = normalized[j]
            if (collected.isEmpty() && norm in PERSON_TITLES) {
                j++
                continue
            }
            if (norm in PERSON_MARKERS) break
            // «عبد الله» اسم لا توقف؛ الله وحدها بعد اسم تُقبل.
            if (norm in NAME_STOP_WORDS && !(norm == "الله" && collected.isNotEmpty())) break
            if (token.any { it.isDigit() }) break
            if (token.length < 2 || token.any { !it.isLetter() && it !in '\u064B'..'\u0652' && it != '\u0640' }) break
            if (norm.startsWith("وال")) break
            collected.add(token)
            j++
        }
        if (collected.size >= 2) {
            val name = collected.joinToString(" ")
            if (isPlausiblePersonName(name)) return name
        } else if (collected.size == 1 && collected.single().length >= 4) {
            return collected.single()
        }
    }
    return null
}

/**
 * مقطع أخير بعد فاصل يبدو اسم شخص وحده:
 * «محاضرة في الصبر - سمير مصطفى». كلمتان إلى أربع، بلا
 * أي كلمة محتوى — «سورة الكهف - تلاوة خاشعة» لا تُنسب.
 */
private fun trailingPersonName(text: String): String? {
    for (sep in NAME_SEPARATORS) {
        if (sep !in text) continue
        val last = cleanPersonCandidate(text.substringAfterLast(sep))
        val tokens = nameTokens(last)
        if (tokens.size !in 2..4) continue
        val normalized = tokens.map { normalizeArabicChars(it).trim() }
        if (normalized.any { it in NAME_STOP_WORDS || it in PERSON_MARKERS }) continue
        if (tokens.any { token ->
                token.any { it.isDigit() || (!it.isLetter() && it !in '\u064B'..'\u0652' && it != '\u0640') }
            }) continue
        if (isPlausiblePersonName(last)) return last
    }
    return null
}

/**
 * اسم شخص من هاشتاغ: «#سمير_مصطفى» في عنوان فيسبوك/
 * إنستغرام. كلمتان إلى أربع بشرطات سفلية، بلا كلمة
 * محتوى/توقف — «#محاضرات_دينية» موضوع لا شخص.
 */
private fun hashtagPersonName(text: String): String? {
    for (match in HASHTAG_NAME_REGEX.findAll(text)) {
        val parts = match.groupValues[1].split('_')
        val normalized = parts.map { normalizeArabicChars(it).trim() }
        if (normalized.any { it in NAME_STOP_WORDS || it in PERSON_MARKERS }) continue
        if (parts.any { it.length < 2 }) continue
        val name = parts.joinToString(" ")
        if (isPlausiblePersonName(name)) return name
    }
    return null
}

private val MEDIA_EXTENSIONS = setOf(
    "mp3", "mp4", "m4a", "aac", "ogg", "opus", "wav", "flac",
    "mkv", "webm", "mov", "avi", "3gp", "amr"
)

/** يجرد امتداد وسائط لاحقاً: عنوان المنزّل اسم ملفه بامتداده. */
internal fun stripMediaExtension(text: String): String {
    val trimmed = text.trim()
    val ext = trimmed.substringAfterLast('.', "").lowercase(Locale.ROOT)
    return if (ext in MEDIA_EXTENSIONS) {
        trimmed.substringBeforeLast('.').trim()
    } else {
        trimmed
    }
}

/**
 * اسم الشخص من اسم الملف ثم العنوان، بتمريرات مرتبة
 * الثقة: النمط البادئ أولاً في النصين، ثم العلامة
 * الداخلية، ثم المقطع الأخير، ثم الهاشتاغ — فلا يغلب
 * تخمين أضعف نسبةً أوضح. اسم الملف بصيغتين (بشرطاته
 * السفلية وبمسافات) والعنوان بلا امتداد ملف.
 */
private fun artistNameFromFileName(item: MediaItemData): String? {
    val path = extractMediaPath(item.mediaUri)
    // مهمة 1386: بلا امتداد يبقى الاسم كاملاً — قيمة
    // غياب الفاصل في substringBeforeLast فارغة فتضيع
    // النسبة؛ يُجرَّد امتداد وسائط معروف فقط.
    val rawFileName = path?.substringAfterLast('/')
        ?.let { stripMediaExtension(it) }
    val candidates = listOfNotNull(
        rawFileName,
        rawFileName?.replace('_', ' '),
        stripMediaExtension(item.title)
    ).distinct()
    for (extract in listOf(
        ::leadingPersonName, ::embeddedPersonName,
        ::trailingPersonName, ::hashtagPersonName
    )) {
        for (text in candidates) {
            extract(text)?.let { return it }
        }
    }
    return null
}

/**
 * يحلّ اسم شخص مقطع واحد ومصدره بترتيب الثقة أعلاه.
 * بلا حلّ: ("" ، UNKNOWN) — تعرضها الواجهة «غير معروف».
 */
fun resolveArtistName(item: MediaItemData): Pair<String, ArtistNameSource> {
    val tagged = item.artist.trim()
    if (isPlausiblePersonName(tagged)) {
        return tagged to ArtistNameSource.METADATA
    }
    artistNameFromFolder(item)?.let { return it to ArtistNameSource.FOLDER }
    artistNameFromFileName(item)?.let { return it to ArtistNameSource.FILE_NAME }
    return "" to ArtistNameSource.UNKNOWN
}

/**
 * قرارات المستخدم اليدوية في فرز الأشخاص: دمج شخص في
 * آخر ([merges]: مفتاح موحَّد ← اسم الشخص الهدف كما
 * اختاره المستخدم) ونقل مقطع بعينه ([trackAssignments]:
 * مفتاح مقطع ← اسم الهدف). تُحفَظ محلياً
 * ([encodePersonOverrides]) وتبقى بعد إعادة التشغيل،
 * والتجميع يحترمها قبل أي تخمين — والهدف اليدوي لا
 * يُدمج تقريبياً مع غيره أبداً.
 */
data class PersonOverrides(
    val merges: Map<String, String> = emptyMap(),
    val trackAssignments: Map<String, String> = emptyMap(),
    /**
     * الجولة 14: اقتراحات دمج رفضها المستخدم
     * («ليس الشخص نفسه») بمفتاح [personSuggestionKey] —
     * لا تعود في كل فتح كما كانت.
     */
    val rejectedSuggestions: Set<String> = emptySet()
)

/** مفتاح اقتراح دمج ثابت لرفضه: المصدر والهدف موحَّدين. */
fun personSuggestionKey(
    fromName: String,
    fromTrackKeys: List<String>,
    intoName: String
): String {
    val from = normalizePersonName(fromName).ifBlank {
        fromTrackKeys.sorted().joinToString(",")
    }
    return "$from\u0001${normalizePersonName(intoName)}"
}

/** رفض اقتراح دمج — يُحفَظ فلا يتكرر. */
fun rejectPersonSuggestion(
    overrides: PersonOverrides,
    fromName: String,
    fromTrackKeys: List<String>,
    intoName: String
): PersonOverrides = overrides.copy(
    rejectedSuggestions = overrides.rejectedSuggestions +
        personSuggestionKey(fromName, fromTrackKeys, intoName)
)

/** مفتاح مقطع ثابت عبر المسحات: رابط وسائطه، وإلا معرّفه. */
fun personTrackKey(item: MediaItemData): String =
    item.mediaUri.ifBlank { item.id }

/** دمج [fromName] في [intoName]؛ إعادة توجيه ما كان يشير إليه. */
fun mergePersonOverrides(
    overrides: PersonOverrides,
    fromName: String,
    intoName: String
): PersonOverrides {
    val fromKey = normalizePersonName(fromName)
    val into = intoName.trim()
    if (fromKey.isBlank() || into.isBlank()) return overrides
    if (fromKey == normalizePersonName(into)) return overrides
    fun repoint(target: String): String =
        if (normalizePersonName(target) == fromKey) into else target
    val merges = overrides.merges
        .filterKeys { it != normalizePersonName(into) }
        .mapValues { (_, target) -> repoint(target) } + (fromKey to into)
    val tracks = overrides.trackAssignments.mapValues { (_, target) -> repoint(target) }
    return PersonOverrides(merges, tracks, overrides.rejectedSuggestions)
}

/** نقل مقطع واحد إلى شخص آخر بقرار يدوي. */
fun assignTrackToPerson(
    overrides: PersonOverrides,
    trackKey: String,
    intoName: String
): PersonOverrides {
    val into = intoName.trim()
    if (trackKey.isBlank() || into.isBlank()) return overrides
    return overrides.copy(
        trackAssignments = overrides.trackAssignments + (trackKey to into)
    )
}

/** ترميز القرارات لمجموعة نصوص SharedPreferences. */
fun encodePersonOverrides(overrides: PersonOverrides): Set<String> {
    fun clean(value: String) = value.replace('\t', ' ').replace('\n', ' ')
    return overrides.merges.map { (key, target) -> "merge\t${clean(key)}\t${clean(target)}" }.toSet() +
        overrides.trackAssignments.map { (key, target) -> "track\t${clean(key)}\t${clean(target)}" } +
        overrides.rejectedSuggestions.map { "reject\t${clean(it)}\t-" }
}

/** فك ترميز القرارات؛ سطر تالف يُتخطى لا يُسقط الكل. */
fun decodePersonOverrides(encoded: Set<String>): PersonOverrides {
    val merges = mutableMapOf<String, String>()
    val tracks = mutableMapOf<String, String>()
    val rejected = mutableSetOf<String>()
    for (line in encoded) {
        val parts = line.split('\t', limit = 3)
        if (parts.size != 3 || parts[1].isBlank() || parts[2].isBlank()) continue
        when (parts[0]) {
            "merge" -> merges[parts[1]] = parts[2]
            "track" -> tracks[parts[1]] = parts[2]
            "reject" -> rejected.add(parts[1])
        }
    }
    return PersonOverrides(merges, tracks, rejected)
}

/** هدف الدمج اليدوي لمفتاح، متتبعاً السلسلة بحارس دورة. */
internal fun manualMergeTarget(overrides: PersonOverrides, key: String): String? {
    var currentKey = key
    var target: String? = null
    val visited = mutableSetOf<String>()
    while (visited.add(currentKey)) {
        val next = overrides.merges[currentKey] ?: break
        target = next
        currentKey = normalizePersonName(next)
    }
    return target
}
