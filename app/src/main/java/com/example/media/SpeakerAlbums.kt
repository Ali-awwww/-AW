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

/** عتبة إسناد تلقائي بدايةً لـ CAM++ — تُعايَر ذاتياً. */
const val VOICE_AUTO_THRESHOLD = 0.40f

/** عتبة منطقة الاقتراح بدايةً — دونها «غير مصنّف» صامت. */
const val VOICE_SUGGEST_THRESHOLD = 0.28f

/** هامش لازم عن ثاني ألبوم للإسناد التلقائي. */
const val VOICE_ASSIGN_MARGIN = 0.06f

/**
 * عتبة ربط التجميع الهرمي (متوسط الربط) عند البدء
 * البارد: ألين من عتبة الإسناد لأن متوسط أزواج العنقود
 * أخفض من تشابه مقطع بمركز ألبومه عادة.
 */
const val VOICE_CLUSTER_LINKAGE = 0.35f

/** مكافأة نص كاسر تعادل: اسم مطابق / قناة الألبوم. */
const val VOICE_NAME_BONUS = 0.05f
const val VOICE_CHANNEL_BONUS = 0.035f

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
    val seeded: Boolean = false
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
}

// ---------------------------------------------------------------------
// رياضيات المتجهات
// ---------------------------------------------------------------------

/** تطبيع L2؛ متجه صفري يعود كما هو (لا قسمة على صفر). */
fun l2Normalize(vector: FloatArray): FloatArray {
    var sum = 0.0
    for (v in vector) sum += v.toDouble() * v
    val norm = sqrt(sum).toFloat()
    if (norm <= 0f || !norm.isFinite()) return vector.copyOf()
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
    return (dot / sqrt(na * nb)).toFloat()
}

/** مركز مجموعة بصمات: متوسط مُطبَّع؛ فارغة = null. */
fun embeddingCentroid(embeddings: List<FloatArray>): FloatArray? {
    val first = embeddings.firstOrNull() ?: return null
    val sum = FloatArray(first.size)
    var count = 0
    for (embedding in embeddings) {
        if (embedding.size != first.size) continue
        for (i in sum.indices) sum[i] += embedding[i]
        count++
    }
    if (count == 0) return null
    return l2Normalize(sum)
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
    val top = exemplars
        .map { cosineSimilarity(embedding, it) }
        .sortedDescending()
        .take(3)
    val exemplarScore = top.average().toFloat()
    return 0.7f * centerScore + 0.3f * exemplarScore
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
 * مختلفة «مختلف». العتبة بين ذيلَي التوزيعين (المئوي
 * 10 لنفس الشخص والمئوي 90 للمختلف) ضمن حدود آمنة —
 * لا تُخترع عتبة من فراغ ولا تنزلق مع بيانات شحيحة:
 * أقل من 20 زوجاً في أي طرف = الافتراضيتان كما هما.
 * تبديل النموذج يعيد المعايرة حتماً (مقياس كل نموذج
 * مختلف) لأن البصمات نفسها تُعاد.
 */
fun calibrateVoiceThresholds(
    sameSpeakerScores: List<Float>,
    differentSpeakerScores: List<Float>
): VoiceThresholds {
    if (sameSpeakerScores.size < 20 || differentSpeakerScores.size < 20) {
        return VoiceThresholds()
    }
    fun percentile(sorted: List<Float>, fraction: Float): Float {
        val index = (fraction * (sorted.size - 1)).toInt()
            .coerceIn(0, sorted.size - 1)
        return sorted[index]
    }
    val sameLow = percentile(sameSpeakerScores.sorted(), 0.10f)
    val diffHigh = percentile(differentSpeakerScores.sorted(), 0.90f)
    val auto = ((sameLow + diffHigh) / 2f).coerceIn(0.30f, 0.55f)
    val suggest = (auto - 0.12f).coerceIn(0.20f, 0.45f)
    return VoiceThresholds(auto = auto, suggest = suggest, calibrated = true)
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
    val usable = voiceprints.filter { it.embedding != null }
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
    val same = mutableListOf<Float>()
    val different = mutableListOf<Float>()
    // خطوة تعيين حتمية: كل زوج برقمه التسلسلي، يُؤخذ
    // واحد من كل `stride` — بلا عشوائية فالنتيجة ثابتة
    // بين التشغيلات وقابلة للاختبار.
    val totalPairs = usable.size.toLong() * (usable.size - 1) / 2
    val stride = maxOf(1L, totalPairs / (maxPairsPerSide * 4L))
    var pairIndex = 0L
    for (i in usable.indices) {
        val a = usable[i]
        val nameA = nameKeyOf(a.trackKey)
        val channelA = channelKeyOf(a.trackKey)
        for (j in i + 1 until usable.size) {
            pairIndex++
            if (pairIndex % stride != 0L) continue
            val b = usable[j]
            // أزواج عبر النوعين لا تعايِر: ألبومات
            // الصوت والفيديو منفصلة (الجولة 14).
            val typeA = typeOfKey(a.trackKey)
            val typeB = typeOfKey(b.trackKey)
            if (typeA != null && typeB != null && typeA != typeB) continue
            val nameB = nameKeyOf(b.trackKey)
            val channelB = channelKeyOf(b.trackKey)
            val isSame = nameA.isNotBlank() && nameA == nameB &&
                channelA.isNotBlank() && channelA == channelB
            val isDifferent = nameA.isNotBlank() && nameB.isNotBlank() &&
                nameA != nameB
            when {
                isSame && same.size < maxPairsPerSide ->
                    same.add(cosineSimilarity(a.embedding!!, b.embedding!!))
                isDifferent && different.size < maxPairsPerSide ->
                    different.add(cosineSimilarity(a.embedding!!, b.embedding!!))
            }
            if (same.size >= maxPairsPerSide &&
                different.size >= maxPairsPerSide
            ) {
                return same to different
            }
        }
    }
    return same to different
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
    val usable = voiceprints.filter { it.embedding != null }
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
        .filter { it.size >= minClusterSize }
        .take(maxAlbums)
        .mapIndexed { index, members ->
            SpeakerAlbumDef(
                id = "${idPrefix}_${index + 1}",
                suggestedName = dominantNameOf(members),
                seedTrackKeys = members.take(MAX_ALBUM_EXEMPLARS),
                mediaType = mediaType
            )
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
    typesOfKey: ((String) -> Set<MediaType>)? = null
): List<SpeakerAlbumDef> =
    listOf(MediaType.AUDIO, MediaType.VIDEO).flatMap { type ->
        val ofType = voiceprints.filter { print ->
            val types = typesOfKey?.invoke(print.trackKey)
                ?: setOfNotNull(typeOfKey(print.trackKey))
            type in types
        }
        if (ofType.size < MIN_ALBUM_CLUSTER_SIZE) {
            emptyList()
        } else {
            proposeSpeakerAlbums(
                clusters = clusterVoiceprints(ofType),
                dominantNameOf = dominantNameOf,
                maxAlbums = maxAlbumsPerType,
                mediaType = type,
                idPrefix = if (type == MediaType.AUDIO) {
                    "album_audio"
                } else {
                    "album_video"
                }
            )
        }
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

    /** «غير مصنّف» مع اقتراح «يبدو أنه X» قبول/رفض. */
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
        AlbumAssignReason.SUGGESTED -> "يبدو أنه «$albumName» — تأكد"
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

data class SpeakerAlbumsResult(
    val albums: List<SpeakerAlbumView>,
    val unclassified: List<AlbumTrackAssignment>,
    val diagnostics: SpeakerDiagnostics,
    val thresholds: VoiceThresholds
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
    val nameKey: String,
    val channelKey: String,
    /** نوع الألبوم الفعلي — لا يُسند إليه إلا مقطع من نوعه. */
    val mediaType: MediaType
)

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
    val scopedItems = if (mediaType == null) {
        items
    } else {
        items.filter { it.mediaType == mediaType }
    }
    // الجولة 19: المفتاح نفسه قد يوجد نسختين بنوعين
    // (ملف واحد في قائمتي الصوت والفيديو) — عضوية
    // الألبوم تختار نسخة نوع الألبوم لا آخر نسخة في
    // القائمة، فلا يفقد ألبوم الصوت بذرته لأن نسخة
    // الفيديو غطّتها في خريطة بمفتاح واحد.
    val itemsByKey = items.groupBy { personTrackKey(it) }

    fun nameKeyOf(item: MediaItemData): String {
        val (rawName, _) = resolveArtistName(item)
        return if (rawName.isBlank()) "" else normalizePersonName(rawName)
    }

    fun channelKeyOf(item: MediaItemData): String {
        val channel = item.sourceChannel.trim()
        return if (channel.isBlank()) "" else normalizePersonName(channel)
    }

    fun dominantKey(keys: List<String>): String =
        keys.filter { it.isNotBlank() }
            .groupingBy { it }.eachCount()
            .maxByOrNull { it.value }?.key ?: ""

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
        val exemplarKeys = (def.seedTrackKeys +
            confirmedKeys
                .filter {
                    it.mediaType == null || it.mediaType == albumType
                }
                .map { it.trackKey })
            .distinct()
        val exemplars = exemplarKeys
            .filter { it in sameTypeKeys }
            .mapNotNull { voiceprints[it]?.embedding }
            .take(MAX_ALBUM_EXEMPLARS)
        AlbumProfile(
            def = def,
            centroid = embeddingCentroid(exemplars),
            exemplars = exemplars,
            nameKey = def.displayName
                .takeIf { it.isNotBlank() }
                ?.let { normalizePersonName(it) }
                ?.takeIf { it.isNotBlank() }
                ?: dominantKey(memberItems.map { nameKeyOf(it) }),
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
                        profile.nameKey.isNotBlank() &&
                        profile.nameKey == nameKey &&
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
        val scored = profiles
            .filter { profile ->
                profile.mediaType == item.mediaType &&
                    profile.centroid != null &&
                    !state.isCannotLinked(trackKey, item.mediaType, profile.def.id)
            }
            .map { profile ->
                var score = albumVoiceScore(
                    embedding, profile.centroid, profile.exemplars
                )
                if (itemNameKey.isNotBlank() &&
                    itemNameKey == profile.nameKey
                ) {
                    score += VOICE_NAME_BONUS
                }
                if (itemChannelKey.isNotBlank() &&
                    itemChannelKey == profile.channelKey
                ) {
                    score += VOICE_CHANNEL_BONUS
                }
                profile to score
            }
            .sortedByDescending { it.second }

        val best = scored.firstOrNull()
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
        val secondScore = scored.getOrNull(1)?.second ?: 0f
        val margin = best.second - secondScore
        when {
            best.second >= thresholds.auto && margin >= VOICE_ASSIGN_MARGIN ->
                perAlbum.getValue(best.first.def.id).add(
                    AlbumTrackAssignment(
                        track = item,
                        albumId = best.first.def.id,
                        reason = AlbumAssignReason.VOICE,
                        score = best.second,
                        margin = margin
                    )
                )
            best.second >= thresholds.suggest ->
                unclassified.add(
                    AlbumTrackAssignment(
                        track = item,
                        albumId = null,
                        reason = AlbumAssignReason.SUGGESTED,
                        score = best.second,
                        margin = margin,
                        suggestedAlbumId = best.first.def.id
                    )
                )
            else ->
                unclassified.add(
                    AlbumTrackAssignment(
                        track = item,
                        albumId = null,
                        reason = AlbumAssignReason.UNCLASSIFIED,
                        score = best.second,
                        margin = margin,
                        note = "صوته لا يقترب من أي ألبوم"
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
        thresholds = thresholds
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
        seedTrackKeys = seedTrackKeys.distinct().take(MAX_ALBUM_EXEMPLARS),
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
                    seedTrackKeys = (def.seedTrackKeys + from.seedTrackKeys)
                        .distinct().take(MAX_ALBUM_EXEMPLARS)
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
    return state.copy(albums = albums, confirmed = confirmed, cannotLink = cannot)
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
        cannotLink = state.cannotLink.filter { it.second != albumId }.toSet()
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
    return SpeakerAlbumSplitResult(
        state = state.copy(
            albums = albums,
            confirmed = confirmed,
            cannotLink = cannot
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
    return lines
}

/** فك الترميز؛ سطر تالف يُتخطى لا يُسقط الكل. */
fun decodeSpeakerAlbumState(encoded: Set<String>): SpeakerAlbumState {
    var seeded = false
    val albums = mutableListOf<SpeakerAlbumDef>()
    val confirmed = mutableMapOf<AlbumDecisionKey, String>()
    val cannot = mutableSetOf<Pair<AlbumDecisionKey, String>>()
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
        }
    }
    val albumIds = albums.map { it.id }.toSet()
    return SpeakerAlbumState(
        albums = albums.distinctBy { it.id },
        confirmed = confirmed.filterValues { it in albumIds },
        cannotLink = cannot.filter { it.second in albumIds }.toSet(),
        seeded = seeded
    )
}
