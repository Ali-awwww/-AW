package com.example.media

import java.text.Collator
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
    val collator = Collator.getInstance(Locale.forLanguageTag("ar"))
    return items.sortedWith(
        compareBy<MediaItemData> { if (it.discNumber > 0) it.discNumber else 1 }
            .thenBy { it.trackNumber == 0 }
            .thenBy { it.trackNumber }
            .thenBy(collator) { it.title }
    )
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
    val artists: List<String>
        get() = tracks.map { it.artist.trim() }
            .filter { it.isNotBlank() }
            .distinct()

    val artistDisplay: String
        get() = artists.joinToString("، ")
}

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
    val collator = Collator.getInstance(Locale.forLanguageTag("ar"))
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
        groups.addAll(splitSameNameAlbum(key, albumName, tracks))
    }
    return groups.sortedWith(
        compareBy<AlbumGroup> { it.album.isBlank() }
            .thenBy(collator) { it.album }
            .thenBy(collator) { it.artistDisplay }
    )
}

/** مفتاح فنان موحَّد لفصل الألبومات؛ "" لبلا فنان. */
private fun albumArtistKey(item: MediaItemData): String {
    val artist = item.artist.trim()
    if (artist.isBlank()) return ""
    return normalizePersonName(artist).ifBlank {
        artist.lowercase(Locale.ROOT)
    }
}

/** فصل ألبوم واحد بالاسم نفسه بين فنانين عند قيام الدليل. */
private fun splitSameNameAlbum(
    albumKey: String,
    albumName: String,
    tracks: List<MediaItemData>
): List<AlbumGroup> {
    val byArtist = linkedMapOf<String, MutableList<MediaItemData>>()
    for (track in tracks) {
        byArtist.getOrPut(albumArtistKey(track)) { mutableListOf() }
            .add(track)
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
    for (track in tracks) {
        val artistKey = albumArtistKey(track)
        if (artistKey.isBlank() || track.trackNumber <= 0) continue
        val disc = if (track.discNumber > 0) track.discNumber else 1
        artistsByPosition.getOrPut(disc to track.trackNumber) {
            mutableSetOf()
        }.add(artistKey)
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
 * فنان واحد: اسمه وألبوماته (كل ألبوم بمقاطعه بترتيب
 * المقطع). القائمة المسطحة للتشغيل: ألبومات بالترتيب،
 * مقاطع بالترتيب.
 */
data class ArtistGroup(
    val artist: String,
    val albums: List<AlbumGroup>
) {
    val tracks: List<MediaItemData>
        get() = albums.flatMap { it.tracks }
}

/**
 * يجمّع الصوتيات في فنانين: الفنان الفارغ يُستبعَد؛
 * والفنان بترتيب اسم عربي. داخل كل فنان: ألبوماته
 * أولاً ([groupAlbums] مع `includeUnknown = true` —
 * فمقاطع الفنان بلا ألبوم تظهر تحت مجموعة «بدون ألبوم»
 * أخيرة، فيبقى عدّ المقاطع صادقاً)، لا قائمة مسطحة
 * (القائمة المسطحة كانت ستعيد الترتيب الأبجدي من باب
 * آخر). لا يعدّل المدخَلة أبداً.
 */
fun groupArtists(items: List<MediaItemData>): List<ArtistGroup> {
    val collator = Collator.getInstance(Locale.forLanguageTag("ar"))
    val byArtist = linkedMapOf<String, MutableList<MediaItemData>>()
    val displayName = mutableMapOf<String, String>()
    for (item in items) {
        if (item.mediaType != MediaType.AUDIO) continue
        val name = item.artist.trim()
        if (name.isEmpty()) continue
        val key = name.lowercase(Locale.ROOT)
        if (key !in byArtist) {
            byArtist[key] = mutableListOf()
            displayName[key] = name
        }
        byArtist.getValue(key).add(item)
    }
    return byArtist.entries.map { (key, tracks) ->
        ArtistGroup(
            artist = displayName.getValue(key),
            albums = groupAlbums(tracks, includeUnknown = true)
        )
    }.sortedWith(compareBy(collator) { it.artist })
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
fun normalizeSearchText(text: String): String =
    normalizeArabicChars(text)
        .split(WHITESPACE_REGEX)
        .filter { it.isNotBlank() }
        .joinToString(" ")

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
    val haystack = normalizeSearchText(
        listOf(
            item.title,
            item.artistOrDesc,
            item.artist,
            item.album,
            item.sourceChannel,
            item.folderPath,
            item.category
        ).joinToString(" ")
    )
    return tokens.all { it in haystack }
}

/** صيغة الاستعلام الخام؛ للتدفقات استعمل الكلمات الجاهزة. */
fun matchesLibrarySearch(item: MediaItemData, query: String): Boolean =
    matchesLibrarySearch(item, librarySearchTokens(query))

/**
 * فرز الصوتيات في ألبوم لكل شخص (قارئ/شيخ/فنان) —
 * بأمر علي 2026-12-11: «يفرز الملفات الصوتية لكل شخص
 * ألبوم مثلا ألبوم الشيخ كذا».
 *
 * التجميع القائم ([groupArtists]) بالوسم وحده ويستبعد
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

data class ArtistAlbumGroup(
    /** اسم الشخص؛ "" لمجموعة «غير معروف». */
    val name: String,
    /** أقوى مصدر حلّ الاسم بين مقاطع المجموعة. */
    val source: ArtistNameSource,
    val albums: List<AlbumGroup>
) {
    val tracks: List<MediaItemData>
        get() = albums.flatMap { it.tracks }

    /** مقطع الغلاف: أول مقطع له غلاف، وإلا الأول. */
    val coverTrack: MediaItemData?
        get() = tracks.firstOrNull { it.artworkUri.isNotBlank() }
            ?: tracks.firstOrNull()
}

private val GENERIC_ARTIST_NAMES = setOf(
    "unknown", "<unknown>", "unknown artist", "various artists",
    "غير معروف", "مجهول", "فنان غير معروف"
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
    "فيديوهات", "صور", "تنزيلات", "تحميلات", "التنزيلات", "جديد"
)

/**
 * توحيد صيغ اسم الشخص قبل التجميع (بأمر علي 2026-12-11:
 * محاضرات الشيخ سمير مصطفى منزّلة من أماكن عدة يجب أن
 * تجتمع في مجلد واحد): «الشيخ سمير مصطفى» و«سمير مصطفى»
 * و«سمير مصطفي» مفتاح واحد.
 *
 * التوحيد لمفتاح التجميع فقط — الاسم المعروض أنظف صيغة
 * موجودة فعلاً (انظر [groupArtistAlbums])، لا صيغة مخترعة:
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
    val rawFileName = path?.substringAfterLast('/')
        ?.substringBeforeLast('.', "")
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

/**
 * يجمّع كل الصوتيات في ألبوم لكل شخص: لا مقطع
 * يُستبعَد، و«غير معروف» أخيرة دائماً، والباقي بترتيب
 * اسم عربي. صيغ الاسم الواحد تجتمع بمفتاحها الموحَّد
 * ([normalizePersonName]) ثم بالمطابقة التقريبية
 * المحافظة ([isFuzzyPersonNameMatch]) إن كان المرشح
 * وحيداً للطرفين — مرشحان متنافسان يعني لا دمج، فلا
 * سلسلة تدمج أشخاصاً مختلفين. الاسم المعروض أنظف صيغة
 * موجودة، وقرار يدوي ([overrides]) يغلب الكل ويُعرَض
 * كما اختاره المستخدم. داخل كل شخص ألبوماته
 * ([groupAlbums] مع المجهول) ومقاطعها بترتيب المقطع.
 * لا يعدّل المدخَلة.
 */
fun groupArtistAlbums(
    items: List<MediaItemData>,
    overrides: PersonOverrides = PersonOverrides()
): List<ArtistAlbumGroup> {
    val collator = Collator.getInstance(Locale.forLanguageTag("ar"))

    class Bucket {
        val tracks = mutableListOf<MediaItemData>()
        val variants = mutableListOf<String>()
        var manualDisplay: String? = null
        var source: ArtistNameSource = ArtistNameSource.UNKNOWN
    }

    val buckets = linkedMapOf<String, Bucket>()
    for (item in items) {
        if (item.mediaType != MediaType.AUDIO) continue
        val assigned = overrides.trackAssignments[personTrackKey(item)]
        val (rawName, rawSource) = resolveArtistName(item)
        val manualTarget = assigned ?: rawName.takeIf { it.isNotBlank() }
            ?.let { manualMergeTarget(overrides, normalizePersonName(it)) }
        val key = when {
            manualTarget != null -> normalizePersonName(manualTarget)
            rawName.isBlank() -> ""
            else -> normalizePersonName(rawName)
        }
        val bucket = buckets.getOrPut(key) { Bucket() }
        bucket.tracks.add(item)
        if (rawName.isNotBlank()) bucket.variants.add(rawName)
        if (manualTarget != null && bucket.manualDisplay == null) {
            bucket.manualDisplay = manualTarget
        }
        val source = if (manualTarget != null) ArtistNameSource.MANUAL else rawSource
        if (source.ordinal < bucket.source.ordinal) bucket.source = source
    }

    // مطابقة تقريبية: زوج وحيد المرشح للطرفين فقط،
    // والهدف اليدوي والمجهول خارجها تماماً.
    val manualKeys = (overrides.merges.values + overrides.trackAssignments.values)
        .map { normalizePersonName(it) }.toSet()
    val fuzzyKeys = buckets.keys.filter {
        it.isNotBlank() && it !in manualKeys &&
            buckets.getValue(it).manualDisplay == null
    }
    val candidates = mutableMapOf<String, MutableSet<String>>()
    // الجولة 4: أزواج مرشحة مفهرسة بدل مسح كل الأزواج.
    val tokensByKey = fuzzyKeys.associateWith {
        it.split(' ').filter { token -> token.isNotBlank() }
    }
    for ((a, b) in fuzzyNameCandidatePairs(fuzzyKeys) {
        tokensByKey.getValue(it)
    }) {
        if (isFuzzyPersonNameMatchTokens(
                tokensByKey.getValue(a), tokensByKey.getValue(b)
            )
        ) {
            candidates.getOrPut(a) { mutableSetOf() }.add(b)
            candidates.getOrPut(b) { mutableSetOf() }.add(a)
        }
    }
    val parent = fuzzyKeys.associateWith { it }.toMutableMap()
    fun root(key: String): String {
        var current = key
        while (parent.getValue(current) != current) current = parent.getValue(current)
        return current
    }
    for ((a, partners) in candidates) {
        val b = partners.singleOrNull() ?: continue
        if (candidates[b]?.singleOrNull() != a) continue
        val (rootA, rootB) = root(a) to root(b)
        if (rootA != rootB) parent[rootB] = rootA
    }

    val merged = linkedMapOf<String, Bucket>()
    for ((key, bucket) in buckets) {
        val rootKey = if (key in parent) root(key) else key
        val target = merged.getOrPut(rootKey) { Bucket() }
        target.tracks.addAll(bucket.tracks)
        target.variants.addAll(bucket.variants)
        if (target.manualDisplay == null) target.manualDisplay = bucket.manualDisplay
        if (bucket.source.ordinal < target.source.ordinal) target.source = bucket.source
    }

    return merged.entries.map { (key, bucket) ->
        ArtistAlbumGroup(
            name = when {
                key.isBlank() -> ""
                bucket.manualDisplay != null -> bucket.manualDisplay!!
                else -> cleanestDisplayName(bucket.variants)
            },
            source = bucket.source,
            albums = groupAlbums(bucket.tracks, includeUnknown = true)
        )
    }.sortedWith(
        compareBy<ArtistAlbumGroup> { it.name.isBlank() }
            .thenBy(collator) { it.name }
    )
}
