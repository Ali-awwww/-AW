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
