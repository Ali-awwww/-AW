package com.example.media

import java.text.Collator
import java.util.Locale

/**
 * v1.0.20 (557) — تجميع المكتبة الصوتية في ألبومات وفنانين،
 * عرضاً فقط: دوال نقية تُشتَق من قائمة الصوتيات لحظة
 * العرض، بلا قائمة مخزَّنة ثانية (درس عرض المجلدات:
 * مكتبة واحدة، قائمة واحدة بعد إزالة التكرار).
 *
 * - المفتاح اسم الألبوم / الفنان وحده (مقصوصاً، بلا
 *   حساسية لحالة الأحرف اللاتينية) — ألبوما فنانين
 *   مختلفين بالاسم نفسه يندمجان في مجموعة واحدة (لا حقل
 *   `albumArtist`؛ إصلاحه من مشروع محرر الوسوم 525،
 *   لا هذه النسخة). الإملاء المعروض من أول ظهور.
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
    val tracks: List<MediaItemData>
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
 * افتراضياً (بلا اسم لا عرض له)؛ ومع `includeUnknown`
 * يجتمع في مجموعة أخيرة باسم "" (تعرضها الواجهة
 * «بدون ألبوم»). المجموعات بترتيب اسم عربي
 * (`Collator`)، والمجهولة أخيراً دائماً؛ والمقاطع في
 * كل مجموعة بترتيب المقطع ([sortAlbumTracks]).
 * لا يعدّل المدخَلة أبداً.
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
    val groups = byAlbum.entries.map { (key, tracks) ->
        AlbumGroup(album = displayName.getValue(key), tracks = sortAlbumTracks(tracks))
    }
    return groups.sortedWith(
        compareBy<AlbumGroup> { it.album.isBlank() }
            .thenBy(collator) { it.album }
    )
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
 * 3. نمط اسم الملف/العنوان «الشخص - العنوان» بفاصل
 *    صريح ومرشّح معقول الطول والحروف.
 * 4. «غير معروف» أخيراً دائماً — لا يُستبعَد مقطع.
 *
 * عرضاً فقط كسابقه: يُشتَق من قائمة الصوتيات لحظة
 * العرض، فيشمل المكتبة والمنزّلة (المنزّل يدخل
 * المكتبة بمعرّف dl_) ويتحدث تلقائياً عند الإضافة.
 */
enum class ArtistNameSource { METADATA, FOLDER, FILE_NAME, UNKNOWN }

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
    "صوتيات", "تسجيلات", "تلاوات", "مقاطع", "ملفات"
)

private fun isPlausiblePersonName(candidate: String): Boolean {
    val name = candidate.trim()
    if (name.length < 2 || name.length > 48) return false
    if (name.none { it.isLetter() }) return false
    if (name.all { it.isDigit() || it.isWhitespace() }) return false
    if (name.lowercase(Locale.ROOT) in GENERIC_ARTIST_NAMES) return false
    if (name.contains("http", ignoreCase = true)) return false
    return true
}

/** اسم الشخص من مجلد الملف، أو null إن عام/مجهول. */
private fun artistNameFromFolder(item: MediaItemData): String? {
    val path = extractMediaPath(item.mediaUri) ?: return null
    val folder = folderRelativePathOfMediaPath(path) ?: return null
    val leaf = folder.substringAfterLast('/').trim()
    if (leaf.lowercase(Locale.ROOT) in GENERIC_FOLDER_NAMES) return null
    return leaf.takeIf { isPlausiblePersonName(it) }
}

/** اسم الشخص من نمط «الشخص - العنوان» في اسم الملف ثم العنوان. */
private fun artistNameFromFileName(item: MediaItemData): String? {
    val path = extractMediaPath(item.mediaUri)
    val fileName = path?.substringAfterLast('/')
        ?.substringBeforeLast('.', "")
        ?.replace('_', ' ')
    val candidates = listOfNotNull(fileName, item.title)
    val separators = listOf(" - ", " – ", " — ", " | ")
    for (text in candidates) {
        for (sep in separators) {
            val idx = text.indexOf(sep)
            if (idx <= 0) continue
            // إزالة ترقيم مقطع سابق للاسم («01. الشيخ…»).
            val left = text.substring(0, idx).trim()
                .replace(Regex("^\\d{1,3}[.\\-_)\\s]+"), "")
                .trim()
            // بداية بعنوان محتوى لا باسم شخص — لا تخمين.
            if (left.startsWith("سورة") || left.startsWith("محاضرة") ||
                left.startsWith("درس") || left.startsWith("خطبة")
            ) continue
            if (isPlausiblePersonName(left)) return left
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
 * يجمّع كل الصوتيات في ألبوم لكل شخص: لا مقطع
 * يُستبعَد، و«غير معروف» أخيرة دائماً، والباقي بترتيب
 * اسم عربي. داخل كل شخص ألبوماته ([groupAlbums] مع
 * المجهول) ومقاطعها بترتيب المقطع. لا يعدّل المدخَلة.
 */
fun groupArtistAlbums(items: List<MediaItemData>): List<ArtistAlbumGroup> {
    val collator = Collator.getInstance(Locale.forLanguageTag("ar"))
    val byName = linkedMapOf<String, MutableList<MediaItemData>>()
    val displayName = mutableMapOf<String, String>()
    val strongestSource = mutableMapOf<String, ArtistNameSource>()
    for (item in items) {
        if (item.mediaType != MediaType.AUDIO) continue
        val (name, source) = resolveArtistName(item)
        val key = name.lowercase(Locale.ROOT)
        if (key !in byName) {
            byName[key] = mutableListOf()
            displayName[key] = name
            strongestSource[key] = source
        } else if (source.ordinal < strongestSource.getValue(key).ordinal) {
            strongestSource[key] = source
        }
        byName.getValue(key).add(item)
    }
    return byName.entries.map { (key, tracks) ->
        ArtistAlbumGroup(
            name = displayName.getValue(key),
            source = strongestSource.getValue(key),
            albums = groupAlbums(tracks, includeUnknown = true)
        )
    }.sortedWith(
        compareBy<ArtistAlbumGroup> { it.name.isBlank() }
            .thenBy(collator) { it.name }
    )
}
