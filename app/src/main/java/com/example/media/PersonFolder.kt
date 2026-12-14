package com.example.media

import java.text.Collator
import java.util.Locale

/**
 * «مجلد الشخص» — بأمر علي 2026-12-12: «الفارز او الموحد
 * لم يعمل اضف قسم سميه مجلد الشخص يفرز المقاطع حسب
 * الاسم حسب الصورة حسب اسم القناة لكي يحاول اي يجمع
 * اكبر عدد للشخص ذاته».
 *
 * الفرز السابق صوتي فقط داخل تبويب
 * الموسيقى وبالاسم وحده — محاضرات منزّلة فيديو من فيسبوك
 * لا تظهر فيه أصلاً. هنا تجميع بثلاث إشارات مجتمعة،
 * وبدرجة ثقة ومصدر معروضين بصدق. الجولة 19 (عيب علي
 * 2026-12-13): لا مجموعة تخلط صوتاً وفيديو أبداً —
 * التجميع نفسه يفصل النوعين ولو وصلته قائمة مختلطة،
 * فلكل شخص مجلد صوت ومجلد فيديو منفصلان:
 *
 * 1. الاسم: [resolveArtistName] (وسم/مجلد/اسم ملف/عنوان)
 *    مع التوحيد [normalizePersonName] والمطابقة التقريبية
 *    المحافظة، وبحث اسم شخص معروف داخل عنوان مقطع بلا
 *    اسم («محاضرة الصبر سمير مصطفى» بلا علامة).
 * 2. القناة: `sourceChannel` المحفوظة عند التنزيل —
 *    قناة واحدة شخص واحد غالباً؛ تُربَط بالشخص إن طابق
 *    اسمها اسمه، وتجمع مقاطعها بلا اسم تحت اسمها، ولا
 *    تدمج شخصين مختلفين الاسم (اقتراح دمج بدلاً من ذلك).
 * 3. الصورة: بصمة إدراكية (dHash) لغلاف المقطع — مقاطع
 *    بنفس الغلاف/غلاف قناة متكرر تجتمع إن لم تعارض
 *    اسماً أو قناة؛ غلاف عام (شبه موحّد، أو منتشر عند
 *    أشخاص كثيرين) لا يُعدّ إشارة.
 *
 * الدمج/النقل اليدوي ([PersonOverrides]) يبقى ويُحترم
 * قبل أي تخمين، والهدف اليدوي لا يُدمج تخميناً. عند الشك
 * مجموعة منفصلة + اقتراح دمج بضغطة واحدة
 * ([PersonMergeSuggestion]) لا دمج صامت.
 *
 * دوال نقية: تُشتَق من القوائم لحظة العرض كسابقتها.
 */

/** إشارة تجميع استُعملت أو حضرت في مجموعة. */
enum class PersonSignal { MANUAL, NAME, CHANNEL, COVER }

/** درجة ثقة التجميع كما تُعرَض على البطاقة. */
enum class PersonFolderConfidence { HIGH, MEDIUM, LOW, UNKNOWN }

/**
 * مجلد شخص واحد: اسمه المعروض ("" لمجموعة صورة/غير
 * معروف)، مقاطعه من نوع واحد فقط ([mediaType] —
 * الجولة 19: مجلد الصوت ومجلد الفيديو للشخص نفسه
 * منفصلان ولا يختلطان)، إشاراته، ثقته، واسم القناة
 * إن عُرفت. [key] مفتاح التجميع الموحَّد (لدمج يدوي
 * لاحق)؛ فارغ للمجموعات بلا اسم ولا قناة.
 */
data class PersonFolderGroup(
    val key: String,
    val name: String,
    val channelName: String,
    val tracks: List<MediaItemData>,
    val signals: Set<PersonSignal>,
    val confidence: PersonFolderConfidence,
    val nameSource: ArtistNameSource,
    /** نوع مقاطع المجلد كلها — صوت أو فيديو، لا خلط. */
    val mediaType: MediaType = MediaType.AUDIO,
    /**
     * الجولة 19 (حزمة D): هل أكّدت القناةُ الاسمَ
     * فعلاً (قناة تحمل الاسم، أو قناة واحدة تتكرر
     * عبر مقطعين فأكثر) — لا مجرد حضور قناة ما في
     * مقطع. به يصدق [signalLabel]: «بالاسم والقناة»
     * للتأكيد وحده.
     */
    val channelCorroborates: Boolean = false
) {
    // الجولة 18 (حزمة B): إحصاءات البطاقة مخزّنة كسولاً
    // مرة واحدة لكل مجموعة — كانت تُمسَح قائمة آلاف
    // المقاطع عند كل إعادة تركيب لرأس البطاقة (تبدّل
    // التشغيل مثلاً). خارج equals/hashCode كسائر جسم
    // data class، فلا أثر على مقارنة المجموعات.
    val coverTrack: MediaItemData? by lazy {
        tracks.firstOrNull { it.artworkUri.isNotBlank() }
            ?: tracks.firstOrNull()
    }

    val audioCount: Int by lazy {
        tracks.count { it.mediaType == MediaType.AUDIO }
    }
    val videoCount: Int by lazy {
        tracks.count { it.mediaType == MediaType.VIDEO }
    }
    val totalDurationMs: Long by lazy {
        tracks.sumOf { it.durationMs }
    }

    /** سطر مصدر التجميع الصادق على البطاقة. */
    val signalLabel: String
        get() = when {
            PersonSignal.MANUAL in signals -> "بقرارك اليدوي"
            PersonSignal.NAME !in signals &&
                PersonSignal.COVER in signals &&
                PersonSignal.CHANNEL !in signals ->
                "بالصورة فقط — تأكد"
            PersonSignal.NAME !in signals &&
                PersonSignal.CHANNEL in signals ->
                "بالقناة"
            else -> {
                val parts = mutableListOf<String>()
                if (PersonSignal.NAME in signals) parts.add("بالاسم")
                // الجولة 19 (حزمة D): قناة حاضرة لا تؤكد
                // الاسم لا تُعرَض شريكةً له — كانت البطاقة
                // تقول «بالاسم والقناة» لمقطع واحد قناته
                // مختلفة تماماً (تدقيق 19) ولو هبطت الثقة.
                if (PersonSignal.CHANNEL in signals &&
                    channelCorroborates
                ) {
                    parts.add("القناة")
                }
                if (PersonSignal.COVER in signals) parts.add("الصورة")
                when {
                    parts.isEmpty() -> "بلا إشارة"
                    PersonSignal.NAME in signals &&
                        PersonSignal.CHANNEL in signals &&
                        !channelCorroborates ->
                        parts.joinToString(" و") +
                            " — القناة لا تؤكده"
                    else -> parts.joinToString(" و")
                }
            }
        }
}

/**
 * اقتراح دمج بضغطة واحدة: مجموعة [fromName] (أو مقاطع
 * [fromTrackKeys] إن بلا اسم) قد تكون الشخص نفسه
 * [intoName]، لسبب معروض [reason]. لا يُنفَّذ إلا بنقرة
 * المستخدم، ويُحفَظ قراراً يدوياً.
 */
data class PersonMergeSuggestion(
    val fromName: String,
    val fromTrackKeys: List<String>,
    val intoName: String,
    val reason: String
)

/** نتيجة تجميع مجلد الشخص: المجموعات واقتراحات الدمج. */
data class PersonFolderResult(
    val groups: List<PersonFolderGroup>,
    val suggestions: List<PersonMergeSuggestion>
)

/**
 * الجولة 19 (باقي الجولة 18): حالة توسيع عرض مجلد
 * الشخص لنوع وسائط واحد — مجموعات الفرز النصي
 * الموسّعة بمفاتيحها، ألبومات بصمة الصوت الموسّعة
 * بمعرّفاتها، و«غير مصنّف» موسّعاً أم لا. تعيش في
 * الـViewModel طوال الجلسة فتبقى عند مغادرة العرض
 * (تبديل عرض/تبويب) والعودة إليه، لا في تركيب
 * الشاشة وحده الذي يُفكّ عند المغادرة.
 */
data class PersonFolderExpansion(
    val groups: Set<String> = emptySet(),
    val albums: Set<String> = emptySet(),
    val unclassified: Boolean = false
) {
    fun toggleGroup(key: String): PersonFolderExpansion = copy(
        groups = if (key in groups) groups - key else groups + key
    )

    fun toggleAlbum(albumId: String): PersonFolderExpansion = copy(
        albums = if (albumId in albums) albums - albumId
        else albums + albumId
    )

    fun toggleUnclassified(): PersonFolderExpansion =
        copy(unclassified = !unclassified)
}

// ---------------------------------------------------------------------
// بصمة الغلاف الإدراكية (dHash)
// ---------------------------------------------------------------------

/**
 * بصمة فرق (difference hash) من شبكة رمادية 9×8 (72 قيمة
 * 0..255 بترتيب الصفوف): بتّ لكل مقارنة جارين أفقيين —
 * 64 بتاً تصف بنية الصورة لا ألوانها، فتتقارب بصمتا
 * الغلاف نفسه ولو أُعيد ضغطه أو صُغّر. مدخل ناقص → 0
 * (لا بصمة). تُخزَّن البصمة لا الصورة.
 */
fun coverDifferenceHash(gray9x8: IntArray): Long {
    if (gray9x8.size < 72) return 0L
    var hash = 0L
    var bit = 0
    for (row in 0 until 8) {
        for (col in 0 until 8) {
            val left = gray9x8[row * 9 + col]
            val right = gray9x8[row * 9 + col + 1]
            if (left > right) hash = hash or (1L shl bit)
            bit++
        }
    }
    return hash
}

/** مسافة هامينغ بين بصمتين: 0 = بنية متطابقة. */
fun coverHashDistance(a: Long, b: Long): Int =
    java.lang.Long.bitCount(a xor b)

/**
 * عتبة «الغلاف نفسه»: إعادة ضغط/تصغير تغيّر بتات قليلة؛
 * 6 من 64 محافظة — أغلفة مختلفة بنيوياً تبعد أكثر بكثير.
 */
const val COVER_HASH_MAX_DISTANCE = 6

/**
 * بصمة غلاف عام/افتراضي لا تُعدّ إشارة: صورة شبه موحّدة
 * (أسود/أبيض/لون واحد — بتاتها كلها تقريباً 0 أو 1).
 */
fun isGenericCoverHash(hash: Long): Boolean {
    if (hash == 0L) return true
    val bits = java.lang.Long.bitCount(hash)
    return bits <= 2 || bits >= 62
}

/**
 * مقاطع تحتاج حساب بصمة غلاف (الجولة 33، حزمة A،
 * درز نقي): غلاف موجود وبصمته غير معروفة ولم
 * تُحاوَل في هذه الجلسة. غلاف عام (شبه موحّد) أو
 * متعذّر الفك كان يُعاد فكّه وحسابه عند كل فتح
 * لقسم مجلد الشخص — مهمة خلفية بإشعار تقدم تتكرر
 * بلا نتيجة جديدة في مكتبة أغلفة سوداء/افتراضية
 * كثيرة. المحاولة تُذكَر للجلسة وحدها لا محفوظة:
 * غلاف تغيّر أو صلاحية عادت يُلتقط عند إقلاع
 * تالٍ. نسختا صوت وفيديو لمفتاح واحد تُحسبان مرة.
 */
fun missingCoverHashItems(
    items: List<MediaItemData>,
    knownKeys: Set<String>,
    attemptedKeys: Set<String> = emptySet()
): List<MediaItemData> = items
    .filter { it.artworkUri.isNotBlank() }
    .distinctBy { personTrackKey(it) }
    .filter {
        val key = personTrackKey(it)
        key !in knownKeys && key !in attemptedKeys
    }

/**
 * الجولة 4 — مفاتيح كتل بصمة الغلاف: تقسيم 64 بتاً سبع
 * كتل، فمسافة هامينغ ≤6 ([COVER_HASH_MAX_DISTANCE])
 * تعني كتلة متطابقة واحدة على الأقل حتماً (مبدأ درج
 * الحمام). فهرسة الكتل تجعل أزواج الصورة المرشحة مجموعة
 * شاملة بلا مسح تربيعي، والمسافة الأصلية تحكم وحدها.
 */
private fun coverBlockKeys(hash: Long): List<Long> {
    val bounds = intArrayOf(0, 10, 19, 28, 37, 46, 55, 64)
    return (0 until 7).map { block ->
        val width = bounds[block + 1] - bounds[block]
        val value = (hash ushr bounds[block]) and ((1L shl width) - 1L)
        (block.toLong() shl 56) or value
    }
}

// ---------------------------------------------------------------------
// التجميع
// ---------------------------------------------------------------------

/** عنقود عمل أثناء التجميع. */
private class FolderCluster {
    val tracks = mutableListOf<MediaItemData>()
    val nameVariants = mutableListOf<String>()
    val channelVariants = mutableListOf<String>()
    var manualDisplay: String? = null
    var nameKey: String = ""
    var channelKey: String = ""

    /**
     * الجولة 15 (تدقيق 20): كل مفاتيح الأسماء والقنوات
     * التي دخلت العنقود، لا أولها فقط. قبلها كان
     * [absorb] والبذر يبقيان أول `nameKey/channelKey`
     * فينسى العنقود المدموج اسمه/قناته الثانيين، وفحوص
     * التعارض اللاحقة (صورة/قناة) لا تراهما فقد تدمج
     * شخصاً ثالثاً كان سيتعارض مع الاسم المنسي.
     * [nameKey]/[channelKey] يبقيان الأساسيين للعرض
     * والمفتاح، والمجموعتان للفحص.
     */
    val nameKeys = mutableSetOf<String>()
    val channelKeys = mutableSetOf<String>()

    /**
     * الجولة 19 (حزمة D): كم مقطعاً من كل قناة — تأكيد
     * القناة بالتكرار يحتاج قناة واحدة عبر مقطعين
     * فأكثر. يُعدّ عند البذر حيث المفتاح موحَّد أصلاً
     * ويُدمج في [absorb]، فلا إعادة توحيد لكل مقطع
     * عند بناء المجموعات (أداء التجميع مقاس باختبار).
     * الجولة 33 (حزمة A): العدّ لمقاطع تحمل اسماً
     * فقط — قناة متكررة على مجهولين انضموا بها أو
     * بالصورة لا تؤكد اسماً لم تحمله مقاطعها، فكانت
     * ترفع الثقة وتُعرض شريكة الاسم بلا مقطع ثانٍ
     * يجمع الاسم والقناة معاً.
     */
    val channelKeyCounts = mutableMapOf<String, Int>()

    /** كل مفاتيح الأسماء شاملة الأساسي، بلا فراغ. */
    fun allNameKeys(): Set<String> =
        (nameKeys + nameKey).filter { it.isNotBlank() }.toSet()

    /** كل مفاتيح القنوات شاملة الأساسي، بلا فراغ. */
    fun allChannelKeys(): Set<String> =
        (channelKeys + channelKey).filter { it.isNotBlank() }.toSet()

    var nameSource: ArtistNameSource = ArtistNameSource.UNKNOWN
    val signals = mutableSetOf<PersonSignal>()
    val coverHashes = mutableListOf<Long>()
    var joinedByCoverOnly = false

    fun absorb(other: FolderCluster) {
        tracks.addAll(other.tracks)
        nameVariants.addAll(other.nameVariants)
        channelVariants.addAll(other.channelVariants)
        nameKeys.addAll(other.allNameKeys())
        channelKeys.addAll(other.allChannelKeys())
        for ((key, count) in other.channelKeyCounts) {
            channelKeyCounts[key] =
                (channelKeyCounts[key] ?: 0) + count
        }
        if (manualDisplay == null) manualDisplay = other.manualDisplay
        if (nameKey.isBlank()) nameKey = other.nameKey
        if (channelKey.isBlank()) channelKey = other.channelKey
        if (other.nameSource.ordinal < nameSource.ordinal) {
            nameSource = other.nameSource
        }
        signals.addAll(other.signals)
        coverHashes.addAll(other.coverHashes)
        val otherAnonymous = other.allNameKeys().isEmpty() &&
            other.allChannelKeys().isEmpty() &&
            other.manualDisplay == null
        joinedByCoverOnly = joinedByCoverOnly && otherAnonymous
    }
}

/** كلمات نص موحَّدة للمقارنة (اسم داخل عنوان). */
private fun normalizedTokens(text: String): List<String> =
    normalizePersonName(text).split(' ').filter { it.isNotBlank() }

/** هل [needle] متتالية متصلة داخل [haystack]؟ */
private fun containsTokenSequence(haystack: List<String>, needle: List<String>): Boolean {
    if (needle.isEmpty() || needle.size > haystack.size) return false
    for (start in 0..haystack.size - needle.size) {
        if (haystack.subList(start, start + needle.size) == needle) return true
    }
    return false
}

/**
 * يجمّع مقاطع كل شخص في مجلد بالإشارات الثلاث.
 * [coverHashes] بصمات أغلفة بمفتاح المقطع
 * ([personTrackKey])؛ غائب/عام = لا إشارة صورة لذلك
 * المقطع. لا يعدّل المدخَلة.
 *
 * الجولة 19 (عيب علي 2026-12-13 «يدمج الصوت والفيديو
 * في ألبوم واحد»): الفصل هنا في التجميع نفسه لا عند
 * المتصل وحده — قائمة مختلطة تُجمَع لكل نوع على حدة
 * فلا مجموعة ولا اقتراح دمج يعبر النوعين، وطلب نوع
 * بعينه ([mediaType]) يُصفّي له وحده فعنصر من النوع
 * الآخر تسلّل لقائمة هذا التبويب لا يظهر في مجلداته.
 */
fun groupPersonFolders(
    items: List<MediaItemData>,
    overrides: PersonOverrides = PersonOverrides(),
    coverHashes: Map<String, Long> = emptyMap(),
    mediaType: MediaType? = null
): PersonFolderResult {
    // الجولة 32: مقطع مكرر في القائمة (نفس المفتاح
    // والنوع) كان يتضاعف في مجلده وعدّاداته
    // واقتراحاته؛ نسختا الصوت والفيديو تبقيان
    // منفصلتين بمفتاح النوع.
    val scopedItems = (if (mediaType == null) {
        items
    } else {
        items.filter { it.mediaType == mediaType }
    }).distinctBy { personTrackKey(it) to it.mediaType }
    if (mediaType == null &&
        scopedItems.any { it.mediaType == MediaType.AUDIO } &&
        scopedItems.any { it.mediaType == MediaType.VIDEO }
    ) {
        val audio = groupPersonFolders(
            scopedItems, overrides, coverHashes, MediaType.AUDIO
        )
        val video = groupPersonFolders(
            scopedItems, overrides, coverHashes, MediaType.VIDEO
        )
        return PersonFolderResult(
            groups = audio.groups + video.groups,
            suggestions = audio.suggestions + video.suggestions
        )
    }
    val groupMediaType = mediaType
        ?: scopedItems.firstOrNull()?.mediaType
        ?: MediaType.AUDIO
    val collator = Collator.getInstance(Locale.forLanguageTag("ar"))

    // ---- بذور: يدوي أولاً، ثم اسم، وإلا مقطع وحيد بانتظار إشارة.
    val clusters = mutableListOf<FolderCluster>()
    val bySeedKey = mutableMapOf<String, FolderCluster>()
    fun seedCluster(key: String): FolderCluster =
        bySeedKey.getOrPut(key) { FolderCluster().also { clusters.add(it) } }

    for (item in scopedItems) {
        // الجولة 4: توحيد كل اسم مرة واحدة لكل مقطع —
        // كان الاسم الخام يُوحَّد ثلاث مرات (هدف يدوي/بذرة/
        // مفتاح) والهدف مرتين، لآلاف المقاطع.
        val trackKey = personTrackKey(item)
        // هدف يدوي فارغ (سجل تالف/مستعاد) ليس قراراً:
        // كان يبذر كل المنقولين إليه في عنقود واحد
        // بلا اسم وبثقة يدوية عالية.
        val assigned = overrides.trackAssignments[trackKey]
            ?.takeIf { it.isNotBlank() }
        val (rawName, rawSource) = resolveArtistName(item)
        val rawNormalized = if (rawName.isBlank()) {
            ""
        } else {
            normalizePersonName(rawName)
        }
        // الجولة 32: إشارة الاسم التخمينية وحدها
        // تُفرَّغ إن كان لقباً/عاماً وحده؛ هوية
        // القرار اليدوي تبقى بالمفتاح الموحَّد كاملاً
        // فدمج صريح سابق في «الشيخ» لا يضيع.
        val rawNameKey = personSignalKey(rawNormalized)
        val manualTarget = assigned ?: rawName.takeIf { it.isNotBlank() }
            ?.let { manualMergeTarget(overrides, rawNormalized) }
            ?.takeIf { it.isNotBlank() }
        val manualTargetKey = manualTarget?.let { normalizePersonName(it) }
        // الجولة 29 (حزمة D): قناة عامة («حالات
        // واتساب») ليست إشارة شخص — مفتاحها فارغ
        // فلا تجمع ولا تؤكد ولا تُقترح.
        val channelKey = personChannelKey(item.sourceChannel)
        val channel = if (channelKey.isBlank()) {
            ""
        } else {
            item.sourceChannel.trim()
        }
        val cluster = when {
            // مفتاح الهدف اليدوي هو مفتاح اسمه نفسه، فيجتمع
            // مع مقاطع الشخص المسمّاة أصلاً في عنقود واحد.
            // هدف توحيده فارغ (ترقيم/تطويل وحده) يبذر
            // بصيغته الخام فلا يجمع أهدافاً مختلفة.
            manualTarget != null -> seedCluster(
                "name:" + manualTargetKey?.takeIf { it.isNotBlank() }
                    .orEmpty()
                    .ifBlank { manualTarget.trim().lowercase() }
            )
            // اسم إشارته فارغة (لقب/عام وحده، أو توحيده
            // فارغ) لا يبذر عنقود «name:» يجمع كل
            // أصحابه الغرباء — مقطع بلا اسم ينتظر
            // قناة/صورة أو «غير معروف».
            rawNameKey.isNotBlank() -> seedCluster("name:" + rawNameKey)
            else -> FolderCluster().also { clusters.add(it) }
        }
        cluster.tracks.add(item)
        if (rawNameKey.isNotBlank()) {
            cluster.nameVariants.add(rawName)
            if (cluster.nameKey.isBlank()) cluster.nameKey = rawNameKey
            if (rawNameKey.isNotBlank()) cluster.nameKeys.add(rawNameKey)
            cluster.signals.add(PersonSignal.NAME)
        }
        // مقطع منقول يدوياً لا يجرّ قناته ولا صورته إلى
        // الشخص الهدف فيبتلع مقاطع قناته الأصلية تخميناً.
        if (assigned == null && channel.isNotBlank() && channelKey.isNotBlank()) {
            cluster.channelVariants.add(channel)
            if (cluster.channelKey.isBlank()) cluster.channelKey = channelKey
            cluster.channelKeys.add(channelKey)
            // الجولة 33: تأكيد التكرار لمقطع يحمل
            // الاسم والقناة معاً وحده (انظر
            // channelKeyCounts).
            if (rawNameKey.isNotBlank()) {
                cluster.channelKeyCounts[channelKey] =
                    (cluster.channelKeyCounts[channelKey] ?: 0) + 1
            }
            cluster.signals.add(PersonSignal.CHANNEL)
        }
        if (manualTarget != null) {
            if (cluster.manualDisplay == null) cluster.manualDisplay = manualTarget
            if (cluster.nameKey.isBlank()) {
                cluster.nameKey = manualTargetKey.orEmpty()
            }
            manualTargetKey?.takeIf { it.isNotBlank() }
                ?.let { cluster.nameKeys.add(it) }
            cluster.signals.add(PersonSignal.MANUAL)
        }
        val source = if (manualTarget != null) ArtistNameSource.MANUAL else rawSource
        if (source.ordinal < cluster.nameSource.ordinal) cluster.nameSource = source
        val hash = if (assigned == null) {
            coverHashes[trackKey] ?: 0L
        } else {
            0L
        }
        if (!isGenericCoverHash(hash)) cluster.coverHashes.add(hash)
    }

    // الجولة 3 — عضوية حية O(1): فحوص `x in clusters`
    // داخل حلقات تربيعية كانت تجعل التجميع تكعيبياً
    // (1800 مقطع = 2.6 ث على VM سريعة؛ قياس
    // ContinuousRound3Test). FolderCluster صنف عادي
    // فالمساواة هوية، والمجموعة مرآة للقائمة تماماً:
    // تُبنى بعد البذر ويحذف منها mergeClusters وحده.
    val alive: MutableSet<FolderCluster> = clusters.toMutableSet()

    // غلاف منتشر عند أربعة أشخاص مسمّين فأكثر غلاف عام
    // (شعار منصة/صورة افتراضية) — تُسقَط إشارته كلها.
    // الجولة 31: العدّ بالعناقيد المسمّاة لا بمفاتيح
    // الأسماء — شخص واحد بأربعة أسماء مستعارة مدموجة
    // يدوياً كان غلافه يُحسب عاماً فتُسقَط إشارته
    // ولا ينضم مجهول بنفس غلافه إلى مجلده.
    // الجولة 33 (حزمة A): الانتشار بالتقارب لا
    // بالتطابق الحرفي — شعار منصة أُعيد ضغطه لكل
    // مقطع بصماته متقاربة (مسافة ≤6، عتبة «الغلاف
    // نفسه» نفسها) لا متطابقة، فعدّ التطابق وحده
    // لم يره عاماً وانضم مجهول بنفس الشعار صامتاً
    // لأول شخص مسمّى بلا تعارض قناة. بصمة عامة إن
    // حملت بصمةً ضمن مسافة الغلاف نفسه أربعةُ
    // عناقيد مسمّاة فأكثر؛ مرشحو الكتل فقط فلا
    // مسح تربيعي، والمسافة الأصلية تحكم وحدها.
    val namedClustersByHash =
        mutableMapOf<Long, MutableSet<FolderCluster>>()
    for (cluster in clusters) {
        if (cluster.allNameKeys().isEmpty()) continue
        for (hash in cluster.coverHashes) {
            namedClustersByHash.getOrPut(hash) { mutableSetOf() }
                .add(cluster)
        }
    }
    val nearNamedClustersByHash = namedClustersByHash
        .mapValues { it.value.toMutableSet() }
    run {
        val distinctHashes = namedClustersByHash.keys.toList()
        val byBlock = mutableMapOf<Long, MutableList<Int>>()
        distinctHashes.forEachIndexed { index, hash ->
            for (key in coverBlockKeys(hash)) {
                byBlock.getOrPut(key) { mutableListOf() }.add(index)
            }
        }
        val packedPairs = mutableSetOf<Long>()
        for (bucket in byBlock.values) {
            if (bucket.size < 2) continue
            val distinct = bucket.distinct()
            for (i in distinct.indices) {
                for (j in i + 1 until distinct.size) {
                    val (a, b) = if (distinct[i] < distinct[j]) {
                        distinct[i] to distinct[j]
                    } else {
                        distinct[j] to distinct[i]
                    }
                    packedPairs.add((a.toLong() shl 32) or b.toLong())
                }
            }
        }
        for (packed in packedPairs) {
            val hashA = distinctHashes[(packed shr 32).toInt()]
            val hashB = distinctHashes[packed.toInt()]
            val nearA = nearNamedClustersByHash.getValue(hashA)
            val nearB = nearNamedClustersByHash.getValue(hashB)
            if (nearA.size >= 4 && nearB.size >= 4) continue
            if (coverHashDistance(hashA, hashB) >
                COVER_HASH_MAX_DISTANCE
            ) {
                continue
            }
            nearA.addAll(namedClustersByHash.getValue(hashB))
            nearB.addAll(namedClustersByHash.getValue(hashA))
        }
    }
    val genericHashes =
        nearNamedClustersByHash.filterValues { it.size >= 4 }.keys
    if (genericHashes.isNotEmpty()) {
        // الجولة 4: مرشحو الكتل فقط بدل كل بصمة × كل عامة.
        val genericByBlock = mutableMapOf<Long, MutableList<Long>>()
        for (generic in genericHashes) {
            for (key in coverBlockKeys(generic)) {
                genericByBlock.getOrPut(key) { mutableListOf() }.add(generic)
            }
        }
        for (cluster in clusters) {
            cluster.coverHashes.removeAll { hash ->
                coverBlockKeys(hash).any { key ->
                    genericByBlock[key]?.any {
                        coverHashDistance(it, hash) <= COVER_HASH_MAX_DISTANCE
                    } == true
                }
            }
        }
    }

    fun mergeClusters(into: FolderCluster, from: FolderCluster) {
        if (into === from) return
        into.absorb(from)
        clusters.remove(from)
        alive.remove(from)
    }

    val manualKeys = (overrides.merges.values + overrides.trackAssignments.values)
        .map { normalizePersonName(it) }.toSet()

    // ---- مطابقة تقريبية للاسم: زوج وحيد المرشح للطرفين فقط.
    run {
        val named = clusters.filter {
            it.nameKey.isNotBlank() && it.manualDisplay == null &&
                it.nameKey !in manualKeys
        }
        val candidates = mutableMapOf<FolderCluster, MutableSet<FolderCluster>>()
        val tokensByCluster = named.associateWith { normalizedTokens(it.nameKey) }
        // الجولة 4: أزواج مرشحة مفهرسة (نفس عدد الكلمات
        // وكلمة واحدة مختلفة) بدل مسح كل الأزواج — الباقي
        // الموثق من الجولة 3.
        for ((a, b) in fuzzyNameCandidatePairs(named) {
            tokensByCluster.getValue(it)
        }) {
            if (isFuzzyPersonNameMatchTokens(
                    tokensByCluster.getValue(a), tokensByCluster.getValue(b)
                )
            ) {
                candidates.getOrPut(a) { mutableSetOf() }.add(b)
                candidates.getOrPut(b) { mutableSetOf() }.add(a)
            }
        }
        for ((a, partners) in candidates) {
            val b = partners.singleOrNull() ?: continue
            if (candidates[b]?.singleOrNull() != a) continue
            if (a in alive && b in alive) mergeClusters(a, b)
        }
    }

    // ---- اسم شخص معروف داخل عنوان/اسم ملف مقطع بلا اسم،
    // أو اسم قناته يطابق اسم شخص/يحتويه. مرشح وحيد فقط.
    // الجولة 15 (تدقيق 20): كل أسماء العنقود المدموج
    // مفهرسة لا أولها — عنوان يحمل الاسم الثاني يجده.
    run {
        val named = clusters.filter { it.allNameKeys().isNotEmpty() }
        // الجولة 3: كلمات كل اسم مرة واحدة — توحيدها داخل
        // حلقة (مجهول × مسمّى) كان النمط نفسه الذي جمّد
        // هاتف علي في حلقة الاقتراحات (أُصلح هناك وبقي هنا).
        val nameTokensByCluster = named.associateWith { person ->
            person.allNameKeys().map { normalizedTokens(it) }
        }
        // الجولة 3 — فهرس كلمات: مرشح المطابقة لا بد أن
        // يشارك العنوان/القناة كلمة أولى من اسمه، أو يحوي
        // اسمه أول كلمة قناة، أو يطابق مفتاح القناة تماماً.
        // الفهرس مجموعة شاملة للمرشحين والمسند الأصلي
        // يحكم وحده — بلا تغيير دلالة، وبلا مسح كل
        // المسمّين لكل مجهول (450 ألف زوج في القياس).
        val byFirstToken = mutableMapOf<String, MutableList<FolderCluster>>()
        val byAnyToken = mutableMapOf<String, MutableList<FolderCluster>>()
        val byNameKey = mutableMapOf<String, MutableList<FolderCluster>>()
        for (person in named) {
            for (tokens in nameTokensByCluster.getValue(person)) {
                tokens.firstOrNull()?.let {
                    byFirstToken.getOrPut(it) { mutableListOf() }.add(person)
                }
                for (token in tokens.toSet()) {
                    byAnyToken.getOrPut(token) { mutableListOf() }.add(person)
                }
            }
            for (key in person.allNameKeys()) {
                byNameKey.getOrPut(key) { mutableListOf() }.add(person)
            }
        }
        val unnamed = clusters.filter {
            it.allNameKeys().isEmpty() && it.manualDisplay == null
        }
        for (cluster in unnamed.toList()) {
            if (cluster !in alive) continue
            val titleTokens = cluster.tracks.flatMap {
                normalizedTokens(stripMediaExtension(it.title))
            }
            val channelKeys = cluster.allChannelKeys()
            val channelTokenLists = channelKeys.map { normalizedTokens(it) }
            val candidates = LinkedHashSet<FolderCluster>()
            val probeTokens = titleTokens + channelTokenLists.flatten()
            for (token in probeTokens.toSet()) {
                byFirstToken[token]?.let { candidates.addAll(it) }
            }
            for (channelTokens in channelTokenLists) {
                channelTokens.firstOrNull()?.let { token ->
                    byAnyToken[token]?.let { candidates.addAll(it) }
                }
            }
            for (key in channelKeys) {
                byNameKey[key]?.let { candidates.addAll(it) }
            }
            val matches = candidates.filter { person ->
                if (person !in alive) return@filter false
                nameTokensByCluster.getValue(person).any { nameTokens ->
                    val inTitle = nameTokens.size >= 2 &&
                        containsTokenSequence(titleTokens, nameTokens)
                    val channelMatch = channelKeys.any { channelKey ->
                        channelKey == person.nameKey ||
                            channelKey in person.allNameKeys()
                    } || channelTokenLists.any { channelTokens ->
                        (nameTokens.size >= 2 &&
                            containsTokenSequence(channelTokens, nameTokens)) ||
                            (channelTokens.size >= 2 &&
                                containsTokenSequence(nameTokens, channelTokens))
                    }
                    inTitle || channelMatch
                }
            }
            val target = matches.singleOrNull() ?: continue
            if (channelKeys.isNotEmpty()) {
                target.signals.add(PersonSignal.CHANNEL)
            }
            target.signals.add(PersonSignal.NAME)
            mergeClusters(target, cluster)
        }
    }

    // ---- القناة: نفس القناة تجمع ما لم تعارض اسمين مختلفين.
    // الجولة 15 (تدقيق 20): العنقود قد يحمل قنوات عدة
    // (نفس الشخص من منصات عدة) فيظهر في مجموعة كل قناة
    // منها، وأسماؤه المميزة كلها لا أولها — قناة تجمع
    // عنقوداً مدموجاً بشخص يتعارض مع اسمه الثاني لا
    // تدمجهما صامتاً بل تقترح.
    val channelConflicts = mutableListOf<Pair<FolderCluster, FolderCluster>>()
    run {
        val byChannel = mutableMapOf<String, MutableList<FolderCluster>>()
        for (cluster in clusters) {
            for (key in cluster.allChannelKeys()) {
                byChannel.getOrPut(key) { mutableListOf() }.add(cluster)
            }
        }
        for ((_, rawGroup) in byChannel) {
            val group = rawGroup.filter { it in alive }.distinct()
            if (group.size < 2) continue
            val distinctNames = group.flatMap { it.allNameKeys() }.distinct()
            val fuzzySamePerson = distinctNames.size >= 2 &&
                distinctNames.indices.all { i ->
                    distinctNames.indices.all { j ->
                        i >= j || isFuzzyPersonNameMatch(
                            distinctNames[i], distinctNames[j]
                        )
                    }
                }
            if (distinctNames.size <= 1 || fuzzySamePerson) {
                val target = group.firstOrNull {
                    it.allNameKeys().isNotEmpty()
                } ?: group.first()
                for (other in group) {
                    if (other !== target && other in alive) {
                        target.signals.add(PersonSignal.CHANNEL)
                        mergeClusters(target, other)
                    }
                }
            } else {
                // قناة تنشر لأشخاص عدة: لا دمج — اقتراحات فقط.
                val namedGroup = group.filter {
                    it.allNameKeys().isNotEmpty()
                }
                for (i in namedGroup.indices) {
                    for (j in i + 1 until namedGroup.size) {
                        val pair = namedGroup[i] to namedGroup[j]
                        if (pair !in channelConflicts &&
                            (pair.second to pair.first) !in channelConflicts
                        ) {
                            channelConflicts.add(pair)
                        }
                    }
                }
            }
        }
    }

    // ---- الصورة: نفس الغلاف يجمع ما لم يعارض اسماً/قناة.
    val coverConflicts = mutableListOf<Pair<FolderCluster, FolderCluster>>()
    // الجولة 4: مجموعة إزالة تكرار بدل مسح قائمة التعارضات
    // لكل زوج (تربيعي عند تعارضات كثيرة). FolderCluster
    // مساواته هوية فالزوج مفتاح آمن.
    val coverConflictPairs = mutableSetOf<Pair<FolderCluster, FolderCluster>>()
    run {
        var mergedAny = true
        while (mergedAny) {
            mergedAny = false
            // الجولة 3: أزواج حاملي البصمات فقط — مكتبة
            // آلاف بلا أغلفة كانت تمسح كل الأزواج عبثاً.
            // الجولة 4: مرشحو كتل البصمة فقط (مسافة ≤6 تعني
            // كتلة متطابقة حتماً) وبترتيب الأزواج الأصلي
            // نفسه، فأول دمج والتعارضات المسجلة كما كانت.
            val hashed = clusters.filter { it.coverHashes.isNotEmpty() }
            val byBlock = mutableMapOf<Long, MutableList<Int>>()
            hashed.forEachIndexed { index, cluster ->
                for (hash in cluster.coverHashes) {
                    for (key in coverBlockKeys(hash)) {
                        byBlock.getOrPut(key) { mutableListOf() }.add(index)
                    }
                }
            }
            val packedPairs = sortedSetOf<Long>()
            for (bucket in byBlock.values) {
                if (bucket.size < 2) continue
                val distinct = bucket.distinct()
                for (i in distinct.indices) {
                    for (j in i + 1 until distinct.size) {
                        val (a, b) = if (distinct[i] < distinct[j]) {
                            distinct[i] to distinct[j]
                        } else {
                            distinct[j] to distinct[i]
                        }
                        packedPairs.add((a.toLong() shl 32) or b.toLong())
                    }
                }
            }
            outer@ for (packed in packedPairs) {
                val (a, b) = hashed[(packed shr 32).toInt()] to
                    hashed[packed.toInt()]
                if (a !in alive || b !in alive) continue
                val near = a.coverHashes.any { ha ->
                    b.coverHashes.any { hb ->
                        coverHashDistance(ha, hb) <= COVER_HASH_MAX_DISTANCE
                    }
                }
                if (!near) continue
                // حارس السلسلة: كل بصمات الطرفين متقاربة
                // نسبياً، فلا تنزلق الصورة تدريجياً لغيرها.
                val chained = a.coverHashes.any { ha ->
                    b.coverHashes.any { hb -> coverHashDistance(ha, hb) > 12 }
                }
                if (chained) continue
                // الجولة 15 (تدقيق 20): التعارض يُفحص على
                // كل أسماء/قنوات الطرفين لا أولها. اسم
                // يتعارض مع أي اسم في الطرف الآخر (لا
                // يطابقه ولا يقاربه تقريبياً) يمنع دمج
                // الصورة ويحوّله اقتراحاً. القناة تتعارض
                // فقط إن لم تتقاطع قنوات الطرفين أصلاً —
                // شخص بقناتين معروفين يلتقي بثالثة إحداهما.
                val nameConflict = a.allNameKeys().any { nameA ->
                    b.allNameKeys().any { nameB ->
                        nameA != nameB &&
                            !isFuzzyPersonNameMatch(nameA, nameB)
                    }
                }
                val channelConflict = a.allChannelKeys().isNotEmpty() &&
                    b.allChannelKeys().isNotEmpty() &&
                    a.allChannelKeys().intersect(b.allChannelKeys())
                        .isEmpty()
                if (nameConflict || channelConflict) {
                    if ((a to b) !in coverConflictPairs &&
                        (b to a) !in coverConflictPairs
                    ) {
                        coverConflictPairs.add(a to b)
                        coverConflicts.add(a to b)
                    }
                    continue
                }
                val target = when {
                    a.allNameKeys().isNotEmpty() -> a
                    b.allNameKeys().isNotEmpty() -> b
                    else -> a
                }
                val from = if (target === a) b else a
                if (target.allNameKeys().isEmpty() &&
                    target.allChannelKeys().isEmpty()
                ) {
                    target.joinedByCoverOnly = true
                }
                target.signals.add(PersonSignal.COVER)
                mergeClusters(target, from)
                mergedAny = true
                break@outer
            }
        }
    }

    // ---- المجهول الباقي: مجموعة «غير معروف» واحدة أخيرة.
    run {
        val unknown = clusters.filter {
            it.allNameKeys().isEmpty() &&
                it.allChannelKeys().isEmpty() &&
                it.manualDisplay == null && !it.joinedByCoverOnly
        }
        if (unknown.size > 1) {
            val target = unknown.first()
            for (other in unknown.drop(1)) mergeClusters(target, other)
        }
    }

    // ---- بناء المجموعات المعروضة.
    fun displayNameOf(cluster: FolderCluster): String = when {
        cluster.manualDisplay != null -> cluster.manualDisplay!!
        cluster.nameVariants.isNotEmpty() ->
            cleanestDisplayName(cluster.nameVariants)
        cluster.channelVariants.isNotEmpty() ->
            cleanestDisplayName(cluster.channelVariants)
        else -> ""
    }

    val groups = clusters.map { cluster ->
        val name = displayNameOf(cluster)
        // الجولة 14 (تدقيق): مقطع واحد باسمه وقناة مختلفة
        // تماماً عنه كان يأخذ ثقة عالية كأن القناة أكدت
        // الاسم. القناة تؤكد فقط إن حملت الاسم (أو حمله
        // اسمها) أو تكرر الاسم+القناة في مقطعين فأكثر.
        // أي قناة معروفة تحمل أي اسم معروف تؤكد (تدقيق 20).
        // الجولة 19 (حزمة D): «مقطعان فأكثر» وحده كان
        // واسعاً — مقطعان بالاسم نفسه من قناتين مختلفتين
        // لا تحمل أيٌّ منهما الاسم كانا يأخذان التأكيد
        // كأن القناة وافقت، والقناتان لا تتفقان أصلاً.
        // التأكيد بالتكرار لقناة واحدة تتكرر عبر مقطعين
        // فأكثر من مقاطع العنقود.
        val sharedChannel = cluster.channelKeyCounts
            .values.any { it >= 2 }
        val channelCorroborates =
            PersonSignal.CHANNEL in cluster.signals &&
                cluster.allChannelKeys().isNotEmpty() &&
                (sharedChannel ||
                    cluster.allChannelKeys().any { channelKey ->
                        cluster.allNameKeys().any { nameKey ->
                            containsTokenSequence(
                                normalizedTokens(channelKey),
                                normalizedTokens(nameKey)
                            ) || containsTokenSequence(
                                normalizedTokens(nameKey),
                                normalizedTokens(channelKey)
                            )
                        }
                    })
        val confidence = when {
            PersonSignal.MANUAL in cluster.signals ->
                PersonFolderConfidence.HIGH
            cluster.nameKey.isNotBlank() &&
                (channelCorroborates ||
                    PersonSignal.COVER in cluster.signals ||
                    cluster.nameSource == ArtistNameSource.METADATA) ->
                PersonFolderConfidence.HIGH
            cluster.nameKey.isNotBlank() ||
                PersonSignal.CHANNEL in cluster.signals ->
                PersonFolderConfidence.MEDIUM
            PersonSignal.COVER in cluster.signals ->
                PersonFolderConfidence.LOW
            else -> PersonFolderConfidence.UNKNOWN
        }
        PersonFolderGroup(
            // هدف يدوي توحيده فارغ: مفتاحه اسمه
            // المعروض نفسه فلا تتشارك مجموعتان
            // مختلفتان مفتاح التوسيع الفارغ.
            key = cluster.nameKey.ifBlank { cluster.channelKey }
                .ifBlank { name },
            name = name,
            channelName = if (cluster.channelVariants.isEmpty()) {
                ""
            } else {
                cleanestDisplayName(cluster.channelVariants)
            },
            tracks = cluster.tracks.sortedWith(
                compareBy<MediaItemData> { it.mediaType != MediaType.AUDIO }
                    .thenBy(collator) { stripMediaExtension(it.title) }
            ),
            signals = cluster.signals.toSet(),
            confidence = confidence,
            nameSource = cluster.nameSource,
            mediaType = groupMediaType,
            channelCorroborates = channelCorroborates
        )
    }.sortedWith(
        compareBy<PersonFolderGroup> {
            when {
                it.name.isNotBlank() -> 0
                it.confidence == PersonFolderConfidence.LOW -> 1
                else -> 2
            }
        }.thenBy(collator) { it.name }
    )

    // ---- اقتراحات الدمج عند الشك.
    val suggestions = mutableListOf<PersonMergeSuggestion>()
    // الجولة 4: مجموعة إزالة تكرار (الهدف + مفاتيح
    // مقاطع المصدر) بدل مسح القائمة لكل اقتراح.
    val suggestionKeys = mutableSetOf<Pair<String, List<String>>>()
    fun addSuggestion(
        from: FolderCluster,
        into: FolderCluster,
        reason: String
    ) {
        if (from === into || from !in alive || into !in alive) return
        val intoName = displayNameOf(into)
        if (intoName.isBlank()) return
        val fromName = displayNameOf(from)
        val suggestion = PersonMergeSuggestion(
            fromName = fromName,
            fromTrackKeys = from.tracks.map { personTrackKey(it) },
            intoName = intoName,
            reason = reason
        )
        val rejected = personSuggestionKey(
            suggestion.fromName, suggestion.fromTrackKeys,
            suggestion.intoName
        ) in overrides.rejectedSuggestions
        if (!rejected &&
            suggestionKeys.add(suggestion.intoName to suggestion.fromTrackKeys)
        ) {
            suggestions.add(suggestion)
        }
    }

    // الجولة 29 (حزمة D، قاعدة علي الصارمة: لا
    // اقتراح إلا بثقة عالية واقتراح خاطئ أسوأ من
    // غيابه): تعارض إشارة واحدة مع اسم مختلف ليس
    // شكاً يستحق سؤالاً — قناة تنشر لسمير وصالح
    // معاً، أو غلاف سلسلة واحد لشخصين، هو التفسير
    // الغالب لا أنهما شخص واحد باسمين. كان كل زوج
    // متعارض يولّد سؤالاً (قناة بخمسة أشخاص =
    // 10 أسئلة غريبة). السؤال يبقى فقط إن أكّدت
    // إشارة ثانية الأولى: نفس القناة ونفس الغلاف
    // معاً والاسم وحده مختلف — عندها الاسم المستعار
    // تفسير معقول فعلاً. الدمج اليدوي من الواجهة
    // يبقى متاحاً دائماً لمن عرف أنهما واحد.
    fun coverNear(a: FolderCluster, b: FolderCluster): Boolean =
        a.coverHashes.any { ha ->
            b.coverHashes.any { hb ->
                coverHashDistance(ha, hb) <=
                    COVER_HASH_MAX_DISTANCE
            }
        }
    for ((a, b) in channelConflicts) {
        if (!coverNear(a, b)) continue
        // الأصغر يُقترح دمجه في الأكبر — قرار المستخدم.
        val (small, big) = if (a.tracks.size <= b.tracks.size) a to b else b to a
        addSuggestion(small, big, "نفس القناة ونفس صورة الغلاف لكن الاسم مختلف — قد يكون الاسم مستعاراً")
    }
    for ((a, b) in coverConflicts) {
        val sameChannel = a.allChannelKeys()
            .intersect(b.allChannelKeys()).isNotEmpty()
        if (!sameChannel) continue
        val (small, big) = if (a.tracks.size <= b.tracks.size) a to b else b to a
        addSuggestion(small, big, "نفس صورة الغلاف ونفس القناة لكن الاسم مختلف — قد يكون الاسم مستعاراً")
    }
    // اسم جزئي: «العفاسي» وحده و«مشاري العفاسي» — أو اسم
    // داخل اسم أطول. مرشح وحيد فقط، واقتراح لا دمج.
    run {
        val named = clusters.filter {
            it.nameKey.isNotBlank() && it.manualDisplay == null
        }
        // توحيد كل اسم مرة واحدة — تكراره داخل الحلقة
        // التربيعية كان قلب تجميد ANR على هاتف علي
        // (bugreport 2026-12-12: main في normalizePersonName).
        val tokensByCluster = named.associateWith { normalizedTokens(it.nameKey) }
        // الجولة 3: حاوٍ محتمل لا بد أن يحوي أول كلمة من
        // الاسم الجزئي — فهرس كلمات بدل مسح الكل لكل اسم.
        val byAnyToken = mutableMapOf<String, MutableList<FolderCluster>>()
        for (person in named) {
            for (token in tokensByCluster.getValue(person).toSet()) {
                byAnyToken.getOrPut(token) { mutableListOf() }.add(person)
            }
        }
        for (small in named) {
            val smallTokens = tokensByCluster.getValue(small)
            // الجولة 30 (قاعدة علي: لا سؤال إلا بثقة
            // عالية): اسم أول شائع وحده («محمد») داخل
            // اسم أطول وحيد في المكتبة سؤال تخمين —
            // حاملوه خارجها كثيرون. لقب مميِّز وحده
            // («عفاسي» في «مشاري العفاسي») يبقى سؤالاً،
            // والدمج اليدوي متاح دائماً.
            if (smallTokens.size == 1 &&
                isCommonFirstNameToken(smallTokens.single())
            ) {
                continue
            }
            val containers = (smallTokens.firstOrNull()
                ?.let { byAnyToken[it] } ?: emptyList()).filter { big ->
                big !== small &&
                    tokensByCluster.getValue(big).size > smallTokens.size &&
                    containsTokenSequence(tokensByCluster.getValue(big), smallTokens)
            }
            val target = containers.singleOrNull() ?: continue
            addSuggestion(
                small, target,
                "الاسم جزء من اسم أطول — قد يكون الشخص نفسه"
            )
        }
        // الجولة 29 (حزمة D): تقريبي غير وحيد لا
        // يُقترح أبداً — كان يُقترح «أكبر» مرشحيه
        // وسببه نفسه يقول إنه يشبه عدة أشخاص، فسؤال
        // تخمين بعملة خلاف قاعدة علي (لا اقتراح إلا
        // بثقة عالية). الوحيد للطرفين يُدمج تلقائياً
        // في مرحلة التقريبي أعلاه، وغير الوحيد يبقى
        // منفصلاً صامتاً حتى يدمجه المستخدم بيده.
    }

    return PersonFolderResult(groups = groups, suggestions = suggestions)
}
