package com.example.media

import kotlin.math.sqrt

/**
 * «مجلد الشخص» ببصمة صوت المتحدث — الجولة 13 (حزمة A)،
 * تنفيذ تصميم `person-folder-stronger-method.md` الملزم
 * (قرار علي 2026-12-12): نحو 10 ألبومات، بصمة لكل مقطع
 * من ثلاث عيّنات حول المنتصف، «غير مصنّف» عند الشك لا
 * إسناد قسري، نقل بضغطة يتعلّم منه التطبيق، تسمية مرة
 * واحدة، على الجهاز بلا إنترنت.
 *
 * هذا الملف منطق نقي على بصمات جاهزة: تجميع بدء بارد،
 * درجة ألبوم (مركز + أمثلة مؤكدة)، مناطق إسناد ثلاث،
 * cannot-link، معايرة ذاتية للعتبة، وحالة الألبومات
 * (قرارات المستخدم) بترميزها. لا نموذج ولا أندرويد هنا —
 * الاستخراج في [VoiceprintExtractor] والفك في
 * [AudioWindowDecoder]، والفرز النصي الحالي
 * ([groupPersonFolders]) يبقى سقوطاً وإشارة تسمية/كسر
 * تعادل، لا أساساً.
 *
 * الخصوصية: البصمات نفسها لا تعيش هنا ولا في
 * SharedPreferences ولا في النسخ الاحتياطي — جدول Room
 * محلي فقط (انظر LibraryDatabase). ما يُحفَظ في الحالة
 * أدناه قرارات: أسماء ألبومات ونقولات ورفض اقتراحات،
 * كقرارات الدمج اليدوية القائمة تماماً.
 */

/** سقف الألبومات التلقائية المقترحة (قرار علي: نحو 10). */
const val MAX_AUTO_ALBUMS = 10

/** أصغر عنقود بدء بارد يُقترح ألبوماً. */
const val MIN_ALBUM_CLUSTER_SIZE = 3

/**
 * عتبة إسناد تلقائي بدايةً لـ CAM++ — تُعايَر ذاتياً
 * ضمن أرضية عالية. الجولة 23 (أولوية علي من هاتفه
 * 2026-12-13 21:47): الفرز ضعيف وأصوات لا تمتّ
 * للمجلد تظهر سؤالاً — اقتراح خاطئ أسوأ من غياب
 * اقتراح ولو قلّت التغطية. العتبات القديمة
 * (تلقائي 0.40 واقتراح 0.28، ومعايرة قد تنزل
 * بالاقتراح إلى 0.20) كانت في قلب توزيع أصوات
 * غريبة متشابهة/ضجيج/موسيقى خلفية مشتركة.
 * محاكاة أصوات متنوعة (مراكز متشابهة، جلسات،
 * موسيقى خلفية، ضيف، تحوّل أسلوب تلاوة/محاضرة؛
 * 3000 نفس الشخص + 3000 غريب): اقتراحات خاطئة
 * 401 (13.4% من الغرباء، دقة سؤال 12.8%) عند
 * القديمة، و1 (0.03%، دقة 98.8%) عند الجديدة
 * مع بوابات الهامش/الجودة/المركز أدناه، مقابل
 * تغطية تلقائية 71.6%←67.0% — ثمن مقصود.
 */
const val VOICE_AUTO_THRESHOLD = 0.52f

/** عتبة سؤال الاقتراح: ثقة عالية فقط، وإلا صمت. */
const val VOICE_SUGGEST_THRESHOLD = 0.45f

/** هامش لازم عن ثاني ألبوم للإسناد التلقائي. */
const val VOICE_ASSIGN_MARGIN = 0.08f

/**
 * هامش لازم للسؤال نفسه: مقطع بين ألبومين بالتساوي
 * سؤاله تخمين بعملة، فيبقى «غير مصنّف» صامتاً
 * ينقله المستخدم بيده إن عرفه.
 */
const val VOICE_SUGGEST_MARGIN = 0.05f

/**
 * أدنى تشابه مع مركز الألبوم نفسه (لا أمثلته فقط):
 * أعلى 3 أمثلة من 50 قد تلتقط ضيفاً أو موسيقى
 * مشتركة في مقاطع قليلة وترفع غريباً فوق العتبة
 * ومركزه بعيد — المركز بوابة ضد ذلك.
 */
const val VOICE_AUTO_MIN_CENTROID = 0.38f
const val VOICE_SUGGEST_MIN_CENTROID = 0.32f

/**
 * أقصى ما يساعد به النص لعبور عتبة: مكافأة الاسم/
 * القناة ترتّب وتوسّع الهامش، لكن درجة الصوت وحدها
 * يجب أن تكون ضمن 0.02 من العتبة — اسم مطابق لا
 * يصنع سؤالاً من صوت غريب.
 */
const val VOICE_TEXT_THRESHOLD_HELP = 0.02f

/**
 * عتبة ربط التجميع الهرمي (متوسط الربط) عند البدء
 * البارد: ألين من عتبة الإسناد لأن متوسط أزواج العنقود
 * أخفض من تشابه مقطع بمركز ألبومه عادة.
 */
const val VOICE_CLUSTER_LINKAGE = 0.35f

/** مكافأة نص كاسر تعادل: اسم مطابق / قناة الألبوم. */
const val VOICE_NAME_BONUS = 0.05f
const val VOICE_CHANNEL_BONUS = 0.035f

/**
 * سقف مكافأة النص مجتمعة (الجولة 23): الاسم والقناة
 * معاً كانا يجمعان 0.085 — أكثر من هامش الإسناد
 * [VOICE_ASSIGN_MARGIN] — فيقلب النصُّ هامشَ صوت واضحاً
 * ويدفع درجة دون العتبة لإسناد تلقائي، خلاف قاعدة
 * التصميم «كاسر تعادل صغير لا يقلب هامشاً واضحاً».
 * بالسقف 0.05 لا يتجاوز فارق المكافأة بين ألبومين
 * الهامشَ أبداً.
 */
const val VOICE_TEXT_BONUS_CAP = 0.05f

/**
 * أدنى جودة بصمة للإسناد التلقائي وللسؤال: الجودة
 * اتفاق النوافذ الثلاث متبادلاً؛ دون 0.25 النوافذ
 * لأصوات مختلفة غالباً (ضيف/نشيد جماعي/مقدمة
 * باقية) ومتوسطها بصمة لا تخص أحداً. لا إسناد ولا
 * سؤال عندها — «غير مصنّف» صامت، فالسؤال الخاطئ
 * أسوأ من غيابه (أولوية علي).
 *
 * الجولة 24 (عيب مؤكد): كانت بوابة التلقائي 0.25
 * ألين من بوابة السؤال 0.30 — مقطع جودة 0.27
 * ودرجة عالية يُسند صامتاً بلا أن يُسأل عنه،
 * والإسناد الصامت الخاطئ أسوأ من سؤال خاطئ.
 * بُدّلت: التلقائي 0.30 والسؤال 0.25، فالمقطع
 * عالي الدرجة منخفض الجودة يصير سؤالاً يؤكده
 * المستخدم لا إسناداً صامتاً. قياس محاكاة قبل/
 * بعد (3000 نفس الشخص + 3000 غريب، منهم جودة
 * 0.27): أسئلة خاطئة 3 ← 3 (دقة 98.9% ← 99.4%)،
 * إسناد تلقائي خاطئ 0 ← 0، تغطية نفس الشخص
 * (مصنّف أو مقترح) 76.3% ← 77.2% — التلقائي
 * وحده 67.1% ← 59.7% لأن الباقي صار سؤالاً.
 */
const val VOICE_AUTO_MIN_QUALITY = 0.30f
const val VOICE_SUGGEST_MIN_QUALITY = 0.25f

/**
 * أدنى جودة بصمة بذرة تدخل تجميع البدء البارد أو
 * أمثلة ملف ألبوم (الجولة 24): بذرة نوافذها
 * مختلفة الأصوات بصمتها متوسط لا يخص أحداً،
 * فتُلوّث العنقود ومركز الألبوم وتجرّ أسئلة
 * خاطئة لغيرها. المؤكدات بقرار المستخدم تدخل
 * الملف مهما كانت جودتها — قراره فوق الجودة.
 */
const val VOICE_SEED_MIN_QUALITY = 0.25f

/**
 * عتبة اقتراح دمج ألبومين بصوتهما (الجولة 23): تشابه
 * مركزي ألبومين من النوع نفسه فوقها يعني غالباً شخصاً
 * واحداً انقسم ألبومين (تلاوة/محاضرة، أو بذرتان) —
 * اقتراح قبول/رفض لا دمج صامت. مركزا متحدثين مختلفين
 * نادراً ما يتجاوزان 0.3، و0.55 فوق عتبة الإسناد
 * التلقائي نفسها بهامش — سؤال الدمج الخاطئ كسؤال
 * المقطع الخاطئ: لا يظهر إلا بثقة عالية.
 */
const val VOICE_MERGE_SUGGEST_SIMILARITY = 0.55f

/** تشابه أدنى لاقتراح دمج ألبومين يحملان الاسم نفسه. */
const val VOICE_MERGE_SUGGEST_SAME_NAME_SIMILARITY = 0.30f

/** أمثلة ملف ألبوم قصوى (بذور + مؤكدة) لحساب الدرجة. */
const val MAX_ALBUM_EXEMPLARS = 50

/**
 * سقوف المكتبات الكبيرة (الجولة 18د — إصلاح عيب مؤكد):
 * التجميع الدقيق بمتوسط الربط يبني مصفوفة تشابه n×n
 * ويحسب كل الأزواج، فمكتبة 10 آلاف بصمة تعني 400MB
 * مصفوفة و~50 مليون جيب تمام — تجميد/نفاد ذاكرة.
 * حتى [EXACT_CLUSTER_LIMIT] بصمة يبقى المسار الدقيق
 * كما هو حرفياً (مصفوفة ≤ ~2MB و≤ ~245 ألف زوج)،
 * وفوقها تجميع تدريجي بمراكز عناقيد: مقارنات كل مقطع
 * ≤ [MAX_INCREMENTAL_CLUSTERS] مركزاً في مرورين، فالزمن
 * خطي في n والذاكرة O(n + مراكز×أبعاد) بلا مصفوفة.
 * سقف المراكز 128 أكثر من 12 ضعف سقف الألبومات
 * العشرة، فلا يقيّد ألبوماً حقيقياً في مكتبة شخصية؛
 * ما يقيّده هو عناقيد الضجيج/الشواذ فقط.
 */
const val EXACT_CLUSTER_LIMIT = 700
const val MAX_INCREMENTAL_CLUSTERS = 128

/**
 * عيّنة معايرة قصوى بالمقاطع: فوقها تُعيَّن العتبة من
 * عيّنة ممثلة بهذا الحجم بدل المرور على كل أزواج
 * المكتبة، فأزواج المعايرة ≤ ~51 ألفاً مهما كبرت
 * المكتبة. 320 مقطعاً يعطي مئات الأزواج لكل طرف
 * (سقف الدرجات 400) وهو أضعاف حد العشرين الأدنى
 * للمعايرة، فلا تتأثر جودة العتبة عملياً.
 */
const val CALIBRATION_SAMPLE_ITEMS = 320

/** بصمة مقطع جاهزة: متجه مُطبَّع L2، أو فشل بسبب صادق. */
data class TrackVoiceprint(
    val trackKey: String,
    val embedding: FloatArray?,
    /** اتفاق العيّنات الثلاث 0..1 (جودة)؛ 0 عند الفشل. */
    val quality: Float = 0f,
    /** سبب الفشل الصادق للعرض؛ null عند النجاح. */
    val failureReason: String? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TrackVoiceprint) return false
        return trackKey == other.trackKey &&
            quality == other.quality &&
            failureReason == other.failureReason &&
            embedding.contentEqualsNullable(other.embedding)
    }

    override fun hashCode(): Int {
        var result = trackKey.hashCode()
        result = 31 * result + quality.hashCode()
        result = 31 * result + (failureReason?.hashCode() ?: 0)
        result = 31 * result + (embedding?.contentHashCode() ?: 0)
        return result
    }
}

private fun FloatArray?.contentEqualsNullable(other: FloatArray?): Boolean =
    if (this == null || other == null) this === other else contentEquals(other)

/** تعريف ألبوم: اسم علي مرة واحدة، واسم مقترح من النص. */
data class SpeakerAlbumDef(
    val id: String,
    /** اسم سمّاه المستخدم؛ "" لم يُسمَّ بعد. */
    val name: String = "",
    /** اسم مقترح من إشارة النص الغالبة على مقاطعه. */
    val suggestedName: String = "",
    /** أنشأه المستخدم يدوياً (يجوز فوق سقف العشرة). */
    val manual: Boolean = false,
    /**
     * مقاطع بذرة العنقود المقترح (مفاتيح، حتى
     * [MAX_ALBUM_EXEMPLARS]): أساس ملف الألبوم قبل أي
     * تأكيد، وتُحذف منها مقاطع أخرجها المستخدم.
     */
    val seedTrackKeys: List<String> = emptyList(),
    /**
     * الجولة 14 (ملاحظة علي): نوع الألبوم — ألبومات
     * الصوت منفصلة عن ألبومات الفيديو ولا يختلطان في
     * ألبوم واحد أبداً. null = ألبوم قديم قبل الفصل:
     * يُستنتج نوعه من أغلبية بذوره/مؤكداته عند الإسناد
     * ويُطرد منه النوع الآخر.
     */
    val mediaType: MediaType? = null
) {
    val displayName: String
        get() = name.ifBlank { suggestedName }
}

/**
 * مفتاح قرار ألبوم: مقطع ونوعه معاً (الجولة 21).
 * المفتاح نفسه قد يوجد نسختين صوت وفيديو (ملف واحد في
 * القائمتين)، فقرار بمفتاح وحده كان يجعل نقل نسخة
 * يدهس تأكيد أختها أو يطردها من ألبوم نوعها. [mediaType]
 * null = قرار قديم قبل كتابة النوع في المفتاح: يبقى
 * مقروءاً ويُحترم ضمن نوع ألبومه، ويتفرع تأكيداً لكل
 * نوع عند تقسيم ألبومه (انظر [splitMixedSpeakerAlbums]).
 */
data class AlbumDecisionKey(
    val trackKey: String,
    val mediaType: MediaType? = null
)

/**
 * حالة ألبومات الصوت المحفوظة: قرارات المستخدم فقط.
 * [confirmed] نقل/قبول بضغطة (مقطع بنوعه ← ألبوم) لا
 * يتحرك تلقائياً أبداً — لنسختي الصوت والفيديو تأكيدان
 * مستقلان؛ [cannotLink] رفض اقتراح أو نقل بعيداً عن
 * ألبوم (مقطع بنوعه ← ألبوم) فلا يعود إليه تلقائياً
 * ولا يُقترح له؛ [seeded] اقتُرحت الألبومات مرة فلا
 * يعيد المسح التالي اقتراحها فوق قراراته.
 */
data class SpeakerAlbumState(
    val albums: List<SpeakerAlbumDef> = emptyList(),
    val confirmed: Map<AlbumDecisionKey, String> = emptyMap(),
    val cannotLink: Set<Pair<AlbumDecisionKey, String>> = emptySet(),
    val seeded: Boolean = false,
    /**
     * الجولة 23: أزواج ألبومات رفض المستخدم دمجها
     * («ليس الشخص نفسه») بمعرّفيهما مرتّبين — اقتراح
     * الدمج لا يتكرر لهما أبداً، كرفض اقتراح مقطع.
     */
    val rejectedAlbumMerges: Set<Pair<String, String>> = emptySet()
) {
    fun album(id: String): SpeakerAlbumDef? = albums.firstOrNull { it.id == id }

    /**
     * ألبوم تأكيد مقطع بنوعه: القرار المكتوب النوع أولاً،
     * وإلا القرار القديم بلا نوع (يتحقق المتصل أن ألبومه
     * من نوع المقطع قبل احترامه).
     */
    fun confirmedAlbumId(trackKey: String, mediaType: MediaType): String? =
        confirmed[AlbumDecisionKey(trackKey, mediaType)]
            ?: confirmed[AlbumDecisionKey(trackKey)]

    /** رفضٌ يمنع اقتراح/إسناد مقطع بنوعه إلى ألبوم؟ */
    fun isCannotLinked(
        trackKey: String,
        mediaType: MediaType,
        albumId: String
    ): Boolean =
        AlbumDecisionKey(trackKey, mediaType) to albumId in cannotLink ||
            AlbumDecisionKey(trackKey) to albumId in cannotLink

    /** هل رفض المستخدم دمج هذين الألبومين من قبل؟ */
    fun isAlbumMergeRejected(firstId: String, secondId: String): Boolean =
        albumMergePair(firstId, secondId) in rejectedAlbumMerges
}

/** زوج معرّفي ألبومين بترتيب ثابت (مفتاح رفض الدمج). */
fun albumMergePair(firstId: String, secondId: String): Pair<String, String> =
    if (firstId <= secondId) firstId to secondId else secondId to firstId

// ---------------------------------------------------------------------
// رياضيات المتجهات
// ---------------------------------------------------------------------

/**
 * تطبيع L2؛ متجه صفري يعود كما هو (لا قسمة على
 * صفر). الجولة 31: متجه بقيم غير منتهية كان يعود
 * كما هو فيسمّم كل درجة تلمسه بـNaN — يعود صفرياً
 * بصدق، فدرجته صفر لا «أفضل ألبوم» محجوز.
 */
fun l2Normalize(vector: FloatArray): FloatArray {
    var sum = 0.0
    for (v in vector) sum += v.toDouble() * v
    val norm = sqrt(sum).toFloat()
    if (!norm.isFinite()) return FloatArray(vector.size)
    if (norm <= 0f) return vector.copyOf()
    return FloatArray(vector.size) { vector[it] / norm }
}

/** جيب تمام متجهين (يُطبَّعان ضمنياً)؛ أبعاد مختلفة = 0. */
fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
    if (a.size != b.size || a.isEmpty()) return 0f
    var dot = 0.0
    var na = 0.0
    var nb = 0.0
    for (i in a.indices) {
        dot += a[i].toDouble() * b[i]
        na += a[i].toDouble() * a[i]
        nb += b[i].toDouble() * b[i]
    }
    if (na <= 0.0 || nb <= 0.0) return 0f
    // الجولة 31: قيمة غير منتهية في أي طرف تجعل
    // الدرجة NaN فتحجز «الأفضل» ولا تتجاوزها درجة
    // سليمة — صفر صادق: لا دليل تشابه.
    val result = (dot / sqrt(na * nb)).toFloat()
    return if (result.isFinite()) result else 0f
}

/**
 * مركز مجموعة بصمات: متوسط مُطبَّع؛ فارغة = null.
 * الجولة 31: بصمة تالفة (قيم غير منتهية/صفرية)
 * تُستبعَد وحدها ولو كانت الأولى — كانت تسمّم
 * المركز كله بـNaN. مجموع متعاكس يلغي نفسه =
 * null، لا متجه صفري يتنكر مركزاً.
 */
fun embeddingCentroid(embeddings: List<FloatArray>): FloatArray? {
    val usable = embeddings.filter { vector ->
        vector.isNotEmpty() &&
            vector.all { it.isFinite() } &&
            vector.any { it != 0f }
    }
    val first = usable.firstOrNull() ?: return null
    val sum = FloatArray(first.size)
    var count = 0
    for (embedding in usable) {
        if (embedding.size != first.size) continue
        for (i in sum.indices) sum[i] += embedding[i]
        count++
    }
    if (count == 0) return null
    val normalized = l2Normalize(sum)
    return if (normalized.any { it != 0f }) normalized else null
}

/**
 * درجة مقطع لألبوم: 0.7×جيب التمام مع المركز +
 * 0.3×متوسط أعلى 3 أمثلة — الشخص نفسه بأنماط (محاضرة/
 * تلاوة) يلتقطه أقرب مثال، ومركز وحده يذيب الأنماط،
 * ومثال مؤكد واحد خاطئ لا يجرّ العنقود وحده.
 */
fun albumVoiceScore(
    embedding: FloatArray,
    centroid: FloatArray?,
    exemplars: List<FloatArray>
): Float {
    if (centroid == null && exemplars.isEmpty()) return 0f
    val centerScore = centroid?.let { cosineSimilarity(embedding, it) } ?: 0f
    if (exemplars.isEmpty()) return centerScore
    // الجولة 23: أعلى 3 بمرور واحد بلا قائمة وفرز —
    // تُستدعى لكل مقطع×ألبوم (1438×10) عند كل إعادة
    // إسناد، والفرز الكامل لخمسين درجة هدر محض.
    var top1 = Float.NEGATIVE_INFINITY
    var top2 = Float.NEGATIVE_INFINITY
    var top3 = Float.NEGATIVE_INFINITY
    for (exemplar in exemplars) {
        val score = cosineSimilarity(embedding, exemplar)
        when {
            score > top1 -> {
                top3 = top2
                top2 = top1
                top1 = score
            }
            score > top2 -> {
                top3 = top2
                top2 = score
            }
            score > top3 -> top3 = score
        }
    }
    val count = minOf(3, exemplars.size)
    var topSum = top1
    if (count >= 2) topSum += top2
    if (count >= 3) topSum += top3
    val exemplarScore = topSum / count
    return 0.7f * centerScore + 0.3f * exemplarScore
}

/**
 * اختيار [limit] عنصراً منتشراً بانتظام عبر القائمة
 * كلها لا أولها (الجولة 23): بذور عنقود كبير أولُها
 * قد تكون جلسة تسجيل واحدة متشابهة، والمنتشر يمثّل
 * أنماط الشخص عبر مكتبته. قائمة ضمن السقف تعود كما هي.
 */
fun <T> spreadTake(items: List<T>, limit: Int): List<T> {
    if (limit <= 0) return emptyList()
    if (items.size <= limit) return items
    return List(limit) { index ->
        items[(index.toLong() * items.size / limit).toInt()]
    }
}

// ---------------------------------------------------------------------
// معايرة ذاتية للعتبة
// ---------------------------------------------------------------------

/** عتبتا إسناد/اقتراح بعد المعايرة (أو الافتراضيتان). */
data class VoiceThresholds(
    val auto: Float = VOICE_AUTO_THRESHOLD,
    val suggest: Float = VOICE_SUGGEST_THRESHOLD,
    val calibrated: Boolean = false
)

/**
 * معايرة ذاتية على مكتبة المستخدم: أزواج بنفس الاسم
 * والقناة المؤكدين نصياً «نفس الشخص» زائفاً، وأسماء
 * مختلفة «مختلف»، مضافاً إليها قرارات المستخدم
 * ([decisionPairScores]). الجولة 23 (أولوية علي):
 * المعايرة القديمة قد تنزل بعتبة السؤال إلى 0.20
 * فتسأل عن كل صوت غريب تقريباً — الآن أرضيات عالية
 * لا تنزل تحتها مهما قال التوزيع، وذيل «مختلف» عند
 * المئوي 95 لا 90، وعتبة السؤال فوق ذيل المختلف
 * بهامش. الدقة قبل التغطية. أقل من 20 زوجاً في أي
 * طرف = الافتراضيتان العاليتان كما هما. تبديل
 * النموذج يعيد المعايرة حتماً لأن البصمات تُعاد.
 *
 * الجولة 25 (عيب مقاس): أرضيتا الجولة 23
 * (تلقائي 0.48/سؤال 0.41) دون الافتراضيتين
 * (0.52/0.45)، ودرجات أزواج مقطع×مقطع أخفض
 * بنيوياً من درجة مقطع×ألبوم (مركز+أعلى أمثلة)
 * فالمعايرة تهبط للأرضيتين في مكتبة عادية وتُلغي
 * رفع الجولتين 23/24. محاكاة قبل/بعد (3000 نفس
 * الشخص + 3000 غريب، إعداد الجولة 24): أسئلة
 * خاطئة 16 عند الأرضيتين القديمتين مقابل 3 عند
 * الافتراضيتين، وإسناد خاطئ 0 في الحالتين،
 * وتغطية نفس الشخص 2478 مقابل 2316 — ثمن مقصود
 * بقاعدة علي «لا اقتراح إلا بثقة عالية». المعايرة
 * الآن ترفع العتبتين فقط متى تقاربت أصوات
 * المكتبة، ولا تنزل بهما تحت الافتراضيتين أبداً.
 */
fun calibrateVoiceThresholds(
    sameSpeakerScores: List<Float>,
    differentSpeakerScores: List<Float>
): VoiceThresholds {
    // الجولة 26: درجة غير منتهية (بصمة تالفة وصلت
    // أزواج القرارات) كانت تسمّم المئويات فتخرج
    // عتبتان NaN تقارن كل بوابة بهما فشلاً صامتاً —
    // تُستبعد، وإن نقص طرف عن حدّه فالافتراضيتان.
    val sameScores = sameSpeakerScores.filter { it.isFinite() }
    val differentScores =
        differentSpeakerScores.filter { it.isFinite() }
    if (sameScores.size < 20 || differentScores.size < 20) {
        return VoiceThresholds()
    }
    fun percentile(sorted: List<Float>, fraction: Float): Float {
        val index = (fraction * (sorted.size - 1)).toInt()
            .coerceIn(0, sorted.size - 1)
        return sorted[index]
    }
    val sameLow = percentile(sameScores.sorted(), 0.10f)
    val diffHigh = percentile(differentScores.sorted(), 0.95f)
    // الجولة 25: الأرضيتان هما الافتراضيتان نفسهما —
    // المعايرة ترفع فقط (انظر قياس رأس الدالة).
    // الجولة 30 (عيب مقاس): سقف التلقائي 0.62 وقيد
    // السؤال «دون التلقائي بـ0.03» كانا يهزمان
    // المعايرة متى تقاربت الأصوات فعلاً — توزيع
    // متداخل (نفس الشخص 0.55 والغريب 0.50) كان
    // يعطي تلقائياً 0.525 وسؤالاً 0.495، أي سؤالاً
    // تحت ذيل الغرباء نفسه وإسناداً صامتاً فوقه
    // بقليل، وتوزيع منزاح عالياً (0.90/0.80) كان
    // يُخنق عند 0.62/0.59 فيُسند غريبٌ درجته 0.80
    // صامتاً. الآن التلقائي فوق ذيل الغرباء بهامش
    // دائماً والسؤال فوق الذيل بهامشه، والسقف 0.95
    // لا يمسّ مكتبة عادية (منتصفها دون 0.62 أصلاً)
    // ويحمي المتقاربة — تغطية أقل وسؤال أصدق،
    // بقاعدة علي. قياس قبل/بعد: متداخل 0.525/0.495
    // ← 0.61/0.58، منزاح 0.62/0.59 ← 0.85/0.82،
    // عادي (0.55/0.05) ثابت 0.52/0.45.
    // الجولة 31 (باقي الجولة 30): سقف التلقائي
    // 0.95 كان يهزم «فوق الذيل دائماً» في مكتبة
    // انزاح توزيعها كله عالياً — ذيل غرباء 0.90
    // تلقائيه 0.95 بهامش 0.05 فقط، وذيل 0.93
    // سؤاله 0.92 تحت الذيل نفسه. السقف الآن 1.05
    // (فوق أقصى درجة صوت ممكنة) فالهامشان ثابتان
    // مهما انزاح التوزيع: تلقائي ذيل+0.11 وسؤال
    // ذيل+0.08 — مكتبة أصواتها لا تتمايز لا إسناد
    // فيها ولا سؤال، بقاعدة علي. توزيعات الجولة
    // 30 (ذيل ≤0.84) كما كانت حرفياً.
    val auto = maxOf(
        (sameLow + diffHigh) / 2f,
        diffHigh + 0.11f
    ).coerceIn(VOICE_AUTO_THRESHOLD, 1.05f)
    // السؤال فوق ذيل أصوات الغرباء بهامش، ودون
    // التلقائي دائماً، ولا ينزل عن الافتراضية أبداً.
    val suggest = minOf(
        maxOf(auto - 0.07f, diffHigh + 0.08f),
        auto - 0.03f
    ).coerceAtLeast(VOICE_SUGGEST_THRESHOLD)
    return VoiceThresholds(auto = auto, suggest = suggest, calibrated = true)
}

/**
 * درجات أزواج معايرة من قرارات المستخدم نفسه
 * (الجولة 23 — التصميم §5: «تتحدث العتبة مع كل
 * تصحيح مؤكد»، ولم تكن تفعل): مقطعان أكّدهما في
 * الألبوم نفسه بنوع واحد = «نفس الشخص» بيقينه هو،
 * ومؤكدان في ألبومين مختلفين من النوع نفسه =
 * «مختلف»، ومقطع رفضه لألبوم مقابل مؤكدات ذلك
 * الألبوم = «مختلف» (أمثلة سلبية صعبة: صوت قريب
 * رفضه بنفسه). أزواج حتمية الترتيب بسقف لكل طرف،
 * وفصل النوعين صارم: قرار مكتوب النوع لا يعايِر
 * إلا نوعه، والقديم بلا نوع يُترك (نوعه غير مؤكد).
 */
fun decisionPairScores(
    voiceprints: Map<String, TrackVoiceprint>,
    state: SpeakerAlbumState,
    maxPairsPerSide: Int = 200
): Pair<List<Float>, List<Float>> {
    if (maxPairsPerSide <= 0) return emptyList<Float>() to emptyList()
    // الجولة 30: بصمة تالفة القيم لا تحجز خانة من
    // سقف أزواج قرارات المعايرة بدرجة NaN.
    fun embeddingOf(key: AlbumDecisionKey): FloatArray? =
        voiceprints[key.trackKey]?.embedding?.takeIf { vector ->
            vector.all { it.isFinite() } && vector.any { it != 0f }
        }
    // مؤكدات كل (ألبوم، نوع) بمفاتيح مرتبة حتمياً.
    val confirmedByAlbumType =
        mutableMapOf<Pair<String, MediaType>, MutableList<FloatArray>>()
    val albumIds = state.albums.map { it.id }.toSet()
    for ((decision, albumId) in state.confirmed.entries
        .sortedBy { it.key.trackKey }
    ) {
        if (albumId !in albumIds) continue
        val type = decision.mediaType ?: continue
        val embedding = embeddingOf(decision) ?: continue
        confirmedByAlbumType
            .getOrPut(albumId to type) { mutableListOf() }
            .add(embedding)
    }
    val groups = confirmedByAlbumType.entries
        .sortedWith(compareBy({ it.key.second }, { it.key.first }))
    // رفض مقطع لألبوم: مقابل مؤكدات الألبوم المرفوض
    // من نوع المقطع نفسه — «مختلف» بقرار المستخدم.
    // الجولة 31: الأزواج نفسها لا تُجسَّد قائمة —
    // رفضٌ كثير × مؤكدات كثيرة قائمة تربيعية في
    // الذاكرة عند كل تغيّر قرار، وإن لم يُحسب منها
    // إلا سقفها. يُحفَظ المرفوض ومؤكدات ألبومه
    // مرجعاً، والمرور عليها عند العرض بالترتيب نفسه.
    val rejectedSources =
        mutableListOf<Pair<FloatArray, List<FloatArray>>>()
    for ((decision, albumId) in state.cannotLink
        .sortedBy { it.first.trackKey }
    ) {
        val type = decision.mediaType ?: continue
        val embedding = embeddingOf(decision) ?: continue
        val albumEmbeddings =
            confirmedByAlbumType[albumId to type].orEmpty()
        if (albumEmbeddings.isNotEmpty()) {
            rejectedSources.add(embedding to albumEmbeddings)
        }
    }
    // الجولة 24 (عيب أداء مؤكد): كل الأزواج كانت
    // تُحسب ثم تُخفَّض للسقف — ألف مؤكد في ألبومين
    // يعني ~500 ألف جيب تمام عند كل تغيّر قرار.
    // الآن خطوة حتمية على رقم الزوج التسلسلي كما
    // في معايرة النص: لا يُحسب إلا زوج مختار،
    // والاختيار منتشر عبر المجموعات كلها لا أولها.
    var sameTotal = 0L
    for ((_, embeddings) in groups) {
        sameTotal += embeddings.size.toLong() *
            (embeddings.size - 1) / 2
    }
    var differentTotal = rejectedSources.sumOf {
        it.second.size.toLong()
    }
    for (a in groups.indices) {
        for (b in a + 1 until groups.size) {
            if (groups[a].key.second != groups[b].key.second) continue
            differentTotal += groups[a].value.size.toLong() *
                groups[b].value.size
        }
    }
    // اختيار منتشر: الزوج رقم k من total يُؤخذ إن
    // عبر حدّ خانة من خانات السقف — منتشر حتى لو
    // تجاوز المجموع السقف بقليل، لا أول السقف فقط.
    fun selected(index: Long, total: Long): Boolean =
        total <= maxPairsPerSide ||
            (index + 1) * maxPairsPerSide / total >
            index * maxPairsPerSide / total
    val same = mutableListOf<Float>()
    var sameIndex = 0L
    for ((_, embeddings) in groups) {
        for (i in embeddings.indices) {
            for (j in i + 1 until embeddings.size) {
                if (selected(sameIndex++, sameTotal)) {
                    same.add(
                        cosineSimilarity(embeddings[i], embeddings[j])
                    )
                }
            }
        }
    }
    val different = mutableListOf<Float>()
    var differentIndex = 0L
    fun offerDifferent(a: FloatArray, b: FloatArray) {
        if (selected(differentIndex++, differentTotal)) {
            different.add(cosineSimilarity(a, b))
        }
    }
    for (a in groups.indices) {
        for (b in a + 1 until groups.size) {
            if (groups[a].key.second != groups[b].key.second) continue
            for (embeddingA in groups[a].value) {
                for (embeddingB in groups[b].value) {
                    offerDifferent(embeddingA, embeddingB)
                }
            }
        }
    }
    for ((embedding, albumEmbeddings) in rejectedSources) {
        for (other in albumEmbeddings) {
            offerDifferent(embedding, other)
        }
    }
    return same to different
}

/**
 * مفتاح ذاكرة المعايرة (الجولة 23 — عيب مؤكد): كان
 * عدد البصمات ومجموع تجزئة مفاتيحها فقط، فتعديل وسوم
 * جماعي (الجولة 22) يبدّل أسماء/قنوات المعايرة أو
 * إعادة مسح مقطع تبدّل بصمته والمفتاح ثابت، فتبقى
 * عتبة قديمة طوال الجلسة. المفتاح الآن يخلط لكل
 * بصمة مفتاحها واسمها وقناتها ونوعها وعيّنة من
 * مكوّناتها وجودتها، وقرارات التأكيد/الرفض كلها.
 * كلفته خطية صغيرة بجانب حساب الأزواج نفسه.
 */
fun calibrationCacheKey(
    voiceprints: Map<String, TrackVoiceprint>,
    nameKeyOf: (String) -> String,
    channelKeyOf: (String) -> String,
    typeOfKey: (String) -> MediaType?,
    state: SpeakerAlbumState
): Int {
    var hash = voiceprints.size
    for ((trackKey, print) in voiceprints.entries.sortedBy { it.key }) {
        hash = 31 * hash + trackKey.hashCode()
        hash = 31 * hash + nameKeyOf(trackKey).hashCode()
        hash = 31 * hash + channelKeyOf(trackKey).hashCode()
        hash = 31 * hash + (typeOfKey(trackKey)?.ordinal ?: -1)
        hash = 31 * hash + print.quality.toRawBits()
        val embedding = print.embedding
        if (embedding == null) {
            hash = 31 * hash + (print.failureReason?.hashCode() ?: 0)
        } else {
            // عيّنة مكوّنات منتشرة تكشف تبدّل البصمة
            // دون تجزئة 192 قيمة لكل مقطع.
            var index = 0
            while (index < embedding.size) {
                hash = 31 * hash + embedding[index].toRawBits()
                index += 24
            }
        }
    }
    for ((decision, albumId) in state.confirmed.entries
        .sortedBy { it.key.trackKey }
    ) {
        hash = 31 * hash + decision.trackKey.hashCode()
        hash = 31 * hash + (decision.mediaType?.ordinal ?: -1)
        hash = 31 * hash + albumId.hashCode()
    }
    for ((decision, albumId) in state.cannotLink
        .sortedBy { it.first.trackKey }
    ) {
        hash = 31 * hash + decision.trackKey.hashCode()
        hash = 31 * hash + (decision.mediaType?.ordinal ?: -1)
        hash = 31 * hash + albumId.hashCode() + 1
    }
    return hash
}

/**
 * هل اكتمل مسح المكتبة بما يكفي لاقتراح ألبومات
 * البدء البارد (الجولة 23 — عيب مؤكد): الاقتراح كان
 * يقع عند أول فتح بعد مسح جزئي موقوف (200 من 1438
 * مثلاً) فيُبذَر من أول المكتبة ويُختم `seeded`،
 * وبقية الأشخاص في الباقي لا ألبوم لهم أبداً.
 * التجميع على مكتبة كاملة أو شبه كاملة وحده: المتبقي
 * بلا بصمة/فشل ≤1% أو ≤5 مقاطع (تنزيلات جديدة)،
 * والمسح الخلفي المضمون يكمل الباقي فيُقترح عندها.
 */
fun shouldSeedSpeakerAlbums(
    scannedTracks: Int,
    totalTracks: Int,
    embeddedTracks: Int
): Boolean {
    if (totalTracks <= 0 || embeddedTracks < MIN_ALBUM_CLUSTER_SIZE) {
        return false
    }
    val remaining = (totalTracks - scannedTracks).coerceAtLeast(0)
    return remaining <= maxOf(5, totalTracks / 100)
}

/**
 * درجات أزواج المعايرة من إشارات النص: [nameKeyOf] و
 * [channelKeyOf] مفاتيح موحَّدة ("" = غير معروف).
 * حتى [CALIBRATION_SAMPLE_ITEMS] بصمة المسار الأصلي
 * كما هو (عيّنة أزواج بخطوة ثابتة حتمية بسقف لكل
 * طرف). فوقها لا مرور على كل أزواج المكتبة أصلاً —
 * ذاك المرور نفسه تربيعي ولو رُفضت معظم الأزواج —
 * بل عيّنة مقاطع ممثلة بسقف [CALIBRATION_SAMPLE_ITEMS]
 * (انظر [calibrationPairScoresSampled]) وأزواجها فقط.
 */
fun calibrationPairScores(
    voiceprints: List<TrackVoiceprint>,
    nameKeyOf: (String) -> String,
    channelKeyOf: (String) -> String,
    maxPairsPerSide: Int = 400,
    typeOfKey: (String) -> MediaType? = { null }
): Pair<List<Float>, List<Float>> {
    if (maxPairsPerSide <= 0) return emptyList<Float>() to emptyList()
    // الجولة 25: بصمة منخفضة الجودة (نوافذ مختلفة
    // الأصوات، متوسطها لا يخص أحداً) لا تدخل أزواج
    // المعايرة كما لا تبذر عنقوداً ولا ملف ألبوم —
    // كانت تخفض ذيل «نفس الشخص» وترفع ذيل «مختلف»
    // عشوائياً فتفسد العتبة المعايَرة. أزواج قرارات
    // المستخدم تبقى كما هي: يقينه فوق الجودة.
    // الجولة 30: بصمة تالفة القيم لا تحجز خانة من
    // سقف أزواج المعايرة بدرجة NaN تُصفّى لاحقاً.
    // الجولة 32: بصمة مكررة بالمفتاح نفسه ليست
    // زوج «نفس الشخص» بتشابه 1 يسمّم ذيل المعايرة.
    val usable = voiceprints.distinctBy { it.trackKey }
        .filter { print ->
            val embedding = print.embedding
            embedding != null &&
                embedding.all { it.isFinite() } &&
                embedding.any { it != 0f } &&
                print.quality >= VOICE_SEED_MIN_QUALITY
        }
    return if (usable.size <= CALIBRATION_SAMPLE_ITEMS) {
        calibrationPairScoresExact(
            usable, nameKeyOf, channelKeyOf, maxPairsPerSide, typeOfKey
        )
    } else {
        calibrationPairScoresSampled(
            usable, nameKeyOf, channelKeyOf, maxPairsPerSide, typeOfKey
        )
    }
}

/** مسار المعايرة الأصلي للمكتبات الصغيرة — بلا تغيير. */
private fun calibrationPairScoresExact(
    usable: List<TrackVoiceprint>,
    nameKeyOf: (String) -> String,
    channelKeyOf: (String) -> String,
    maxPairsPerSide: Int,
    typeOfKey: (String) -> MediaType?
): Pair<List<Float>, List<Float>> {
    // الجولة 24 (عيب معايرة مؤكد): كان يُؤخذ أول
    // 400 زوج من كل طرف مع خروج مبكر، والمكتبة
    // مرتّبة غالباً بكتل شخص واحد متتالية فتأتي
    // المعايرة من أول متحدثين في المكتبة وحدهم.
    // هنا ≤320 بصمة فكل الأزواج ≤ ~51 ألفاً:
    // تُجمع كلها وتُخفَّض بانتظام عبر القائمة
    // كاملة كما في مسار العيّنة للمكتبات الكبيرة.
    val sameAll = mutableListOf<Float>()
    val differentAll = mutableListOf<Float>()
    for (i in usable.indices) {
        val a = usable[i]
        val nameA = nameKeyOf(a.trackKey)
        val channelA = channelKeyOf(a.trackKey)
        val typeA = typeOfKey(a.trackKey)
        for (j in i + 1 until usable.size) {
            val b = usable[j]
            // أزواج عبر النوعين لا تعايِر: ألبومات
            // الصوت والفيديو منفصلة (الجولة 14).
            val typeB = typeOfKey(b.trackKey)
            if (typeA != null && typeB != null && typeA != typeB) continue
            val nameB = nameKeyOf(b.trackKey)
            val channelB = channelKeyOf(b.trackKey)
            val isSame = nameA.isNotBlank() && nameA == nameB &&
                channelA.isNotBlank() && channelA == channelB
            val isDifferent = nameA.isNotBlank() && nameB.isNotBlank() &&
                nameA != nameB
            when {
                isSame ->
                    sameAll.add(cosineSimilarity(a.embedding!!, b.embedding!!))
                isDifferent ->
                    differentAll.add(
                        cosineSimilarity(a.embedding!!, b.embedding!!)
                    )
            }
        }
    }
    fun capEvenly(scores: List<Float>): List<Float> =
        if (scores.size <= maxPairsPerSide) {
            scores
        } else {
            List(maxPairsPerSide) { k ->
                scores[(k.toLong() * scores.size / maxPairsPerSide).toInt()]
            }
        }
    return capEvenly(sameAll) to capEvenly(differentAll)
}

/**
 * مفتاح انتشار حتمي لمؤشر: ترتيب شبه عشوائي ثابت بين
 * التشغيلات (بلا Random) يبعثر المقاطع المتجاورة في
 * المكتبة — وهي غالباً لشخص واحد متتالية — فلا تنحاز
 * عيّنة أو بذرة عنقود لأول المكتبة.
 */
private fun spreadKey(index: Int): Long =
    ((index + 1).toLong() * -7046029254386353131L) ushr 33

/**
 * معايرة مكتبة كبيرة من عيّنة مقاطع ممثلة بسقف
 * [CALIBRATION_SAMPLE_ITEMS]: تُجمَع المقاطع باسمها
 * النصي (بلا اسم لا زوج معايرة ممكن أصلاً فيُستبعَد)
 * ويُؤخذ بالتناوب من كل اسم، فلا يطغى متحدث غالب على
 * العيّنة ولا يختفي متحدث أقلية منها — أزواج «مختلف»
 * تبقى وفيرة ولو كان 99% من المكتبة لشخص واحد،
 * والمئويات توزن المتحدثين لا حجم مكتباتهم. داخل كل
 * اسم انتشار حتمي لا أول المقاطع (قد تكون جلسة واحدة
 * متشابهة). أزواج العيّنة ≤ ~51 ألفاً مهما كبرت
 * المكتبة، ودرجات كل طرف تُخفَّض بانتظام إلى السقف
 * عبر كامل القائمة لا أولها. كلفة خطية وحيدة: مفتاح
 * اسم كل بصمة مرة واحدة للتجميع الطبقي.
 */
private fun calibrationPairScoresSampled(
    usable: List<TrackVoiceprint>,
    nameKeyOf: (String) -> String,
    channelKeyOf: (String) -> String,
    maxPairsPerSide: Int,
    typeOfKey: (String) -> MediaType?
): Pair<List<Float>, List<Float>> {
    val byName = LinkedHashMap<String, MutableList<Int>>()
    for ((index, print) in usable.withIndex()) {
        val name = nameKeyOf(print.trackKey)
        if (name.isNotBlank()) {
            byName.getOrPut(name) { mutableListOf() }.add(index)
        }
    }
    if (byName.isEmpty()) return emptyList<Float>() to emptyList()

    // الأسماء الأكبر أولاً (حتمي: الحجم ثم الاسم)،
    // وداخل كل اسم ترتيب انتشار حتمي.
    val groups = byName.entries
        .sortedWith(
            compareByDescending<Map.Entry<String, MutableList<Int>>> {
                it.value.size
            }.thenBy { it.key }
        )
        .map { (name, indices) ->
            name to indices.sortedBy { spreadKey(it) }
        }
    val sampleIndices = mutableListOf<Int>()
    val sampleNames = mutableListOf<String>()
    val pointers = IntArray(groups.size)
    while (sampleIndices.size < CALIBRATION_SAMPLE_ITEMS) {
        var progressed = false
        for (g in groups.indices) {
            if (sampleIndices.size >= CALIBRATION_SAMPLE_ITEMS) break
            val (name, indices) = groups[g]
            if (pointers[g] < indices.size) {
                sampleIndices.add(indices[pointers[g]++])
                sampleNames.add(name)
                progressed = true
            }
        }
        if (!progressed) break
    }

    val sample = sampleIndices.map { usable[it] }
    val channels = sample.map { channelKeyOf(it.trackKey) }
    val types = sample.map { typeOfKey(it.trackKey) }
    val sameAll = mutableListOf<Float>()
    val differentAll = mutableListOf<Float>()
    for (i in sample.indices) {
        for (j in i + 1 until sample.size) {
            val typeA = types[i]
            val typeB = types[j]
            if (typeA != null && typeB != null && typeA != typeB) continue
            val isSame = sampleNames[i] == sampleNames[j] &&
                channels[i].isNotBlank() && channels[i] == channels[j]
            val isDifferent = sampleNames[i] != sampleNames[j]
            when {
                isSame -> sameAll.add(
                    cosineSimilarity(
                        sample[i].embedding!!, sample[j].embedding!!
                    )
                )
                isDifferent -> differentAll.add(
                    cosineSimilarity(
                        sample[i].embedding!!, sample[j].embedding!!
                    )
                )
            }
        }
    }
    // تخفيض منتظم عبر كامل القائمة حتى السقف، لا أول
    // الدرجات — أولها قد يكون لمتحدث واحد.
    fun capEvenly(scores: List<Float>): List<Float> =
        if (scores.size <= maxPairsPerSide) {
            scores
        } else {
            List(maxPairsPerSide) { k ->
                scores[(k.toLong() * scores.size / maxPairsPerSide).toInt()]
            }
        }
    return capEvenly(sameAll) to capEvenly(differentAll)
}

// ---------------------------------------------------------------------
// تجميع البدء البارد (متوسط الربط الهرمي)
// ---------------------------------------------------------------------

/**
 * تجميع بصمات المكتبة لاقتراح ألبومات البدء البارد.
 * حتى [EXACT_CLUSTER_LIMIT] بصمة: تجميع هرمي دقيق
 * بمتوسط الربط كما كان حرفياً. فوقها: تجميع تدريجي
 * بمراكز عناقيد بسقف [MAX_INCREMENTAL_CLUSTERS] مركزاً
 * (انظر [clusterVoiceprintsIncremental]) — لا مصفوفة
 * n×n ولا كل الأزواج، فالزمن خطي والذاكرة محدودة
 * مهما كبرت المكتبة. يعيد عناقيد بمفاتيح مقاطع،
 * الأكبر أولاً، وكل بصمة صالحة في عنقود واحد بالضبط
 * (الشواذ عناقيد مفردة كما في المسار الدقيق).
 */
fun clusterVoiceprints(
    voiceprints: List<TrackVoiceprint>,
    linkageThreshold: Float = VOICE_CLUSTER_LINKAGE
): List<List<String>> {
    // الجولة 30: بصمة تالفة (قيم غير منتهية/صفرية)
    // لا تدخل التجميع — في المسار التدريجي كانت
    // تحجز مركزاً من سقف المراكز بمركز NaN لا يطابق
    // أحداً وتزاحم متحدثاً حقيقياً في مكتبة كبيرة.
    // الجولة 32: مفتاح مكرر لا يضخّم عنقوداً حتى
    // يبلغ حد ألبوم من مقطع واحد منسوخ.
    val usable = voiceprints.distinctBy { it.trackKey }
        .filter { print ->
            val embedding = print.embedding
            embedding != null && embedding.all { it.isFinite() } &&
                embedding.any { it != 0f }
        }
    return if (usable.size <= EXACT_CLUSTER_LIMIT) {
        clusterVoiceprintsExact(usable, linkageThreshold)
    } else {
        clusterVoiceprintsIncremental(usable, linkageThreshold)
    }
}

/**
 * تجميع هرمي بمتوسط الربط (average-linkage): يُدمج
 * أقرب عنقودين ما دام متوسط تشابه أزواجهما ≥
 * [linkageThreshold]. التحديث بصيغة Lance-Williams
 * الدقيقة لمتوسط الربط، وأقرب شريك لكل عنقود يُحفَظ
 * ويُحدَّث عند الدمج. مصفوفته n×n مقيدة بسقف
 * [EXACT_CLUSTER_LIMIT] عند الاستدعاء — لا تُستدعى
 * لمكتبة كبيرة أبداً.
 */
private fun clusterVoiceprintsExact(
    usable: List<TrackVoiceprint>,
    linkageThreshold: Float
): List<List<String>> {
    val n = usable.size
    if (n == 0) return emptyList()
    if (n == 1) return listOf(listOf(usable[0].trackKey))

    // مصفوفة تشابه/ربط بين العناقيد الحية بمؤشراتها
    // الأصلية؛ العنقود المدموج يُعطَّل بـ alive=false.
    val linkage = Array(n) { FloatArray(n) }
    for (i in 0 until n) {
        for (j in i + 1 until n) {
            val sim = cosineSimilarity(
                usable[i].embedding!!, usable[j].embedding!!
            )
            linkage[i][j] = sim
            linkage[j][i] = sim
        }
    }
    val members = Array(n) { mutableListOf(it) }
    val alive = BooleanArray(n) { true }
    var aliveCount = n

    // أقرب شريك لكل عنقود حي وقيمة ربطه.
    val bestPartner = IntArray(n) { -1 }
    val bestValue = FloatArray(n) { Float.NEGATIVE_INFINITY }
    fun recomputeBest(cluster: Int) {
        var partner = -1
        var value = Float.NEGATIVE_INFINITY
        for (other in 0 until n) {
            if (other == cluster || !alive[other]) continue
            val v = linkage[cluster][other]
            if (v > value) {
                value = v
                partner = other
            }
        }
        bestPartner[cluster] = partner
        bestValue[cluster] = value
    }
    for (i in 0 until n) recomputeBest(i)

    while (aliveCount > 1) {
        // أفضل زوج حي: أكبر قيمة ربط بين أفضل شركاء.
        var mergeA = -1
        var mergeValue = Float.NEGATIVE_INFINITY
        for (i in 0 until n) {
            if (alive[i] && bestValue[i] > mergeValue) {
                mergeValue = bestValue[i]
                mergeA = i
            }
        }
        if (mergeA < 0 || mergeValue < linkageThreshold) break
        val mergeB = bestPartner[mergeA]
        if (mergeB < 0 || !alive[mergeB]) {
            recomputeBest(mergeA)
            continue
        }
        // دمج B في A: ربط A الجديد بكل حي C متوسطٌ موزون
        // بحجمي العنقودين (Lance-Williams لمتوسط الربط).
        val sizeA = members[mergeA].size
        val sizeB = members[mergeB].size
        for (c in 0 until n) {
            if (c == mergeA || c == mergeB || !alive[c]) continue
            val updated = (sizeA * linkage[mergeA][c] +
                sizeB * linkage[mergeB][c]) / (sizeA + sizeB)
            linkage[mergeA][c] = updated
            linkage[c][mergeA] = updated
        }
        members[mergeA].addAll(members[mergeB])
        members[mergeB].clear()
        alive[mergeB] = false
        aliveCount--
        recomputeBest(mergeA)
        // من كان شريكه الأفضل A أو B قد تغيّر ربطه.
        for (c in 0 until n) {
            if (!alive[c] || c == mergeA) continue
            if (bestPartner[c] == mergeA || bestPartner[c] == mergeB) {
                recomputeBest(c)
            } else if (linkage[c][mergeA] > bestValue[c]) {
                bestPartner[c] = mergeA
                bestValue[c] = linkage[c][mergeA]
            }
        }
    }

    return (0 until n)
        .filter { alive[it] }
        .map { cluster -> members[cluster].map { usable[it].trackKey } }
        .sortedByDescending { it.size }
}

/** عنقود تدريجي: أعضاء ومجموع متجهات ومركز مُطبَّع. */
private class IncrementalCluster(seedIndex: Int, seed: FloatArray) {
    var members: MutableList<Int> = mutableListOf(seedIndex)
    var sum: FloatArray = seed.copyOf()
    val centroid: FloatArray = seed.copyOf()

    // إعادة إسناد: أعضاء/مجموع المرور الثاني بينما
    // المركز مجمَّد للمقارنة حتى لا ينحرف أثناء المرور.
    var nextMembers: MutableList<Int> = mutableListOf()
    var nextSum: FloatArray = FloatArray(seed.size)

    fun add(index: Int, normalized: FloatArray) {
        members.add(index)
        for (i in sum.indices) sum[i] += normalized[i]
        refreshCentroid()
    }

    fun refreshCentroid() {
        var norm = 0.0
        for (v in sum) norm += v.toDouble() * v
        val scale = if (norm > 0.0) (1.0 / sqrt(norm)).toFloat() else 0f
        for (i in centroid.indices) centroid[i] = sum[i] * scale
    }
}

/** ضرب نقطي لمتجهين مُطبَّعين = جيب تمام؛ أبعاد مختلفة = 0. */
private fun dotNormalized(a: FloatArray, b: FloatArray): Float {
    if (a.size != b.size) return 0f
    var dot = 0f
    for (i in a.indices) dot += a[i] * b[i]
    return dot
}

/**
 * دمج العناقيد التي تقارب مراكزها ≥ العتبة، الأقرب
 * أولاً: بذرتان لشخص واحد (مقطع شاذ بدأ عنقوداً ثم
 * نما) تلتقيان هنا بدل بقائهما ألبومين. عدد العناقيد
 * ≤ [MAX_INCREMENTAL_CLUSTERS] فأزواج المراكز ≤ ~8
 * آلاف لكل دمج — محدود مهما كبرت المكتبة.
 */
private fun mergeCloseClusters(
    clusters: MutableList<IncrementalCluster>,
    linkageThreshold: Float
) {
    while (clusters.size > 1) {
        var bestI = -1
        var bestJ = -1
        var bestValue = Float.NEGATIVE_INFINITY
        for (i in clusters.indices) {
            for (j in i + 1 until clusters.size) {
                val value = dotNormalized(
                    clusters[i].centroid, clusters[j].centroid
                )
                if (value > bestValue) {
                    bestValue = value
                    bestI = i
                    bestJ = j
                }
            }
        }
        if (bestI < 0 || bestValue < linkageThreshold) break
        val into = clusters[bestI]
        val from = clusters.removeAt(bestJ)
        into.members.addAll(from.members)
        if (into.sum.size == from.sum.size) {
            for (i in into.sum.indices) into.sum[i] += from.sum[i]
        }
        into.refreshCentroid()
    }
}

/**
 * تجميع مكتبة كبيرة تدريجياً بمراكز العناقيد — بديل
 * محدود الكلفة عن مصفوفة n×n وكل الأزواج:
 *
 * 1. مرور قائد (leader) بترتيب انتشار حتمي يبعثر
 *    كتل الشخص الواحد المتجاورة، فتُبذَر العناقيد من
 *    كل المكتبة لا أولها: كل مقطع يقارَن بمراكز
 *    العناقيد الحية فقط (≤ [MAX_INCREMENTAL_CLUSTERS]
 *    مقارنة) وينضم لأقربها إن بلغ العتبة، وإلا بذرة
 *    عنقود جديد. عند امتلاء سقف المراكز يُخلَى أصغر
 *    عنقود إن كان مفرداً/زوجاً (ضجيج لم ينمُ) لأعضاء
 *    «خارج» ينتظرون مرور الإسناد، فلا تحجب الشواذ
 *    بذرة متحدث حقيقي؛ وإن كانت كل العناقيد ≥3 فالمقطع
 *    غير المطابق «خارج» — عناقيد راسخة لا تُهدَم.
 * 2. دمج مراكز متقاربة ([mergeCloseClusters]).
 * 3. مرور إعادة إسناد لكل المقاطع (ومنها «الخارج»)
 *    لأقرب مركز مجمَّد بلغ العتبة: يصلح إسناداً مبكراً
 *    قبل نضج المركز ويستعيد مقاطع أُخلي عنقودها أو
 *    وصلت قبل بذرة شخصها. ما لم يبلغ العتبة يبقى
 *    مفرداً «غير مصنّف» — لا إسناد قسري، كالمسار
 *    الدقيق.
 * 4. دمج أخير بعد انحراف المراكز بإعادة الإسناد.
 *
 * الكلفة: ≤ 2×[MAX_INCREMENTAL_CLUSTERS] ضرباً نقطياً
 * لكل مقطع + دمج مراكز محدود — خطية في حجم المكتبة،
 * والذاكرة مراكز بسقفها لا مصفوفة. التقريب المعلن:
 * ربط بالمركز بدل متوسط ربط كل الأزواج؛ تشابه مقطع
 * بمركز شخصه أعلى عادة من متوسط أزواجه فالعتبة نفسها
 * ألين قليلاً هنا، ويعوّضه إسناد الأقرب فقط ودمج
 * المراكز المتقاربة. المكتبات الصغيرة لا تمر هنا
 * أصلاً فتبقى نتائجها الدقيقة كما هي.
 */
private fun clusterVoiceprintsIncremental(
    usable: List<TrackVoiceprint>,
    linkageThreshold: Float
): List<List<String>> {
    val clusters = mutableListOf<IncrementalCluster>()

    fun bestCluster(normalized: FloatArray): Pair<Int, Float> {
        var best = -1
        var bestValue = Float.NEGATIVE_INFINITY
        for ((index, cluster) in clusters.withIndex()) {
            val value = dotNormalized(normalized, cluster.centroid)
            if (value > bestValue) {
                bestValue = value
                best = index
            }
        }
        return best to bestValue
    }

    // المرور الأول: قائد بترتيب انتشار حتمي.
    val order = usable.indices.sortedBy { spreadKey(it) }
    for (index in order) {
        val normalized = l2Normalize(usable[index].embedding!!)
        val (best, bestValue) = bestCluster(normalized)
        when {
            best >= 0 && bestValue >= linkageThreshold ->
                clusters[best].add(index, normalized)
            clusters.size < MAX_INCREMENTAL_CLUSTERS ->
                clusters.add(IncrementalCluster(index, normalized))
            else -> {
                val smallest = clusters.minByOrNull { it.members.size }
                if (smallest != null && smallest.members.size <= 2) {
                    // أعضاء المُخلى لا يضيعون: مرور إعادة
                    // الإسناد يمر على كل المقاطع فيستعيدهم
                    // إن قربوا من مركز راسخ.
                    clusters.remove(smallest)
                    clusters.add(IncrementalCluster(index, normalized))
                }
                // وإلا يبقى المقطع لمرور إعادة الإسناد:
                // قد يقرب من مركز ينضج لاحقاً.
            }
        }
    }

    mergeCloseClusters(clusters, linkageThreshold)

    // المرور الثاني: إعادة إسناد لأقرب مركز مجمَّد،
    // لكل المقاطع ومنها من أُخلي عنقوده أو لم يطابق.
    for (cluster in clusters) {
        cluster.nextMembers = mutableListOf()
        cluster.nextSum = FloatArray(cluster.sum.size)
    }
    val unassigned = mutableListOf<Int>()
    for (index in usable.indices) {
        val normalized = l2Normalize(usable[index].embedding!!)
        val (best, bestValue) = bestCluster(normalized)
        if (best >= 0 && bestValue >= linkageThreshold &&
            normalized.size == clusters[best].nextSum.size
        ) {
            val cluster = clusters[best]
            cluster.nextMembers.add(index)
            for (i in cluster.nextSum.indices) {
                cluster.nextSum[i] += normalized[i]
            }
        } else {
            unassigned.add(index)
        }
    }
    clusters.removeAll { it.nextMembers.isEmpty() }
    for (cluster in clusters) {
        cluster.members = cluster.nextMembers
        cluster.sum = cluster.nextSum
        cluster.refreshCentroid()
    }

    mergeCloseClusters(clusters, linkageThreshold)

    val result = clusters.map { cluster ->
        cluster.members.map { usable[it].trackKey }
    } + unassigned.map { listOf(usable[it].trackKey) }
    return result.sortedByDescending { it.size }
}

/**
 * اقتراح ألبومات البدء البارد: أكبر ≤[MAX_AUTO_ALBUMS]
 * عناقيد بحجم ≥[MIN_ALBUM_CLUSTER_SIZE]؛ الباقي يبقى
 * «غير مصنّف». الاسم المقترح من إشارة النص الغالبة
 * (اسم ثم قناة) على مقاطع العنقود — علي يسمّي مرة
 * واحدة ويصحّح. معرّفات حتمية `album_<n>` بترتيب
 * الحجم، فإعادة الاقتراح قبل أي قرار تعطي النتيجة
 * نفسها.
 */
fun proposeSpeakerAlbums(
    clusters: List<List<String>>,
    dominantNameOf: (List<String>) -> String,
    maxAlbums: Int = MAX_AUTO_ALBUMS,
    minClusterSize: Int = MIN_ALBUM_CLUSTER_SIZE,
    mediaType: MediaType? = null,
    idPrefix: String = "album"
): List<SpeakerAlbumDef> =
    clusters
        .map { it.distinct() }
        .filter { it.size >= minClusterSize }
        .take(maxAlbums)
        .mapIndexed { index, members ->
            SpeakerAlbumDef(
                id = "${idPrefix}_${index + 1}",
                suggestedName = dominantNameOf(members),
                // الجولة 23: بذور منتشرة عبر العنقود كله
                // لا أول خمسين (قد تكون جلسة واحدة).
                seedTrackKeys = spreadTake(members, MAX_ALBUM_EXEMPLARS),
                mediaType = mediaType
            )
        }

/**
 * اسم مقترح لألبوم بدء بارد من أسماء/قنوات أعضائه
 * (الجولة 32، درز نقي): الغالب وحده بمفتاح إشارته
 * — كان أنظف صيغة إملائياً يغلب ولو لأقلية، واسم
 * عام («الشيخ»/«محاضرات») أو قناة عامة («حالات
 * واتساب») تُقترح اسماً للألبوم فتسمّيه بغير
 * صاحبه. تعادل غالبين = لا اقتراح بعملة ترتيب،
 * والقناة لا تُقترح إلا بغياب اسم غالب وحيد.
 * الصيغة المعروضة أنظف صيغ الغالب الموجودة فعلاً.
 */
fun dominantSuggestedName(
    names: List<String>,
    channels: List<String>
): String {
    fun winner(
        values: List<String>,
        keyOf: (String) -> String
    ): String {
        val byKey = values
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .groupBy { keyOf(it) }
            .filterKeys { it.isNotBlank() }
        val best = byKey.values.maxOfOrNull { it.size }
            ?: return ""
        val winners = byKey.values.filter { it.size == best }
        return if (winners.size == 1) {
            cleanestDisplayName(winners.single())
        } else {
            ""
        }
    }
    return winner(names) { personNameKey(it) }
        .ifBlank { winner(channels) { personChannelKey(it) } }
}

/**
 * الجولة 14 — اقتراح ألبومات منفصلة لكل نوع: تجميع
 * بصمات الصوت وحده وتجميع بصمات الفيديو وحده، فلا
 * عنقود يخلط النوعين ولا ألبوم يجمعهما. [typeOfKey]
 * نوع المقطع بمفتاحه (null = غير معروف فيُستبعَد من
 * التجميع). سقف العشرة لكل نوع على حدة.
 *
 * الجولة 21: [typesOfKey] أنواع المفتاح كلها — مفتاح
 * بنسختي صوت وفيديو يدخل تجميع النوعين معاً (بصمته
 * واحدة لأنه ملف واحد) فلا يختفي من اقتراح ألبوم
 * نوعه الثاني لأن خريطة نوع واحد غطّته بالأول.
 */
fun proposeSpeakerAlbumsByType(
    voiceprints: List<TrackVoiceprint>,
    typeOfKey: (String) -> MediaType? = { null },
    dominantNameOf: (List<String>) -> String,
    maxAlbumsPerType: Int = MAX_AUTO_ALBUMS,
    typesOfKey: ((String) -> Set<MediaType>)? = null,
    // الجولة 23: اسم مقترح من نسخ نوع الألبوم نفسه —
    // مفتاح بنسختين ووسوم متباعدة بينهما كان يسمّي
    // ألبوم الصوت من نسخة الفيديو التي غطّت الخريطة.
    dominantNameOfType: ((List<String>, MediaType) -> String)? = null,
    // الجولة 28 (حزمة A): يُستدعى بعد تجميع كل نوع
    // (صوت ثم فيديو) — تجميع الأشخاص مهمة خلفية
    // كانت بلا أي إبلاغ فيبقى إشعارها غير محدد من
    // البدء للانتهاء؛ مرحلتان صادقتان بالنوعين.
    onTypeClustered: (MediaType) -> Unit = {}
): List<SpeakerAlbumDef> =
    listOf(MediaType.AUDIO, MediaType.VIDEO).flatMap { type ->
        val ofType = voiceprints.filter { print ->
            // الجولة 24: بصمة منخفضة الجودة (نوافذ
            // مختلفة الأصوات) لا تبذر عنقوداً ولا
            // تُلوّث مركزه؛ تبقى «غير مصنّف» تُقترح
            // لاحقاً إن اقتربت من ألبوم راسخ.
            // الجولة 30: جودة NaN كانت تمرّ لأن
            // مقارنتها بـ«أصغر من» كاذبة دائماً —
            // الصيغة المنفية تستبعدها كما تستبعد
            // المنخفضة.
            if (print.embedding == null ||
                !(print.quality >= VOICE_SEED_MIN_QUALITY)
            ) {
                return@filter false
            }
            val types = typesOfKey?.invoke(print.trackKey)
                ?: setOfNotNull(typeOfKey(print.trackKey))
            type in types
        }
        val proposed = if (ofType.size < MIN_ALBUM_CLUSTER_SIZE) {
            emptyList()
        } else {
            proposeSpeakerAlbums(
                clusters = clusterVoiceprints(ofType),
                dominantNameOf = { members ->
                    dominantNameOfType?.invoke(members, type)
                        ?: dominantNameOf(members)
                },
                maxAlbums = maxAlbumsPerType,
                mediaType = type,
                idPrefix = if (type == MediaType.AUDIO) {
                    "album_audio"
                } else {
                    "album_video"
                }
            )
        }
        onTypeClustered(type)
        proposed
    }

// ---------------------------------------------------------------------
// الإسناد بثلاث مناطق
// ---------------------------------------------------------------------

/** سبب وجود مقطع في ألبومه أو بقائه غير مصنّف. */
enum class AlbumAssignReason {
    /** نقله/قبِله المستخدم بضغطة — لا يتحرك تلقائياً. */
    CONFIRMED,

    /** بصوته: درجة فوق العتبة وهامش كافٍ عن الثاني. */
    VOICE,

    /** بلا بصمة قابلة للفك لكن اسمه يطابق الألبوم. */
    BY_NAME,

    /** قيمة قديمة محفوظة للتوافق؛ لا تُنتَج بعد 2026-12-26. */
    SUGGESTED,

    /** «غير مصنّف» صامت: لا إشارة كافية أو فشل فك. */
    UNCLASSIFIED
}

data class AlbumTrackAssignment(
    val track: MediaItemData,
    /** ألبوم المقطع؛ null = غير مصنّف. */
    val albumId: String?,
    val reason: AlbumAssignReason,
    /** درجة الصوت لألبومه/للمقترح؛ 0 بلا بصمة. */
    val score: Float = 0f,
    /** هامشه عن ثاني ألبوم عند الإسناد الصوتي. */
    val margin: Float = 0f,
    /** ألبوم الاقتراح عند [AlbumAssignReason.SUGGESTED]. */
    val suggestedAlbumId: String? = null,
    /** سبب صادق إضافي (فشل فك/لم يُمسح بعد…). */
    val note: String? = null
) {
    /** سطر السبب الصادق على البطاقة. */
    fun reasonLabel(albumName: String): String = when (reason) {
        AlbumAssignReason.CONFIRMED -> "بنقلك"
        AlbumAssignReason.VOICE -> "بصوت قريب من «$albumName»"
        AlbumAssignReason.BY_NAME -> "بالاسم — تعذّر فكّ صوته"
        AlbumAssignReason.SUGGESTED -> "غير مصنّف"
        AlbumAssignReason.UNCLASSIFIED -> note ?: "غير مصنّف"
    }
}

/** ألبوم معروض بمقاطعه المسندة وعدد المؤكد منها. */
data class SpeakerAlbumView(
    val def: SpeakerAlbumDef,
    val assignments: List<AlbumTrackAssignment>,
    /** نوع الألبوم الفعلي (مصرَّح أو مستنتج للألبوم القديم). */
    val mediaType: MediaType = MediaType.AUDIO
) {
    // الجولة 18 (حزمة B): قائمة المقاطع وإحصاءات
    // البطاقة مخزّنة كسولاً مرة واحدة لكل ألبوم — كانت
    // tracks تُبنى من جديد (آلاف المراجع) عند كل وصول،
    // والعدّادات تمسح الإسنادات عند كل إعادة تركيب.
    val tracks: List<MediaItemData> by lazy {
        assignments.map { it.track }
    }
    val confirmedCount: Int by lazy {
        assignments.count { it.reason == AlbumAssignReason.CONFIRMED }
    }
    val audioCount: Int by lazy {
        assignments.count { it.track.mediaType == MediaType.AUDIO }
    }
    val videoCount: Int by lazy {
        assignments.count { it.track.mediaType == MediaType.VIDEO }
    }
    val totalDurationMs: Long by lazy {
        assignments.sumOf { it.track.durationMs }
    }
    val coverTrack: MediaItemData? by lazy {
        tracks.firstOrNull { it.artworkUri.isNotBlank() }
            ?: tracks.firstOrNull()
    }
}

/** أرقام قياس قبل/بعد (§8): تغطية وعدد غير المصنّف. */
data class SpeakerDiagnostics(
    val totalTracks: Int,
    val voiceprintedTracks: Int,
    val failedTracks: Int,
    val notScannedTracks: Int,
    val classifiedTracks: Int,
    val unclassifiedTracks: Int,
    val suggestedTracks: Int,
    val albumCount: Int,
    val thresholdsCalibrated: Boolean
) {
    val coveragePercent: Int
        get() = if (totalTracks == 0) 0
        else classifiedTracks * 100 / totalTracks
}

/**
 * اقتراح دمج ألبومين من النوع نفسه (الجولة 23):
 * الأصغر [fromAlbumId] في الأكبر [intoAlbumId]،
 * لتشابه صوتي مركزي و/أو اسم واحد — قبول/رفض
 * بضغطة، والرفض يُحفَظ فلا يتكرر.
 */
data class SpeakerAlbumMergeSuggestion(
    val fromAlbumId: String,
    val intoAlbumId: String,
    val fromName: String,
    val intoName: String,
    /** تشابه مركزي الألبومين 0..1 (0 بلا مركز). */
    val similarity: Float,
    val reason: String
)

data class SpeakerAlbumsResult(
    val albums: List<SpeakerAlbumView>,
    val unclassified: List<AlbumTrackAssignment>,
    val diagnostics: SpeakerDiagnostics,
    val thresholds: VoiceThresholds,
    /** اقتراحات دمج ألبومات النوع المعروض (الجولة 23). */
    val mergeSuggestions: List<SpeakerAlbumMergeSuggestion> = emptyList()
) {
    /** اقتراحات قبول/رفض (منطقة الشك) من غير المصنّف. */
    val suggestions: List<AlbumTrackAssignment>
        get() = unclassified.filter {
            it.reason == AlbumAssignReason.SUGGESTED
        }
}

/** ملف ألبوم حسابي: مركز وأمثلة ومفاتيح نص غالبة. */
private class AlbumProfile(
    val def: SpeakerAlbumDef,
    val centroid: FloatArray?,
    val exemplars: List<FloatArray>,
    /** مفاتيح أمثلة الملف بترتيب [exemplars] نفسه. */
    val exemplarKeys: List<String>,
    /** مجموع أمثلة الملف المطبَّعة — مركز بلا ذات. */
    val exemplarSum: FloatArray?,
    /**
     * مفاتيح اسم الألبوم: اسمه المعروض واسم أعضائه
     * الغالب معاً (الجولة 24) — تسمية علي «أبو
     * معاذ» لألبوم مقاطعه موسومة «سمير مصطفى» كانت
     * تلغي مكافأة الاسم وإسناد «بالاسم» عن مقاطعه
     * كلها لأن مفتاحاً واحداً كان يُختار.
     */
    val nameKeys: Set<String>,
    val channelKey: String,
    /** نوع الألبوم الفعلي — لا يُسند إليه إلا مقطع من نوعه. */
    val mediaType: MediaType
) {
    /**
     * مركز الملف مستبعِداً أمثلة [excludedKeys]
     * (الجولة 24): مقطع بذرة يُقاس على ألبومه بلا
     * ذاته — بذرة غريبة في عنقود صغير (3 بذور)
     * كانت درجتها بذاتها ≥0.45 في 67.8% من محاكاة
     * بذرة دخيلة فتُقترح/تُسند صامتاً لألبوم لا
     * تمتّ له، وبلا ذاتها 0%. ومركزا ألبومين
     * يتشاركان بذرة يُقاسان لاقتراح الدمج بلا
     * المشترك فلا يصنع التشابهَ مقطعٌ واحد.
     * لا أمثلة باقية = null (لا دليل صوتي).
     */
    fun centroidExcluding(excludedKeys: Set<String>): FloatArray? {
        val sum = exemplarSum ?: return null
        if (excludedKeys.isEmpty()) return centroid
        val rest = sum.copyOf()
        var remaining = exemplars.size
        for ((index, key) in exemplarKeys.withIndex()) {
            if (key in excludedKeys) {
                val exemplar = exemplars[index]
                if (exemplar.size == rest.size) {
                    for (i in rest.indices) rest[i] -= exemplar[i]
                }
                remaining--
            }
        }
        if (remaining <= 0) return null
        val normalized = l2Normalize(rest)
        return if (normalized.any { it != 0f }) normalized else null
    }
}

/**
 * نوع ألبوم فعلي: المصرَّح به، وإلا أغلبية أنواع
 * بذوره/مؤكداته الموجودة في المكتبة (ألبوم قديم مختلط
 * قبل فصل الجولة 14)، وإلا صوت.
 */
fun effectiveAlbumMediaType(
    def: SpeakerAlbumDef,
    memberItems: List<MediaItemData>
): MediaType {
    def.mediaType?.let { return it }
    val videos = memberItems.count { it.mediaType == MediaType.VIDEO }
    val audios = memberItems.size - videos
    return if (videos > audios) MediaType.VIDEO else MediaType.AUDIO
}

/**
 * إسناد مكتبة كاملة إلى ألبومات الصوت بثلاث مناطق:
 * تلقائي (درجة ≥ عتبة وهامش ≥ [VOICE_ASSIGN_MARGIN] عن
 * الثاني)، اقتراح قبول/رفض (قريب أو هامش ضيق)، و«غير
 * مصنّف» صامت دون ذلك — لا إسناد قسري لأقرب ألبوم عند
 * الشك، هذا قلب القرار. المؤكد يدوياً ثابت، و
 * cannot-link يُستبعَد من التلقائي والاقتراح معاً،
 * والنص كاسر تعادل صغير لا يُسند وحده إلا لمقطع تعذّر
 * فكّ صوته («بالاسم» بصدق). ملف كل ألبوم من بذوره
 * ومؤكداته فقط — المسند تلقائياً لا ينضم للملف فلا
 * انجراف ذاتي.
 */
fun assignSpeakerAlbums(
    items: List<MediaItemData>,
    voiceprints: Map<String, TrackVoiceprint>,
    state: SpeakerAlbumState,
    thresholds: VoiceThresholds = VoiceThresholds(),
    mediaType: MediaType? = null
): SpeakerAlbumsResult {
    // الجولة 14 (ملاحظة علي): الفصل بالنوع صارم —
    // عند طلب نوع بعينه تُصفّى المقاطع والألبومات له،
    // وبلا طلب يبقى الإسناد ضمن النوع نفسه لكل مقطع
    // فلا ألبوم يخلط صوتاً وفيديو أبداً.
    // الجولة 32: مقطع مكرر بالمفتاح والنوع لا
    // يتضاعف في الإسناد والتشخيص؛ نسختا النوعين
    // تبقيان منفصلتين.
    val scopedItems = (if (mediaType == null) {
        items
    } else {
        items.filter { it.mediaType == mediaType }
    }).distinctBy { personTrackKey(it) to it.mediaType }
    // الجولة 19: المفتاح نفسه قد يوجد نسختين بنوعين
    // (ملف واحد في قائمتي الصوت والفيديو) — عضوية
    // الألبوم تختار نسخة نوع الألبوم لا آخر نسخة في
    // القائمة، فلا يفقد ألبوم الصوت بذرته لأن نسخة
    // الفيديو غطّتها في خريطة بمفتاح واحد.
    val itemsByKey = items.groupBy { personTrackKey(it) }

    fun nameKeyOf(item: MediaItemData): String {
        val (rawName, _) = resolveArtistName(item)
        // الجولة 32: لقب/عام وحده لا مكافأة اسم ولا
        // إسناد «بالاسم» ولا اسم ألبوم غالب.
        return personNameKey(rawName)
    }

    // الجولة 29 (حزمة D): قناة عامة («حالات واتساب»)
    // لا مكافأة قناة ولا قناة ألبوم غالبة — وسم
    // تطبيق يجمع غرباء، لا قناة شخص.
    fun channelKeyOf(item: MediaItemData): String =
        personChannelKey(item.sourceChannel)

    fun dominantKey(keys: List<String>): String {
        // الجولة 32: تعادل الغالب لا يُحسم بترتيب
        // البذور — اسم/قناة متعادلان في ملف ألبوم
        // مختلط كانا يمنحان مكافأة وإسناد «بالاسم»
        // لطرف بعملة ترتيب. لا غالب وحيد = لا إشارة.
        val counts = keys.filter { it.isNotBlank() }
            .groupingBy { it }.eachCount()
        val best = counts.values.maxOrNull() ?: return ""
        return counts.entries
            .filter { it.value == best }
            .singleOrNull()?.key ?: ""
    }

    val profiles = state.albums.mapNotNull { def ->
        // مؤكدات الألبوم بمفاتيح قرارها: المكتوب النوع
        // يمثّل نسخة نوعه وحدها، والقديم بلا نوع يمثّل
        // نسختيه حتى يتفرع عند تقسيم ألبومه (الجولة 21).
        val confirmedKeys = state.confirmed
            .filterValues { it == def.id }.keys
        val seedItems = def.seedTrackKeys.flatMap {
            itemsByKey[it].orEmpty()
        }
        val confirmedItems = confirmedKeys.flatMap { decision ->
            itemsByKey[decision.trackKey].orEmpty().filter { item ->
                decision.mediaType == null ||
                    item.mediaType == decision.mediaType
            }
        }
        // بذرة ومؤكد للمقطع نفسه لا يُحسبان مرتين في
        // أغلبية النوع ولا في اسم/قناة الملف الغالبة.
        val candidateItems = (seedItems + confirmedItems)
            .distinctBy { personTrackKey(it) to it.mediaType }
        val albumType = effectiveAlbumMediaType(def, candidateItems)
        if (mediaType != null && albumType != mediaType) {
            return@mapNotNull null
        }
        // بذور/مؤكدات النوع الآخر (ألبوم قديم مختلط، أو
        // تأكيد مكتوب لنوع آخر ونسخته المزدوجة موجودة)
        // لا تدخل ملف الألبوم ولا أمثلته.
        val memberItems = candidateItems.filter {
            it.mediaType == albumType
        }
        val sameTypeKeys = memberItems.map { personTrackKey(it) }.toSet()
        // الجولة 23 (عيب مؤكد): البذور أولاً بسقف 50
        // كانت تحجب أمثلة المستخدم المؤكدة كلها عن
        // ملف الألبوم متى بلغت البذور السقف — فنقله
        // بضغطة لا يعلّم التطبيق شيئاً. المؤكدات أولاً
        // (منتشرة إن كثرت)، والبذور تملأ الباقي منتشرة.
        // الجولة 31: مفتاح بلا بصمة صالحة (لم يُمسح/
        // فشل فكّه/تالفة القيم) لا يحجز خانة من
        // سقف الأمثلة الخمسين — خمسون بذرة فاشلة
        // كانت تزيح المثال السليم الوحيد فيبقى
        // الألبوم بلا مركز ولا إسناد صوتي أبداً.
        fun hasUsablePrint(key: String): Boolean {
            val vector = voiceprints[key]?.embedding ?: return false
            return vector.all { it.isFinite() } &&
                vector.any { it != 0f }
        }
        val confirmedExemplarKeys = confirmedKeys
            .filter {
                it.mediaType == null || it.mediaType == albumType
            }
            .map { it.trackKey }
            .distinct()
            .filter { it in sameTypeKeys && hasUsablePrint(it) }
        // الجولة 24: بذرة منخفضة الجودة لا تدخل
        // أمثلة الملف (بصمتها متوسط أصوات مختلفة
        // تُلوّث المركز)؛ المؤكدة بقرار المستخدم
        // تدخل مهما كانت جودتها.
        val seedExemplarKeys = def.seedTrackKeys
            .distinct()
            .filter { it in sameTypeKeys && it !in confirmedExemplarKeys }
            .filter { key ->
                val print = voiceprints[key]
                hasUsablePrint(key) &&
                    print != null &&
                    print.quality >= VOICE_SEED_MIN_QUALITY
            }
        val exemplarKeys = spreadTake(
            confirmedExemplarKeys, MAX_ALBUM_EXEMPLARS
        ) + spreadTake(
            seedExemplarKeys,
            MAX_ALBUM_EXEMPLARS -
                minOf(confirmedExemplarKeys.size, MAX_ALBUM_EXEMPLARS)
        )
        // مطبَّعة مرة واحدة هنا: درجة كل مقطع ضرب نقطي
        // وحده، بلا إعادة حساب معايير كل مثال لكل مقطع.
        // المفاتيح محاذية للأمثلة الباقية فعلاً حتى
        // يعمل استبعاد الذات بمفتاح المقطع نفسه.
        // الجولة 30: مثال تالف واحد (قيم غير منتهية)
        // كان يسمّم مركز الألبوم كله بـNaN فيختفي
        // الألبوم من الإسناد الصوتي رغم بذوره
        // السليمة — التالف يُستبعَد وحده.
        val exemplarPairs = exemplarKeys.mapNotNull { key ->
            voiceprints[key]?.embedding
                ?.takeIf { vector ->
                    vector.all { it.isFinite() } &&
                        vector.any { it != 0f }
                }
                ?.let { key to l2Normalize(it) }
        }
        val exemplars = exemplarPairs.map { it.second }
        val exemplarSum = exemplars.firstOrNull()?.let { first ->
            val sum = FloatArray(first.size)
            for (exemplar in exemplars) {
                if (exemplar.size == sum.size) {
                    for (i in sum.indices) sum[i] += exemplar[i]
                }
            }
            sum
        }
        AlbumProfile(
            def = def,
            centroid = embeddingCentroid(exemplars),
            exemplars = exemplars,
            exemplarKeys = exemplarPairs.map { it.first },
            exemplarSum = exemplarSum,
            nameKeys = setOfNotNull(
                def.displayName
                    .takeIf { it.isNotBlank() }
                    ?.let { personNameKey(it) }
                    ?.takeIf { it.isNotBlank() },
                dominantKey(memberItems.map { nameKeyOf(it) })
                    .takeIf { it.isNotBlank() }
            ),
            channelKey = dominantKey(memberItems.map { channelKeyOf(it) }),
            mediaType = albumType
        )
    }
    val profileById = profiles.associateBy { it.def.id }

    val perAlbum = profiles.associate { it.def.id to mutableListOf<AlbumTrackAssignment>() }
    val unclassified = mutableListOf<AlbumTrackAssignment>()
    var voiceprinted = 0
    var failed = 0
    var notScanned = 0

    for (item in scopedItems) {
        val trackKey = personTrackKey(item)
        val voiceprint = voiceprints[trackKey]
        when {
            voiceprint == null -> notScanned++
            voiceprint.embedding != null -> voiceprinted++
            else -> failed++
        }

        // تأكيد نسخة النوع نفسه أولاً ثم القديم بلا نوع؛
        // تأكيد يشير لألبوم نوع آخر لا يبقى (الألبوم
        // لنوعه فقط) والمقطع يُسند ضمن نوعه أدناه،
        // وتأكيد أخته المكتوب النوع لا يمسّه أبداً.
        val confirmedAlbumId = listOfNotNull(
            state.confirmed[AlbumDecisionKey(trackKey, item.mediaType)],
            state.confirmed[AlbumDecisionKey(trackKey)]
        ).firstOrNull { albumId ->
            profileById[albumId]?.mediaType == item.mediaType
        }
        if (confirmedAlbumId != null) {
            perAlbum.getValue(confirmedAlbumId).add(
                AlbumTrackAssignment(
                    track = item,
                    albumId = confirmedAlbumId,
                    reason = AlbumAssignReason.CONFIRMED
                )
            )
            continue
        }

        val embedding = voiceprint?.embedding
        if (embedding == null) {
            // بلا بصمة: الاسم وحده يُسند فقط إن تعذّر
            // الفك فعلاً (لا إن لم يُمسح بعد — المسح
            // قادم والصوت سيحكم)، ومطابقة وحيدة.
            val nameKey = nameKeyOf(item)
            val nameMatches = if (voiceprint != null && nameKey.isNotBlank()) {
                profiles.filter { profile ->
                    profile.mediaType == item.mediaType &&
                        nameKey in profile.nameKeys &&
                        !state.isCannotLinked(
                            trackKey, item.mediaType, profile.def.id
                        )
                }
            } else {
                emptyList()
            }
            val only = nameMatches.singleOrNull()
            if (only != null) {
                perAlbum.getValue(only.def.id).add(
                    AlbumTrackAssignment(
                        track = item,
                        albumId = only.def.id,
                        reason = AlbumAssignReason.BY_NAME,
                        note = voiceprint?.failureReason
                    )
                )
            } else {
                unclassified.add(
                    AlbumTrackAssignment(
                        track = item,
                        albumId = null,
                        reason = AlbumAssignReason.UNCLASSIFIED,
                        note = when {
                            voiceprint == null -> "لم يُمسح صوته بعد"
                            else -> voiceprint.failureReason
                                ?: "تعذّر استخراج بصمة صوته"
                        }
                    )
                )
            }
            continue
        }

        val itemNameKey = nameKeyOf(item)
        val itemChannelKey = channelKeyOf(item)
        // الجولة 23 (سرعة): بصمة المقطع مطبَّعة مرة،
        // ودرجة كل ألبوم ضرب نقطي مع مركزه وأمثلته
        // المطبَّعة سلفاً وأعلى 3 منها بمرور واحد —
        // لا جيب تمام بمعايير معادة ولا قائمة مفرزة
        // لكل مقطع×ألبوم. الدلالة نفس [albumVoiceScore].
        val normalized = l2Normalize(embedding)
        var bestProfile: AlbumProfile? = null
        var bestScore = 0f
        var bestVoiceScore = 0f
        var bestCentroidScore = 0f
        var secondScore = 0f
        var hasSecond = false
        for (profile in profiles) {
            if (profile.mediaType != item.mediaType ||
                profile.centroid == null ||
                state.isCannotLinked(trackKey, item.mediaType, profile.def.id)
            ) {
                continue
            }
            // الجولة 24: مقطع من أمثلة الملف نفسه
            // (بذرة/مؤكد لم يُحسم تأكيده هنا) يُقاس
            // بلا ذاته — ذاته في المركز وأعلى الأمثلة
            // كانت ترفع بذرة دخيلة في عنقود صغير فوق
            // عتبة السؤال/الإسناد صامتاً. لا مثال
            // باقياً بعده = لا دليل صوتي من هذا الألبوم.
            val selfIndex = profile.exemplarKeys.indexOf(trackKey)
            val centroid = if (selfIndex >= 0) {
                profile.centroidExcluding(setOf(trackKey))
            } else {
                profile.centroid
            } ?: continue
            val centroidScore = dotNormalized(normalized, centroid)
            val exemplarCount = profile.exemplars.size -
                if (selfIndex >= 0) 1 else 0
            var score = if (exemplarCount <= 0) {
                centroidScore
            } else {
                var top1 = Float.NEGATIVE_INFINITY
                var top2 = Float.NEGATIVE_INFINITY
                var top3 = Float.NEGATIVE_INFINITY
                for ((index, exemplar) in profile.exemplars.withIndex()) {
                    if (index == selfIndex) continue
                    val exemplarScore = dotNormalized(normalized, exemplar)
                    when {
                        exemplarScore > top1 -> {
                            top3 = top2
                            top2 = top1
                            top1 = exemplarScore
                        }
                        exemplarScore > top2 -> {
                            top3 = top2
                            top2 = exemplarScore
                        }
                        exemplarScore > top3 -> top3 = exemplarScore
                    }
                }
                val count = minOf(3, exemplarCount)
                var topSum = top1
                if (count >= 2) topSum += top2
                if (count >= 3) topSum += top3
                0.7f * centroidScore + 0.3f * (topSum / count)
            }
            // بصمة تالفة (قيم غير منتهية) درجتها NaN
            // كانت تحجز «الأفضل» فلا يتجاوزها ألبوم
            // سليم بعده؛ تُتخطى بصدق.
            if (!score.isFinite() || !centroidScore.isFinite()) continue
            var textBonus = 0f
            if (itemNameKey.isNotBlank() &&
                itemNameKey in profile.nameKeys
            ) {
                textBonus += VOICE_NAME_BONUS
            }
            if (itemChannelKey.isNotBlank() &&
                itemChannelKey == profile.channelKey
            ) {
                textBonus += VOICE_CHANNEL_BONUS
            }
            // سقف المكافأة: النص كاسر تعادل لا قاضٍ.
            val voiceScore = score
            score += minOf(textBonus, VOICE_TEXT_BONUS_CAP)
            if (bestProfile == null || score > bestScore) {
                if (bestProfile != null) {
                    secondScore = bestScore
                    hasSecond = true
                }
                bestProfile = profile
                bestScore = score
                bestVoiceScore = voiceScore
                bestCentroidScore = centroidScore
            } else if (!hasSecond || score > secondScore) {
                secondScore = score
                hasSecond = true
            }
        }

        val best = bestProfile
        if (best == null) {
            unclassified.add(
                AlbumTrackAssignment(
                    track = item,
                    albumId = null,
                    reason = AlbumAssignReason.UNCLASSIFIED,
                    note = "لا ألبوم بعد — امسح المكتبة لاقتراح الألبومات"
                )
            )
            continue
        }
        val margin = bestScore - if (hasSecond) secondScore else 0f
        val quality = voiceprint?.quality ?: 0f
        when {
            // بوابات ثقة عالية (أولوية علي): درجة وهامش
            // وجودة نوافذ وتشابه مركز، ودرجة صوت وحدها
            // قرب العتبة — لا إسناد ولا سؤال بتخمين.
            bestScore >= thresholds.auto &&
                bestVoiceScore >=
                    thresholds.auto - VOICE_TEXT_THRESHOLD_HELP &&
                margin >= VOICE_ASSIGN_MARGIN &&
                quality >= VOICE_AUTO_MIN_QUALITY &&
                bestCentroidScore >= VOICE_AUTO_MIN_CENTROID ->
                perAlbum.getValue(best.def.id).add(
                    AlbumTrackAssignment(
                        track = item,
                        albumId = best.def.id,
                        reason = AlbumAssignReason.VOICE,
                        score = bestScore,
                        margin = margin
                    )
                )
            // أمر علي 2026-12-26: «الشك بالصوت اجعله
            // تلقائي» — لا بطاقات تأكيد. منطقة الشك
            // القريبة تُسند تلقائياً فقط ببوابات الإسناد
            // الصارمة نفسها (هامش وجودة ومركز)، وما
            // دونها يبقى غير مصنّف بصمت ويُعاد فحصه
            // تلقائياً مع نمو ملفات الألبومات. الاقتراحات
            // المعلقة القديمة تُرحَّل بهذه القاعدة نفسها
            // عند إعادة الحساب، ورفض علي السابق
            // (cannot-link) يبقى مانعاً كما كان.
            bestScore >= thresholds.suggest &&
                bestVoiceScore >=
                    thresholds.suggest - VOICE_TEXT_THRESHOLD_HELP &&
                margin >= VOICE_ASSIGN_MARGIN &&
                quality >= VOICE_AUTO_MIN_QUALITY &&
                bestCentroidScore >= VOICE_AUTO_MIN_CENTROID ->
                perAlbum.getValue(best.def.id).add(
                    AlbumTrackAssignment(
                        track = item,
                        albumId = best.def.id,
                        reason = AlbumAssignReason.VOICE,
                        score = bestScore,
                        margin = margin
                    )
                )
            else ->
                unclassified.add(
                    AlbumTrackAssignment(
                        track = item,
                        albumId = null,
                        reason = AlbumAssignReason.UNCLASSIFIED,
                        score = bestScore,
                        margin = margin,
                        note = "غير مصنّف — يُفحص تلقائياً من جديد"
                    )
                )
        }
    }

    val albumViews = profiles.map { profile ->
        SpeakerAlbumView(
            def = profile.def,
            mediaType = profile.mediaType,
            assignments = perAlbum.getValue(profile.def.id)
                .sortedWith(
                    compareByDescending<AlbumTrackAssignment> {
                        it.reason == AlbumAssignReason.CONFIRMED
                    }.thenByDescending { it.score }
                )
        )
    }.sortedByDescending { it.assignments.size }

    // الجولة 23: اقتراحات دمج ألبومين من النوع نفسه
    // انقسم بهما شخص واحد — تشابه مركزي عالٍ، أو اسم
    // واحد مع تشابه معتدل. فصل النوعين صارم (لا اقتراح
    // عبرهما أبداً)، والرفض المحفوظ لا يتكرر، والأصغر
    // يُقترح في الأكبر. ثلاثة اقتراحات كحد أقصى حتى
    // لا تغرق الشاشة.
    val mergeSuggestions = mutableListOf<SpeakerAlbumMergeSuggestion>()
    for (a in profiles.indices) {
        for (b in a + 1 until profiles.size) {
            val first = profiles[a]
            val second = profiles[b]
            if (first.mediaType != second.mediaType) continue
            if (state.isAlbumMergeRejected(first.def.id, second.def.id)) {
                continue
            }
            // الجولة 24: بذرة مشتركة بين الألبومين
            // (يدوي/قديم) تصنع تشابه مركزيهما وحدها؛
            // يُقاسان بلا المشترك فلا سؤال دمج من
            // مقطع واحد، وإن لم يبقَ دليل فالتشابه 0.
            val sharedKeys = first.exemplarKeys
                .filter { it in second.exemplarKeys }.toSet()
            val firstCentroid = first.centroidExcluding(sharedKeys)
            val secondCentroid = second.centroidExcluding(sharedKeys)
            val similarity = if (firstCentroid != null &&
                secondCentroid != null
            ) {
                dotNormalized(firstCentroid, secondCentroid)
                    .takeIf { it.isFinite() } ?: 0f
            } else {
                0f
            }
            val sameName = first.nameKeys
                .any { it in second.nameKeys }
            val voiceClose =
                similarity >= VOICE_MERGE_SUGGEST_SIMILARITY
            // الجولة 29 (حزمة D، قاعدة علي: لا سؤال
            // إلا بثقة عالية): كان غياب مركز أحد
            // الألبومين (بذوره بلا بصمات/حُذفت) يمرّر
            // الاقتراح بالاسم وحده وتشابه 0 — اسمان
            // متطابقان لشخصين مختلفين شائع، وبلا دليل
            // صوتي السؤال تخمين. الاسم يحتاج تشابه
            // صوت معتدلاً دائماً.
            val nameAndVoice = sameName &&
                similarity >= VOICE_MERGE_SUGGEST_SAME_NAME_SIMILARITY
            if (!voiceClose && !nameAndVoice) continue
            // الحجم بالبذور لا بالإسنادات: مقاطع الشخص
            // المنقسم تتأرجح بين الألبومين فتقلب العدّ.
            val firstSize = first.def.seedTrackKeys.size
            val secondSize = second.def.seedTrackKeys.size
            val (from, into) = if (firstSize <= secondSize) {
                first to second
            } else {
                second to first
            }
            mergeSuggestions.add(
                SpeakerAlbumMergeSuggestion(
                    fromAlbumId = from.def.id,
                    intoAlbumId = into.def.id,
                    fromName = from.def.displayName
                        .ifBlank { "ألبوم بلا اسم" },
                    intoName = into.def.displayName
                        .ifBlank { "ألبوم بلا اسم" },
                    similarity = similarity,
                    reason = when {
                        voiceClose && sameName ->
                            "نفس الاسم وصوتاهما متقاربان جداً — " +
                                "قد يكون الشخص نفسه انقسم ألبومين"
                        voiceClose ->
                            "صوتا الألبومين متقاربان جداً — " +
                                "قد يكون الشخص نفسه انقسم ألبومين"
                        else ->
                            "يحملان الاسم نفسه وصوتاهما متقاربان — " +
                                "قد يكون الشخص نفسه"
                    }
                )
            )
        }
    }

    val classified = albumViews.sumOf { it.assignments.size }
    return SpeakerAlbumsResult(
        albums = albumViews,
        unclassified = unclassified,
        diagnostics = SpeakerDiagnostics(
            totalTracks = scopedItems.size,
            voiceprintedTracks = voiceprinted,
            failedTracks = failed,
            notScannedTracks = notScanned,
            classifiedTracks = classified,
            unclassifiedTracks = unclassified.size,
            suggestedTracks = unclassified.count {
                it.reason == AlbumAssignReason.SUGGESTED
            },
            albumCount = albumViews.size,
            thresholdsCalibrated = thresholds.calibrated
        ),
        thresholds = thresholds,
        mergeSuggestions = mergeSuggestions
            .sortedByDescending { it.similarity }
            .take(3)
    )
}

// ---------------------------------------------------------------------
// قرارات المستخدم: نقل يتعلّم، رفض، تسمية، دمج، حذف
// ---------------------------------------------------------------------

/** النوع الآخر (صوت ↔ فيديو) لحفظ قرار النسخة الأخت. */
private fun MediaType.otherType(): MediaType =
    if (this == MediaType.AUDIO) MediaType.VIDEO else MediaType.AUDIO

/**
 * نقل مقطع إلى ألبوم بضغطة = مثال مؤكد جديد فيه +
 * cannot-link مع ألبومه السابق [fromAlbumId] فلا يعود
 * إليه تلقائياً ولا يُقترح له. قبول اقتراح هو النقل
 * نفسه (from = null لأنه كان غير مصنّف).
 *
 * الجولة 21: التأكيد والرفض بمفتاح نوع المقطع، فلا
 * يدهس نقلُ نسخة الصوت تأكيدَ نسخة الفيديو ولا العكس.
 * تأكيد قديم بلا نوع لألبوم آخر يُحفَظ للنسخة الأخت
 * مكتوباً نوعها بدل حذفه مع نقل أختها.
 */
fun moveTrackToAlbum(
    state: SpeakerAlbumState,
    trackKey: String,
    toAlbumId: String,
    fromAlbumId: String?,
    trackMediaType: MediaType? = null
): SpeakerAlbumState {
    val target = state.album(toAlbumId) ?: return state
    if (trackKey.isBlank()) return state
    // نقل عبر النوعين مرفوض: ألبوم الصوت للصوت فقط.
    if (trackMediaType != null && target.mediaType != null &&
        target.mediaType != trackMediaType
    ) {
        return state
    }
    val effectiveType = trackMediaType ?: target.mediaType
    val decision = AlbumDecisionKey(trackKey, effectiveType)
    val legacy = AlbumDecisionKey(trackKey)

    var cannot = state.cannotLink - (decision to toAlbumId)
    if (effectiveType != null && legacy to toAlbumId in cannot) {
        // رفض قديم بلا نوع للهدف: نقل هذه النسخة إليه
        // يلغي رفضها وحدها، ورفض أختها يبقى مكتوباً.
        cannot = cannot - (legacy to toAlbumId) +
            (AlbumDecisionKey(trackKey, effectiveType.otherType()) to
                toAlbumId)
    }
    if (fromAlbumId != null && fromAlbumId != toAlbumId) {
        cannot = cannot + (decision to fromAlbumId)
    }

    var confirmed = state.confirmed
    val legacyAlbumId = confirmed[legacy]
    if (effectiveType != null && legacyAlbumId != null &&
        legacyAlbumId != toAlbumId
    ) {
        val legacyAlbumType = state.album(legacyAlbumId)?.mediaType
        confirmed = if (legacyAlbumType == effectiveType.otherType()) {
            // التأكيد القديم يخص النسخة الأخت وحدها فعلياً
            // (ألبومه من نوعها): لا يُمسّ.
            confirmed
        } else if (legacyAlbumType == effectiveType) {
            confirmed - legacy
        } else {
            // ألبوم قديم غير مختوم: التأكيد كان للنسختين،
            // يبقى للأخت مكتوباً نوعها بعد نقل هذه.
            confirmed - legacy +
                (AlbumDecisionKey(
                    trackKey, effectiveType.otherType()
                ) to legacyAlbumId)
        }
    }
    confirmed = confirmed + (decision to toAlbumId)

    // بذرة في ألبوم آخر من نوع المقطع تُزال منه حتى لا
    // يبقى مثالاً لشخصين؛ بذرة توأم النوع الآخر تبقى
    // لألبومه، وبذرة ألبوم غير مختوم تبقى لتتفرع عند
    // تقسيمه (الرفض المكتوب يمنع عودة هذه النسخة إليه).
    // وبذرته في الهدف تبقى (مثال مؤكد الآن).
    val albums = state.albums.map { def ->
        if (def.id != toAlbumId && trackKey in def.seedTrackKeys &&
            (effectiveType == null || def.mediaType == effectiveType)
        ) {
            def.copy(seedTrackKeys = def.seedTrackKeys - trackKey)
        } else {
            def
        }
    }
    return state.copy(
        albums = albums,
        confirmed = confirmed,
        cannotLink = cannot
    )
}

/**
 * رفض اقتراح: cannot-link بنوع المقطع فلا يتكرر
 * الاقتراح لهذه النسخة أبداً، ولا يحجب رفضُها اقتراح
 * أختها لألبوم نوعها.
 */
fun rejectAlbumSuggestion(
    state: SpeakerAlbumState,
    trackKey: String,
    albumId: String,
    trackMediaType: MediaType? = null
): SpeakerAlbumState {
    val album = state.album(albumId) ?: return state
    if (trackKey.isBlank()) return state
    val decision = AlbumDecisionKey(
        trackKey, trackMediaType ?: album.mediaType
    )
    return state.copy(cannotLink = state.cannotLink + (decision to albumId))
}

/**
 * إخراج مقطع من ألبومه: يُزال تأكيد نسخته وبذرتها من
 * ألبوم نوعها ويُسجَّل cannot-link بنوعها — تعود
 * «غير مصنّف» ولا ترجع تلقائياً، وتأكيد أختها وبذرتها
 * في ألبوم نوعها لا يُمسّان. تأكيد قديم بلا نوع في
 * ألبوم غير مختوم يبقى للأخت مكتوباً نوعها.
 */
fun removeTrackFromAlbum(
    state: SpeakerAlbumState,
    trackKey: String,
    albumId: String,
    trackMediaType: MediaType? = null
): SpeakerAlbumState {
    val album = state.album(albumId) ?: return state
    val effectiveType = trackMediaType ?: album.mediaType
    val decision = AlbumDecisionKey(trackKey, effectiveType)
    val legacy = AlbumDecisionKey(trackKey)
    // بذرة ألبوم غير مختوم تبقى لتتفرع عند تقسيمه؛
    // الرفض المكتوب أدناه يمنع عودة هذه النسخة إليه.
    val albums = state.albums.map { def ->
        if (def.id == albumId && trackKey in def.seedTrackKeys &&
            (effectiveType == null || def.mediaType == effectiveType)
        ) {
            def.copy(seedTrackKeys = def.seedTrackKeys - trackKey)
        } else {
            def
        }
    }
    var confirmed = state.confirmed
    if (confirmed[decision] == albumId) {
        confirmed = confirmed - decision
    }
    if (confirmed[legacy] == albumId) {
        confirmed = when {
            effectiveType == null || album.mediaType == effectiveType ->
                confirmed - legacy
            album.mediaType == null ->
                confirmed - legacy + (AlbumDecisionKey(
                    trackKey, effectiveType.otherType()
                ) to albumId)
            else -> confirmed
        }
    }
    return state.copy(
        albums = albums,
        confirmed = confirmed,
        cannotLink = state.cannotLink + (decision to albumId)
    )
}

/** تسمية ألبوم مرة واحدة (أو تصحيح الاسم). */
fun renameSpeakerAlbum(
    state: SpeakerAlbumState,
    albumId: String,
    name: String
): SpeakerAlbumState {
    val clean = name.trim()
    if (clean.isBlank() || state.album(albumId) == null) return state
    return state.copy(
        albums = state.albums.map { def ->
            if (def.id == albumId) def.copy(name = clean) else def
        }
    )
}

/** إنشاء ألبوم يدوي (مسموح فوق سقف العشرة التلقائي). */
fun createSpeakerAlbum(
    state: SpeakerAlbumState,
    name: String,
    seedTrackKeys: List<String> = emptyList(),
    mediaType: MediaType? = null
): Pair<SpeakerAlbumState, String?> {
    val clean = name.trim()
    if (clean.isBlank()) return state to null
    var suffix = state.albums.size + 1
    var id = "album_manual_$suffix"
    while (state.album(id) != null) {
        suffix++
        id = "album_manual_$suffix"
    }
    val def = SpeakerAlbumDef(
        id = id,
        name = clean,
        manual = true,
        seedTrackKeys = spreadTake(
            seedTrackKeys.distinct(), MAX_ALBUM_EXEMPLARS
        ),
        mediaType = mediaType
    )
    return state.copy(albums = state.albums + def) to id
}

/**
 * دمج ألبومين (must-link): بذور ومؤكدات المدموج تنتقل
 * للهدف، وcannot-link إليه يصير إلى الهدف، ويُحذف
 * المدموج. اسم الهدف يبقى (أو اسم المدموج إن بلا اسم).
 */
fun mergeSpeakerAlbums(
    state: SpeakerAlbumState,
    fromAlbumId: String,
    intoAlbumId: String
): SpeakerAlbumState {
    val from = state.album(fromAlbumId) ?: return state
    val into = state.album(intoAlbumId) ?: return state
    if (fromAlbumId == intoAlbumId) return state
    // دمج عبر النوعين مرفوض إن عُرف نوعاهما واختلفا.
    if (from.mediaType != null && into.mediaType != null &&
        from.mediaType != into.mediaType
    ) {
        return state
    }
    val albums = state.albums
        .filter { it.id != fromAlbumId }
        .map { def ->
            if (def.id == intoAlbumId) {
                def.copy(
                    name = def.name.ifBlank { from.name },
                    suggestedName = def.suggestedName
                        .ifBlank { from.suggestedName },
                    // الجولة 23: نصف البذور من كل طرف
                    // منتشرة على قائمته — أول خمسين من
                    // الهدف وحده كانت تبتلع أنماط المدموج
                    // كلها، والتداخل بخطوة زوجية يختار
                    // طرفاً واحداً.
                    seedTrackKeys = run {
                        val half = MAX_ALBUM_EXEMPLARS / 2
                        val intoSeeds = spreadTake(
                            def.seedTrackKeys.distinct(), half
                        )
                        val fromSeeds = spreadTake(
                            from.seedTrackKeys.distinct(),
                            MAX_ALBUM_EXEMPLARS - intoSeeds.size
                        )
                        val rest = spreadTake(
                            (def.seedTrackKeys + from.seedTrackKeys)
                                .distinct()
                                .filter {
                                    it !in intoSeeds && it !in fromSeeds
                                },
                            MAX_ALBUM_EXEMPLARS -
                                intoSeeds.size - fromSeeds.size
                        )
                        intoSeeds + fromSeeds + rest
                    }
                )
            } else {
                def
            }
        }
    val confirmed = state.confirmed.mapValues { (_, albumId) ->
        if (albumId == fromAlbumId) intoAlbumId else albumId
    }
    val cannot = state.cannotLink
        .map { (decision, albumId) ->
            decision to if (albumId == fromAlbumId) intoAlbumId else albumId
        }
        .filter { (decision, albumId) ->
            // رفض يناقض تأكيد النسخة نفسها (أو تأكيداً
            // قديماً بلا نوع) للهدف نفسه يُسقَط.
            confirmed[decision] != albumId &&
                confirmed[AlbumDecisionKey(decision.trackKey)] != albumId
        }
        .toSet()
    // رفض دمج يخص المدموج ينتقل للهدف، وما صار
    // رفضاً لدمج الهدف بنفسه يُسقَط.
    val rejectedMerges = state.rejectedAlbumMerges
        .map { (first, second) ->
            albumMergePair(
                if (first == fromAlbumId) intoAlbumId else first,
                if (second == fromAlbumId) intoAlbumId else second
            )
        }
        .filter { it.first != it.second }
        .toSet()
    return state.copy(
        albums = albums, confirmed = confirmed, cannotLink = cannot,
        rejectedAlbumMerges = rejectedMerges
    )
}

/**
 * رفض اقتراح دمج ألبومين: يُحفَظ فلا يتكرر
 * الاقتراح لهما أبداً (الجولة 23).
 */
fun rejectSpeakerAlbumMerge(
    state: SpeakerAlbumState,
    firstAlbumId: String,
    secondAlbumId: String
): SpeakerAlbumState {
    if (firstAlbumId == secondAlbumId ||
        state.album(firstAlbumId) == null ||
        state.album(secondAlbumId) == null
    ) {
        return state
    }
    return state.copy(
        rejectedAlbumMerges = state.rejectedAlbumMerges +
            albumMergePair(firstAlbumId, secondAlbumId)
    )
}

/** حذف ألبوم: مقاطعه تعود غير مصنّفة، قراراته تُنسى. */
fun deleteSpeakerAlbum(
    state: SpeakerAlbumState,
    albumId: String
): SpeakerAlbumState {
    if (state.album(albumId) == null) return state
    return state.copy(
        albums = state.albums.filter { it.id != albumId },
        confirmed = state.confirmed.filterValues { it != albumId },
        cannotLink = state.cannotLink.filter { it.second != albumId }.toSet(),
        rejectedAlbumMerges = state.rejectedAlbumMerges
            .filter { albumId != it.first && albumId != it.second }
            .toSet()
    )
}

/**
 * نتيجة تقسيم الألبومات المختلطة مع خريطة إعادة توجيه
 * معرّف الألبوم الأصلي إلى ألبوم كل نوع، ليوجّه
 * المتصل فعلاً جارياً (نقل/إخراج/رفض) إلى توأم نوع
 * مقطعه لا إلى الأصل الذي صار نوعاً آخر.
 */
data class SpeakerAlbumSplitResult(
    val state: SpeakerAlbumState,
    val albumIdByType: Map<Pair<String, MediaType>, String> = emptyMap()
) {
    /** معرّف ألبوم [albumId] لنوع [mediaType] بعد التقسيم. */
    fun albumIdFor(albumId: String, mediaType: MediaType): String =
        albumIdByType[albumId to mediaType] ?: albumId
}

/**
 * الجولة 19 (عيب علي 2026-12-13): تقسيم ألبوم قديم
 * مختلط النوعين إلى ألبوم صوت وألبوم فيديو منفصلين
 * بالاسم نفسه. قبلها كان الألبوم المختلط (من قبل فصل
 * الجولة 14، أو بذور/مؤكدات عبر النوعين) يظهر في
 * تبويب نوع أغلبيته وحده ويُطرد منه النوع الآخر إلى
 * «غير مصنّف» بلا ألبوم لشخصه في تبويبه، واقتراح
 * البدء البارد لا يعيد الاقتراح فوق حالة مزروعة.
 * هنا: البذور والمؤكدات تُقسَم بنوع مقطعها
 * ([typesOfKey]؛ مجهول النوع يبقى مع الأصل)، الأغلبية
 * تحتفظ بمعرّف الألبوم الأصلي (فحالة توسيعه وقراراته
 * لا تنكسر) والأقلية تأخذ معرّفاً جديداً لاحقته نوعها،
 * وcannot-link يتبع نوع مقطعه. ألبوم بنوع معروف واحد
 * يُختم بنوعه فلا تتقلب أغلبيته مع تغيّر المكتبة.
 * عملية ثابتة عند التكرار (idempotent): تقسيم المقسّم
 * لا يغيّر شيئاً. لا تُحذف قرارات المستخدم أبداً.
 *
 * الجولة 20 (حزمة A، صيد أخطاء): المفتاح نفسه قد يوجد
 * بنسختين صوت وفيديو (ملف واحد في القائمتين) فـ
 * [typesOfKey] يعيد النوعين معاً. قبلها كان المتصل
 * يبني خريطة مفتاح←نوع واحد فتغطي نسخة الفيديو نسخة
 * الصوت، وألبوم صوت نقي بذوره مزدوجة النسخ يُختم
 * «فيديو» فيختفي من تبويب الصوت — كسر للفصل الصارم.
 * الآن: بذرة مزدوجة النوع تدخل ألبومي النوعين عند
 * تقسيم ألبوم غير مختوم (لكل نسخة ألبومها)، والألبوم
 * المختوم بنوعه لا يُقسَم لمجرد ازدواج نسخ بذوره
 * (لا توأم لم يطلبه أحد).
 *
 * الجولة 21 (باقي الجولة 20): المؤكد مزدوج النوع كان
 * يبقى مع الأصل لأن مفتاح القرار واحد لا يحتمل
 * تأكيدين، فتُطرد النسخة الأخرى من ألبوم نوعها أو
 * يدهس نقلُها تأكيدَ أختها. صار مفتاح القرار مكتوب
 * النوع ([AlbumDecisionKey]): القرار القديم بلا نوع
 * في ألبوم منقسم يتفرع تأكيداً/رفضاً مكتوباً لكل نوع
 * إلى توأمه بلا خلط، والمكتوب النوع يتبع توأم نوعه
 * وحده. ونوع الألبوم المصرَّح به يحتفظ بمعرّفه عند
 * تقسيمه ولو غلبت بذور النوع الآخر عدداً — المعرّف
 * لا ينقلب نوعاً آخر.
 */
fun splitMixedSpeakerAlbumsWithMap(
    state: SpeakerAlbumState,
    typesOfKey: (String) -> Set<MediaType>
): SpeakerAlbumSplitResult {
    if (state.albums.isEmpty()) return SpeakerAlbumSplitResult(state)
    val albums = mutableListOf<SpeakerAlbumDef>()
    // معرّف الألبوم الأصلي ← (نوع، معرّف ألبوم ذلك النوع)
    val splitIds = mutableMapOf<String, Map<MediaType, String>>()
    val usedIds = state.albums.map { it.id }.toMutableSet()

    for (def in state.albums) {
        val confirmedKeys = state.confirmed
            .filterValues { it == def.id }.keys
        // دليل نوع كل عضو: بذرة بنوعي نسختيها في
        // المكتبة، ومؤكد مكتوب النوع بنوع قراره وحده
        // (نسخته الأخت ليست عضواً في هذا الألبوم)،
        // ومؤكد قديم بنوعي نسختيه كالبذرة.
        val unambiguous = mutableListOf<MediaType>()
        var hasAmbiguous = false
        fun evidence(types: Set<MediaType>) {
            val single = types.singleOrNull()
            if (single != null) {
                unambiguous.add(single)
            } else if (types.size > 1) {
                hasAmbiguous = true
            }
        }
        for (key in def.seedTrackKeys.distinct()) {
            evidence(typesOfKey(key))
        }
        for (decision in confirmedKeys) {
            val decisionType = decision.mediaType
            if (decisionType != null) {
                unambiguous.add(decisionType)
            } else {
                evidence(typesOfKey(decision.trackKey))
            }
        }
        val distinctUnambiguous = unambiguous.distinct()
        // مختلط يستحق التقسيم: نوعان صريحان، أو ألبوم
        // غير مختوم أعضاؤه مزدوجة النسخ فلكل نسخة
        // ألبوم. المختوم لا يُقسَم بازدواج النسخ وحده.
        val mixed = distinctUnambiguous.size >= 2 ||
            (hasAmbiguous && def.mediaType == null)
        if (!mixed) {
            // نوع صريح واحد ولا ازدواج: يُختم به إن لم
            // يكن مختوماً؛ غير ذلك يبقى كما هو بصدق.
            val only = distinctUnambiguous.singleOrNull()
            albums.add(
                if (def.mediaType == null && only != null &&
                    !hasAmbiguous
                ) {
                    def.copy(mediaType = only)
                } else {
                    def
                }
            )
            continue
        }
        // المصرَّح بنوعه يحتفظ بمعرّفه لنوعه؛ وإلا
        // الأغلبية بالنوع الصريح، وتعادلٌ أو ازدواج
        // وحده فالصوت.
        val counts = unambiguous.groupingBy { it }.eachCount()
        val majority = def.mediaType ?: when {
            (counts[MediaType.VIDEO] ?: 0) >
                (counts[MediaType.AUDIO] ?: 0) -> MediaType.VIDEO
            else -> MediaType.AUDIO
        }
        val minority = majority.otherType()
        var minorityId = "${def.id}_${minority.name.lowercase()}"
        var suffix = 2
        while (minorityId in usedIds) {
            minorityId = "${def.id}_${minority.name.lowercase()}_$suffix"
            suffix++
        }
        usedIds.add(minorityId)
        splitIds[def.id] = mapOf(
            majority to def.id,
            minority to minorityId
        )
        fun seedsOf(type: MediaType): List<String> =
            def.seedTrackKeys.filter { key ->
                val keyTypes = typesOfKey(key)
                type in keyTypes ||
                    (keyTypes.isEmpty() && type == majority)
            }
        albums.add(
            def.copy(
                seedTrackKeys = seedsOf(majority),
                mediaType = majority
            )
        )
        albums.add(
            def.copy(
                id = minorityId,
                seedTrackKeys = seedsOf(minority),
                mediaType = minority
            )
        )
    }

    if (splitIds.isEmpty()) {
        return SpeakerAlbumSplitResult(
            if (albums == state.albums) {
                state
            } else {
                state.copy(albums = albums)
            }
        )
    }

    // قرار في ألبوم منقسم: المكتوب النوع إلى توأم
    // نوعه، والقديم بلا نوع يتفرع قراراً مكتوباً لكل
    // نوع إلى توأمه — نسختا المقطع مؤكدتان كلٌّ في
    // ألبوم نوعها، لا تأكيد واحد يطرد إحداهما.
    fun branch(
        decision: AlbumDecisionKey,
        albumId: String
    ): List<Pair<AlbumDecisionKey, String>> {
        val byType = splitIds[albumId]
            ?: return listOf(decision to albumId)
        val decisionType = decision.mediaType
        return if (decisionType != null) {
            listOf(decision to byType.getValue(decisionType))
        } else {
            byType.entries.map { (type, twinId) ->
                AlbumDecisionKey(decision.trackKey, type) to twinId
            }
        }
    }
    // المتفرع من قديم أولاً ثم المكتوب النوع يغلبه:
    // قرار صريح لنسخة بعينها لا يدهسه تفرّع قرار قديم.
    val confirmed = mutableMapOf<AlbumDecisionKey, String>()
    for ((decision, albumId) in state.confirmed) {
        if (decision.mediaType == null) {
            for ((key, twinId) in branch(decision, albumId)) {
                confirmed.putIfAbsent(key, twinId)
            }
        }
    }
    for ((decision, albumId) in state.confirmed) {
        if (decision.mediaType != null) {
            for ((key, twinId) in branch(decision, albumId)) {
                confirmed[key] = twinId
            }
        }
    }
    val cannot = state.cannotLink
        .flatMap { (decision, albumId) -> branch(decision, albumId) }
        .toSet()
    val albumIdByType = splitIds.flatMap { (albumId, byType) ->
        byType.entries.map { (type, twinId) ->
            (albumId to type) to twinId
        }
    }.toMap()
    // رفض دمج ألبوم انقسم يتبع توأميه معاً: الرفض
    // كان للشخص لا لنوعه، فلا يعود الاقتراح لتوأم.
    val rejectedMerges = state.rejectedAlbumMerges.flatMap { (first, second) ->
        val firstIds = splitIds[first]?.values ?: listOf(first)
        val secondIds = splitIds[second]?.values ?: listOf(second)
        firstIds.flatMap { firstId ->
            secondIds.map { secondId -> albumMergePair(firstId, secondId) }
        }
    }.filter { it.first != it.second }.toSet()
    return SpeakerAlbumSplitResult(
        state = state.copy(
            albums = albums,
            confirmed = confirmed,
            cannotLink = cannot,
            rejectedAlbumMerges = rejectedMerges
        ),
        albumIdByType = albumIdByType
    )
}

/** تقسيم الألبومات المختلطة بلا خريطة إعادة توجيه. */
fun splitMixedSpeakerAlbums(
    state: SpeakerAlbumState,
    typesOfKey: (String) -> Set<MediaType>
): SpeakerAlbumState =
    splitMixedSpeakerAlbumsWithMap(state, typesOfKey).state

/**
 * ترحيل قرارات علي القائمة (§5): دمج يدوي ← بذرة اسم
 * ألبوم، ونقل مقطع قائم ← مثال مؤكد في ألبومه. يُستدعى
 * مرة عند أول اقتراح ألبومات إن لم توجد ألبومات بعد:
 * أسماء أهداف الدمج/النقل تصير ألبومات مسمّاة، والمقاطع
 * المنقولة مؤكدة فيها. لا يضيع عمله السابق.
 */
fun seedAlbumsFromPersonOverrides(
    state: SpeakerAlbumState,
    overrides: PersonOverrides,
    trackTypeOf: (String) -> MediaType? = { null },
    typesOfKey: ((String) -> Set<MediaType>)? = null
): SpeakerAlbumState {
    if (state.albums.isNotEmpty()) return state
    val targetNames = (overrides.merges.values +
        overrides.trackAssignments.values)
        .map { it.trim() }.filter { it.isNotBlank() }.distinct()
    if (targetNames.isEmpty()) return state
    var updated = state
    // الجولة 14: ألبوم لكل (اسم، نوع) — قرار نقل قديم
    // لمقاطع صوت وفيديو لشخص واحد يصير ألبومين منفصلين
    // بالاسم نفسه، لا ألبوماً مختلطاً. بلا معلومة نوع
    // ألبوم واحد بلا نوع مصرَّح والإسناد يفصل.
    val idByNameAndType = mutableMapOf<Pair<String, MediaType?>, String>()
    fun albumIdFor(name: String, type: MediaType?): String? {
        val key = normalizePersonName(name) to type
        idByNameAndType[key]?.let { return it }
        val (next, id) = createSpeakerAlbum(updated, name, mediaType = type)
        updated = next
        if (id != null) idByNameAndType[key] = id
        return id
    }
    // الجولة 21: أنواع المفتاح كلها — نقل قديم لمقطع
    // بنسختي صوت وفيديو يتفرع تأكيداً مكتوباً لكل نوع
    // في ألبوم نوعه، لا تأكيداً واحداً لنوع تغطيه
    // خريطة نوع واحد.
    fun typesOf(trackKey: String): Set<MediaType> =
        typesOfKey?.invoke(trackKey)
            ?: setOfNotNull(trackTypeOf(trackKey))
    for (name in targetNames) {
        val types = overrides.trackAssignments
            .filterValues { normalizePersonName(it) == normalizePersonName(name) }
            .keys.flatMap { typesOf(it) }.distinct()
        if (types.isEmpty()) {
            albumIdFor(name, null)
        } else {
            types.forEach { albumIdFor(name, it) }
        }
    }
    val confirmed = mutableMapOf<AlbumDecisionKey, String>()
    for ((trackKey, name) in overrides.trackAssignments) {
        val types = typesOf(trackKey)
        if (types.isEmpty()) {
            albumIdFor(name, null)?.let {
                confirmed[AlbumDecisionKey(trackKey)] = it
            }
        } else {
            for (type in types) {
                albumIdFor(name, type)?.let {
                    confirmed[AlbumDecisionKey(trackKey, type)] = it
                }
            }
        }
    }
    return updated.copy(confirmed = updated.confirmed + confirmed)
}

// ---------------------------------------------------------------------
// ترميز الحالة لمجموعة نصوص SharedPreferences
// ---------------------------------------------------------------------

/**
 * ترميز قرارات الألبومات (لا بصمات أبداً — انظر رأس
 * الملف) لمجموعة نصوص: سطر لكل ألبوم/تأكيد/رفض/علم.
 */
fun encodeSpeakerAlbumState(state: SpeakerAlbumState): Set<String> {
    fun clean(value: String) =
        value.replace('\t', ' ').replace('\n', ' ').replace('\u0001', ' ')
    val lines = mutableSetOf<String>()
    if (state.seeded) lines.add("seeded\t1")
    for (def in state.albums) {
        lines.add(
            listOf(
                "album", clean(def.id), clean(def.name),
                clean(def.suggestedName), if (def.manual) "1" else "0",
                def.seedTrackKeys.joinToString("\u0001") { clean(it) },
                def.mediaType?.name ?: ""
            ).joinToString("\t")
        )
    }
    // الجولة 21: حقل رابع نوع القرار؛ غيابه في سطر
    // قديم = قرار بلا نوع يتفرع عند تقسيم ألبومه.
    for ((decision, albumId) in state.confirmed) {
        lines.add(
            "confirmed\t${clean(decision.trackKey)}\t" +
                "${clean(albumId)}\t${decision.mediaType?.name ?: ""}"
        )
    }
    for ((decision, albumId) in state.cannotLink) {
        lines.add(
            "cannot\t${clean(decision.trackKey)}\t" +
                "${clean(albumId)}\t${decision.mediaType?.name ?: ""}"
        )
    }
    // الجولة 23: رفض دمج ألبومين — سطر جديد لا يقرأه
    // إصدار أقدم فيتجاهله وحده، ولا ينكسر الباقي.
    for ((first, second) in state.rejectedAlbumMerges) {
        lines.add("nomerge\t${clean(first)}\t${clean(second)}")
    }
    return lines
}

/** فك الترميز؛ سطر تالف يُتخطى لا يُسقط الكل. */
fun decodeSpeakerAlbumState(encoded: Set<String>): SpeakerAlbumState {
    var seeded = false
    val albums = mutableListOf<SpeakerAlbumDef>()
    val confirmed = mutableMapOf<AlbumDecisionKey, String>()
    val cannot = mutableSetOf<Pair<AlbumDecisionKey, String>>()
    val rejectedMerges = mutableSetOf<Pair<String, String>>()
    fun decisionOf(parts: List<String>): AlbumDecisionKey =
        AlbumDecisionKey(
            trackKey = parts[1],
            mediaType = parts.getOrNull(3)?.let { name ->
                MediaType.values().firstOrNull { it.name == name }
            }
        )
    for (line in encoded) {
        val parts = line.split('\t')
        when (parts.firstOrNull()) {
            "seeded" -> seeded = true
            "album" -> if (parts.size >= 6 && parts[1].isNotBlank()) {
                albums.add(
                    SpeakerAlbumDef(
                        id = parts[1],
                        name = parts[2],
                        suggestedName = parts[3],
                        manual = parts[4] == "1",
                        seedTrackKeys = parts[5]
                            .split('\u0001')
                            .filter { it.isNotBlank() },
                        // حقل سابع أضيف الجولة 14؛ سطر قديم
                        // بستة حقول يبقى null فيُستنتج نوعه.
                        mediaType = parts.getOrNull(6)
                            ?.let { name ->
                                MediaType.values()
                                    .firstOrNull { it.name == name }
                            }
                    )
                )
            }
            "confirmed" -> if (parts.size >= 3 &&
                parts[1].isNotBlank() && parts[2].isNotBlank()
            ) {
                confirmed[decisionOf(parts)] = parts[2]
            }
            "cannot" -> if (parts.size >= 3 &&
                parts[1].isNotBlank() && parts[2].isNotBlank()
            ) {
                cannot.add(decisionOf(parts) to parts[2])
            }
            "nomerge" -> if (parts.size >= 3 &&
                parts[1].isNotBlank() && parts[2].isNotBlank() &&
                parts[1] != parts[2]
            ) {
                rejectedMerges.add(albumMergePair(parts[1], parts[2]))
            }
        }
    }
    val albumIds = albums.map { it.id }.toSet()
    return SpeakerAlbumState(
        albums = albums.distinctBy { it.id },
        confirmed = confirmed.filterValues { it in albumIds },
        cannotLink = cannot.filter { it.second in albumIds }.toSet(),
        seeded = seeded,
        rejectedAlbumMerges = rejectedMerges
            .filter { it.first in albumIds && it.second in albumIds }
            .toSet()
    )
}
