package com.example.media

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.security.MessageDigest
import java.util.Locale

/**
 * محرك فرز المنظّم واسع النطاق (طلب علي 2026-12-27: «نحتاج جعل
 * النموذج يستطيع الفرز بكميات اكبر واسرع ودقة» — مكتبته 670
 * صوتاً و857 فيديو وكان الفرز يرسل كل ملف إلى Gemini بدفعات
 * 18 متسلسلة: 38 طلباً للصوت وحده، بلا استئناف ولا كاش).
 *
 * التصميم: تجميع محلي أولاً (اسم موحَّد عربي/إنجليزي + قناة +
 * بصمة صوت محفوظة محلياً)، فلا يذهب إلى Gemini إلا ممثل واحد
 * لكل عنقود مشكوك فيه، بطلبات مجمعة (حتى 24 ممثلاً ببيانات
 * وصفية، أو 4 بعينات عند الموافقة الصريحة وحدها — 3362)،
 * بتوازٍ محدود وتراجع أسي عند 429، وكاش قرارات ببصمة بيانات
 * الممثل، وحالة مهمة محفوظة تُستأنف دون إعادة المنجز، وتراجع
 * عن الدفعة كاملة، وسجل قرارات بسبب كل إسناد.
 *
 * عتبات محافظة: اسم وسمٍ صريح متسق يُسنَد محلياً بلا نموذج؛
 * اسم واحد بأصوات مختلفة اختلافاً واضحاً لا يُدمج صامتاً بل
 * يُفصَل ويُسأل عنه؛ تشابه صوت وحده لا يدمج اسمين مختلفين
 * أبداً (التوحيد عبر اسم النموذج القانوني فقط)؛ وجواب نموذج
 * بثقة منخفضة يبقى «غير مصنّف» بسبب مسجل لا تخميناً.
 *
 * دوال نقية + مشغّل بمداخل محقونة (مصنّف/ساعة/تأخير) ليُقاس
 * بعدد الطلبات والدقة على مكتبة معلومة التسميات في الاختبارات.
 */

// --------------------------------------------------------------------
// ثوابت محافظة
// --------------------------------------------------------------------

/** ممثلون ببيانات وصفية فقط في طلب Gemini واحد. */
const val ORGANIZER_METADATA_BATCH = 24

/** ممثلون بعينات صوتية في طلب واحد (موافقة صريحة فقط). */
const val ORGANIZER_SAMPLE_BATCH = 4

/** توازي طلبات Gemini الأقصى — يحترم حد المعدل مع التباعد. */
const val ORGANIZER_MAX_PARALLEL = 3

/** أقل فاصل بين بدء طلبين (مللي ثانية). */
const val ORGANIZER_MIN_REQUEST_GAP_MS = 350L

/** محاولات طلب واحد عند فشل عابر (429/503/مهلة) قبل تركه للاستئناف. */
const val ORGANIZER_MAX_ATTEMPTS = 4

/** ربط بصمة داخل مجموعة الاسم الواحد لكشف انقسام الأصوات. */
const val ORGANIZER_VOICE_SPLIT_LINKAGE = 0.45f

/** مركزا عنقودي صوت تحت هذا = صوتان مختلفان لا اختلاف تسجيل. */
const val ORGANIZER_VOICE_DIFFERENT_CENTROID = 0.30f

/** ثقة جواب النموذج الدنيا لقبول اسم جديد لا يطابق المرشح. */
const val ORGANIZER_GEMINI_ACCEPT_CONFIDENCE = 0.70f

/** ثقة دنيا لقبول جواب يطابق اسم المرشح المحلي نفسه. */
const val ORGANIZER_GEMINI_CONFIRM_CONFIDENCE = 0.55f

// --------------------------------------------------------------------
// توحيد الأسماء عربي/إنجليزي وألقاب
// --------------------------------------------------------------------

private val ENGLISH_TITLE_TOKENS = setOf(
    "sheikh", "shaykh", "dr", "doctor", "ustadh", "ustaz", "imam",
    "qari", "hafiz", "mufti", "prof", "mr"
)

/**
 * أسماء بديلة معروفة (إنجليزي/مختصر ← الاسم العربي الكامل).
 * المفتاح بصيغته الموحَّدة [normalizePersonName]. قائمة صغيرة
 * مقصودة: توحيد يقيني لأسماء شائعة، لا مطابقة تقريبية قد تدمج
 * شخصين مختلفين.
 */
private val PERSON_NAME_ALIASES: Map<String, String> = mapOf(
    "mishary rashid alafasy" to "مشاري راشد العفاسي",
    "mishary alafasy" to "مشاري راشد العفاسي",
    "مشاري العفاسي" to "مشاري راشد العفاسي",
    "maher al muaiqly" to "ماهر المعيقلي",
    "maher almuaiqly" to "ماهر المعيقلي",
    "abdul rahman al sudais" to "عبد الرحمن السديس",
    "abdulrahman alsudais" to "عبد الرحمن السديس",
    "saad al ghamdi" to "سعد الغامدي",
    "ahmed al ajmi" to "أحمد بن علي العجمي",
    "abdullah awad al juhani" to "عبد الله الجهني",
    "yasser al dosari" to "ياسر الدوسري",
    "nasser al qatami" to "ناصر القطامي",
    "islam sobhi" to "إسلام صبحي",
    "omar abdul kafi" to "عمر عبد الكافي",
    "mohamed hassan" to "محمد حسان",
    "mohamed hussein yaqoub" to "محمد حسين يعقوب",
    "abu ishak al huwaini" to "أبو إسحاق الحويني",
    "samir mustafa" to "سمير مصطفى"
)

/** مفتاح قانوني لاسم شخص: توحيد عربي + ألقاب إنجليزية + بدائل. */
fun canonicalPersonKey(name: String): String {
    if (name.isBlank()) return ""
    var key = personNameKey(name)
    if (key.isBlank()) return ""
    val tokens = key.split(' ').filter { it.isNotBlank() }.toMutableList()
    while (tokens.size > 1 && tokens.first() in ENGLISH_TITLE_TOKENS) {
        tokens.removeAt(0)
    }
    key = tokens.joinToString(" ")
    val alias = PERSON_NAME_ALIASES[key] ?: return key
    return personNameKey(alias).ifBlank { key }
}

/**
 * الاسم المعروض القانوني: اسم مجلد معروف يطابق المفتاح يفوز
 * حرفياً (لا مجلد مكرر بصيغة أخرى)، ثم البديل العربي الكامل،
 * ثم الاسم كما ورد منظفاً.
 */
fun canonicalPersonDisplayName(name: String, knownNames: List<String>): String {
    val cleaned = normalizeAiFolderName(name)
    if (cleaned == AI_UNASSIGNED_FOLDER_NAME) return cleaned
    val key = canonicalPersonKey(cleaned)
    if (key.isNotBlank()) {
        knownNames.firstOrNull { canonicalPersonKey(it) == key }?.let { return it }
        val normalized = normalizePersonName(cleaned)
        PERSON_NAME_ALIASES[normalized]?.let { return it }
        PERSON_NAME_ALIASES[key]?.let { return it }
    }
    return cleaned
}

// --------------------------------------------------------------------
// نموذج الخطة والقرار
// --------------------------------------------------------------------

enum class OrganizerDecisionSource(val arabicLabel: String) {
    LOCAL_NAME("اسم محلي متسق"),
    LOCAL_KNOWN_FOLDER("مجلد معروف"),
    LEARNED_RULE("قاعدة تعلّمها من تصحيحك"),
    CACHE("كاش قرار سابق"),
    GEMINI_REPRESENTATIVE("ممثل عنقود عبر Gemini"),
    UNASSIGNED_DOUBT("مشكوك — غير مصنّف"),
    MANUAL_FOLDER("مجلد يدوي محفوظ")
}

data class OrganizerDecision(
    val itemId: String,
    val personName: String,
    val confidence: Float,
    val source: OrganizerDecisionSource,
    val reason: String,
    val clusterId: String,
    val usedAudioSample: Boolean = false
)

/** قرار محفوظ في الكاش بمفتاح بصمة بيانات الممثل + المرشح. */
data class CachedOrganizerDecision(
    val personName: String,
    val confidence: Float,
    val reason: String,
    val decidedAtMs: Long
)

/**
 * عنقود مخطط: مقاطع يُتوقع أنها لشخص واحد بإشارة محلية،
 * ممثلها وحده يذهب إلى Gemini عند الحاجة. [localDecisionName]
 * غير فارغ = إسناد محلي بثقة عالية لا طلب له.
 */
data class OrganizerClusterPlan(
    val id: String,
    val itemIds: List<String>,
    val representativeId: String,
    val candidateName: String,
    val candidateKey: String,
    val nameSource: ArtistNameSource,
    val needsGemini: Boolean,
    val wantSample: Boolean,
    val localDecisionName: String = "",
    val localSource: OrganizerDecisionSource? = null,
    val confidence: Float = 0f,
    val reason: String = "",
    val fingerprint: String = "",
    /** قاعدة التعلّم الحاسمة لهذا العنقود إن وُجدت (سجل/عداد). */
    val learnedRuleId: String = "",
    /** شخص رفض علي إسناد المشابه إليه — جواب Gemini به يُرفض. */
    val rejectedTargetName: String = ""
)

data class OrganizerPlan(
    val clusters: List<OrganizerClusterPlan>,
    val totalItems: Int
) {
    val localClusters: List<OrganizerClusterPlan> get() = clusters.filter { !it.needsGemini }
    val geminiClusters: List<OrganizerClusterPlan> get() = clusters.filter { it.needsGemini }
    val localItems: Int get() = localClusters.sumOf { it.itemIds.size }
    val geminiItems: Int get() = geminiClusters.sumOf { it.itemIds.size }
}

/** بصمة بيانات وصفية ثابتة لعنصر (أساس مفتاح الكاش). */
fun organizerItemFingerprint(item: MediaItemData): String {
    val raw = listOf(
        normalizePersonName(item.manualTitle ?: item.title),
        canonicalPersonKey(item.manualArtist ?: item.artist),
        canonicalPersonKey(item.sourceChannel),
        normalizePersonName(item.folderPath.substringAfterLast('/')),
        (item.durationMs / 1000L).toString()
    ).joinToString("|")
    return sha256Hex(raw)
}

private fun sha256Hex(text: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
        .take(32)

private data class ItemSignals(
    val item: MediaItemData,
    val displayName: String,
    val nameSource: ArtistNameSource,
    val nameKey: String,
    val channelKey: String,
    val embedding: FloatArray?,
    val quality: Float
)

private fun signalsOf(
    item: MediaItemData,
    voiceprints: Map<String, TrackVoiceprint>
): ItemSignals {
    val manual = item.manualArtist?.trim().orEmpty()
    val (resolved, resolvedSource) = resolveArtistName(item)
    val display: String
    val source: ArtistNameSource
    if (manual.isNotBlank() && canonicalPersonKey(manual).isNotBlank()) {
        display = manual
        source = ArtistNameSource.MANUAL
    } else {
        display = resolved
        source = resolvedSource
    }
    val print = voiceprints[personTrackKey(item)]
    val embedding = print?.embedding?.takeIf { emb ->
        emb.isNotEmpty() && emb.all { it.isFinite() } && emb.any { it != 0f }
    }
    return ItemSignals(
        item = item,
        displayName = display,
        nameSource = source,
        nameKey = canonicalPersonKey(display),
        channelKey = canonicalPersonKey(item.sourceChannel),
        embedding = embedding,
        quality = print?.quality ?: 0f
    )
}

/** ممثل العنقود: أعلى جودة بصمة، ثم مصدر اسم أقوى، ثم الأطول. */
private fun representativeOf(members: List<ItemSignals>): ItemSignals =
    members.maxWithOrNull(
        compareBy<ItemSignals>(
            { if (it.embedding != null) it.quality else -1f },
            {
                when (it.nameSource) {
                    ArtistNameSource.MANUAL -> 4
                    ArtistNameSource.METADATA -> 3
                    ArtistNameSource.FOLDER -> 2
                    ArtistNameSource.FILE_NAME -> 1
                    ArtistNameSource.UNKNOWN -> 0
                }
            },
            { it.item.durationMs }
        )
    ) ?: members.first()

/** مركز عنقود بصمات (متوسط مطبَّع)؛ فارغ إن لا بصمات. */
private fun centroidOf(members: List<ItemSignals>): FloatArray? {
    val embedded = members.mapNotNull { it.embedding }
    if (embedded.isEmpty()) return null
    val dim = embedded.first().size
    val sum = FloatArray(dim)
    for (emb in embedded) {
        if (emb.size != dim) continue
        val normalized = l2Normalize(emb)
        for (i in 0 until dim) sum[i] += normalized[i]
    }
    return l2Normalize(sum)
}

/**
 * يخطط عناقيد الفرز محلياً. [knownFolderNames] أسماء مجلدات
 * قائمة، [existingAssignments] إسناد حالي (عنصر ← مجلد) لتخطي
 * المصنَّف بثقة عالية، [manualAssignments] عناصر مجلدات يدوية
 * لا تُمسّ، [cache] قرارات سابقة بمفتاح بصمة العنقود.
 */
fun planOrganizerClusters(
    items: List<MediaItemData>,
    voiceprints: Map<String, TrackVoiceprint> = emptyMap(),
    knownFolderNames: List<String> = emptyList(),
    existingAssignments: Map<String, String> = emptyMap(),
    manualAssignments: Map<String, String> = emptyMap(),
    cache: Map<String, CachedOrganizerDecision> = emptyMap(),
    learnedRules: List<OrganizerLearnedRule> = emptyList()
): OrganizerPlan {
    val knownByKey = knownFolderNames
        .filter { it != AI_UNASSIGNED_FOLDER_NAME }
        .associateBy { canonicalPersonKey(it) }
        .filterKeys { it.isNotBlank() }
    val signals = items
        .filter { it.id !in manualAssignments }
        .map { signalsOf(it, voiceprints) }

    val clusters = mutableListOf<OrganizerClusterPlan>()
    var clusterSeq = 0
    fun nextId(): String = "c${clusterSeq++}"

    fun fingerprintFor(rep: ItemSignals, candidateKey: String): String =
        sha256Hex("${organizerItemFingerprint(rep.item)}|$candidateKey")

    fun addCluster(
        members: List<ItemSignals>,
        candidateName: String,
        candidateKey: String,
        source: ArtistNameSource,
        needsGemini: Boolean,
        wantSample: Boolean,
        localName: String = "",
        localSource: OrganizerDecisionSource? = null,
        confidence: Float = 0f,
        reason: String = "",
        learnedRuleId: String = "",
        rejectedTargetName: String = ""
    ) {
        if (members.isEmpty()) return
        val rep = representativeOf(members)
        clusters += OrganizerClusterPlan(
            id = nextId(),
            itemIds = members.map { it.item.id },
            representativeId = rep.item.id,
            candidateName = candidateName,
            candidateKey = candidateKey,
            nameSource = source,
            needsGemini = needsGemini,
            wantSample = wantSample,
            localDecisionName = localName,
            localSource = localSource,
            confidence = confidence,
            reason = reason,
            fingerprint = fingerprintFor(rep, candidateKey),
            learnedRuleId = learnedRuleId,
            rejectedTargetName = rejectedTargetName
        )
    }

    /** قرار محلي/كاش/مجلد معروف لعنقود مرشح، أو null لحاجة Gemini. */
    fun localDecisionFor(
        members: List<ItemSignals>,
        candidateName: String,
        candidateKey: String,
        source: ArtistNameSource
    ): Triple<String, OrganizerDecisionSource, Float>? {
        val rep = representativeOf(members)
        cache[fingerprintFor(rep, candidateKey)]?.let { cached ->
            if (cached.confidence >= ORGANIZER_GEMINI_CONFIRM_CONFIDENCE &&
                cached.personName != AI_UNASSIGNED_FOLDER_NAME
            ) {
                return Triple(
                    canonicalPersonDisplayName(cached.personName, knownFolderNames),
                    OrganizerDecisionSource.CACHE,
                    cached.confidence
                )
            }
        }
        knownByKey[candidateKey]?.let { known ->
            return Triple(known, OrganizerDecisionSource.LOCAL_KNOWN_FOLDER, 0.95f)
        }
        // مصنَّف أصلاً في مجلد يطابق المرشح: تخطَّ بثقة عالية.
        val alreadyThere = members.count { member ->
            existingAssignments[member.item.id]?.let { folder ->
                folder != AI_UNASSIGNED_FOLDER_NAME &&
                    canonicalPersonKey(folder) == candidateKey
            } == true
        }
        if (members.isNotEmpty() && alreadyThere == members.size) {
            val folder = existingAssignments[members.first().item.id].orEmpty()
            return Triple(folder, OrganizerDecisionSource.LOCAL_KNOWN_FOLDER, 0.94f)
        }
        val strongCount = members.count {
            it.nameSource == ArtistNameSource.METADATA ||
                it.nameSource == ArtistNameSource.MANUAL
        }
        val channelConflict = members.any {
            it.channelKey.isNotBlank() && candidateKey.isNotBlank() &&
                it.channelKey != candidateKey
        }
        val channelAgrees = members.any {
            it.channelKey.isNotBlank() && it.channelKey == candidateKey
        }
        return when {
            source == ArtistNameSource.MANUAL ->
                Triple(candidateName, OrganizerDecisionSource.LOCAL_NAME, 0.97f)
            strongCount * 2 >= members.size && !channelConflict ->
                Triple(candidateName, OrganizerDecisionSource.LOCAL_NAME, 0.92f)
            source == ArtistNameSource.FOLDER && channelAgrees && !channelConflict ->
                Triple(candidateName, OrganizerDecisionSource.LOCAL_NAME, 0.88f)
            else -> null
        }
    }

    // ---- قواعد تعلّم من تصحيحات علي: قبل أي تجميع/طلب ----
    // إسناد حاسم يُحسم محلياً بلا سؤال؛ رفض/تعارض يذهب
    // للتحقق بممثل ولا يقبل الشخص المرفوض. مجلد يدوي
    // مستبعَد أصلاً من signals فلا تمسّه قاعدة.
    var remainingSignals = signals
    if (learnedRules.isNotEmpty()) {
        val assignGroups = linkedMapOf<String, MutableList<ItemSignals>>()
        val assignVerdicts = mutableMapOf<String, LearnedRuleVerdict.Assign>()
        val verifyGroups = linkedMapOf<String, MutableList<ItemSignals>>()
        val verifyMeta = mutableMapOf<String, Pair<String, String>>()
        val untouched = mutableListOf<ItemSignals>()
        for (signal in signals) {
            val verdict = evaluateLearnedRules(
                learnedRules,
                LearnedItemSignals(
                    nameKey = signal.nameKey,
                    channelKey = learnedChannelKey(
                        signal.item.sourceChannel
                    ),
                    embedding = signal.embedding
                )
            )
            when (verdict) {
                is LearnedRuleVerdict.Assign -> {
                    val key = "${verdict.rule.id}|${verdict.rule.targetKey}"
                    assignGroups.getOrPut(key) { mutableListOf() } += signal
                    assignVerdicts[key] = verdict
                }
                is LearnedRuleVerdict.Reject -> {
                    val key = "reject|${verdict.rule.id}"
                    verifyGroups.getOrPut(key) { mutableListOf() } += signal
                    verifyMeta[key] = verdict.rejectedName to
                        "رفضتَ إسناد المشابه إلى «${verdict.rejectedName}» " +
                        "سابقاً — تحقق بالممثل: ${verdict.rule.reason}"
                }
                is LearnedRuleVerdict.Conflict -> {
                    val key = "conflict|" +
                        verdict.rules.map { it.id }.sorted().joinToString(",")
                    verifyGroups.getOrPut(key) { mutableListOf() } += signal
                    verifyMeta[key] = "" to
                        "قواعد تعلّم متعارضة على المشابه — لا حسم تلقائي، تحقق بالممثل"
                }
                LearnedRuleVerdict.None -> untouched += signal
            }
        }
        for ((key, members) in assignGroups) {
            val verdict = assignVerdicts.getValue(key)
            val display = canonicalPersonDisplayName(
                verdict.targetName, knownFolderNames
            )
            addCluster(
                members = members,
                candidateName = display,
                candidateKey = canonicalPersonKey(display),
                source = ArtistNameSource.MANUAL,
                needsGemini = false,
                wantSample = false,
                localName = display,
                localSource = OrganizerDecisionSource.LEARNED_RULE,
                confidence = 0.98f,
                reason = "قاعدة من تصحيحك: ${verdict.rule.reason}",
                learnedRuleId = verdict.rule.id
            )
        }
        for ((key, members) in verifyGroups) {
            val (rejectedName, reason) = verifyMeta.getValue(key)
            addCluster(
                members = members,
                candidateName = "",
                candidateKey = "",
                source = ArtistNameSource.UNKNOWN,
                needsGemini = true,
                wantSample = true,
                reason = reason,
                rejectedTargetName = rejectedName
            )
        }
        remainingSignals = untouched
    }

    // ---- مجموعات الاسم/القناة ----
    val grouped = remainingSignals.groupBy { signal ->
        when {
            signal.nameKey.isNotBlank() -> "n:${signal.nameKey}"
            signal.channelKey.isNotBlank() -> "c:${signal.channelKey}"
            else -> ""
        }
    }
    val unnamed = grouped[""].orEmpty()

    for ((groupKey, members) in grouped) {
        if (groupKey.isEmpty()) continue
        val isChannelOnly = groupKey.startsWith("c:")
        val candidateKey = groupKey.substring(2)
        val candidateName = if (isChannelOnly) {
            canonicalPersonDisplayName(
                members.firstOrNull { it.item.sourceChannel.isNotBlank() }
                    ?.item?.sourceChannel.orEmpty(),
                knownFolderNames
            )
        } else {
            // أنظف صيغة عرض بين الأعضاء (الأقصر غالباً بلا لقب).
            val variants = members.map { it.displayName }
                .filter { it.isNotBlank() }.distinct()
            canonicalPersonDisplayName(
                variants.minByOrNull { it.length } ?: candidateKey,
                knownFolderNames
            )
        }
        val strongestSource = members.maxByOrNull {
            when (it.nameSource) {
                ArtistNameSource.MANUAL -> 4
                ArtistNameSource.METADATA -> 3
                ArtistNameSource.FOLDER -> 2
                ArtistNameSource.FILE_NAME -> 1
                ArtistNameSource.UNKNOWN -> 0
            }
        }?.nameSource ?: ArtistNameSource.UNKNOWN

        // انقسام أصوات داخل اسم واحد: لا دمج صامتاً.
        val embedded = members.filter {
            it.embedding != null && it.quality >= VOICE_SUGGEST_MIN_QUALITY
        }
        var split = false
        if (embedded.size >= 4) {
            val prints = embedded.map {
                TrackVoiceprint(personTrackKey(it.item), it.embedding, it.quality)
            }
            val subClusters = clusterVoiceprints(prints, ORGANIZER_VOICE_SPLIT_LINKAGE)
                .filter { it.size >= 2 }
            if (subClusters.size >= 2) {
                val byKey = embedded.associateBy { personTrackKey(it.item) }
                val centroids = subClusters.mapNotNull { keys ->
                    centroidOf(keys.mapNotNull { byKey[it] })
                }
                var minCosine = 1f
                for (i in centroids.indices) {
                    for (j in i + 1 until centroids.size) {
                        minCosine = minOf(
                            minCosine,
                            cosineSimilarity(centroids[i], centroids[j])
                        )
                    }
                }
                if (minCosine < ORGANIZER_VOICE_DIFFERENT_CENTROID) {
                    split = true
                    val assignedKeys = mutableSetOf<String>()
                    for (keys in subClusters) {
                        val subMembers = keys.mapNotNull { byKey[it] }
                        assignedKeys += keys
                        addCluster(
                            members = subMembers,
                            candidateName = candidateName,
                            candidateKey = candidateKey,
                            source = strongestSource,
                            needsGemini = true,
                            wantSample = true,
                            reason = "اسم واحد وأصوات مختلفة — تحقق بالممثل"
                        )
                    }
                    val rest = members.filter {
                        personTrackKey(it.item) !in assignedKeys
                    }
                    if (rest.isNotEmpty()) {
                        addCluster(
                            members = rest,
                            candidateName = candidateName,
                            candidateKey = candidateKey,
                            source = strongestSource,
                            needsGemini = true,
                            wantSample = true,
                            reason = "اسم منقسم الأصوات — لا إلحاق بلا تحقق"
                        )
                    }
                }
            }
        }
        if (split) continue

        if (isChannelOnly) {
            // قناة وحدها قد تكون مجمّعة لأشخاص: ممثل واحد يسأل.
            val local = localDecisionFor(members, candidateName, candidateKey, strongestSource)
            if (local != null && local.second != OrganizerDecisionSource.LOCAL_NAME) {
                addCluster(
                    members, candidateName, candidateKey, strongestSource,
                    needsGemini = false, wantSample = false,
                    localName = local.first, localSource = local.second,
                    confidence = local.third, reason = "قناة معروفة المجلد/الكاش"
                )
            } else {
                addCluster(
                    members, candidateName, candidateKey, strongestSource,
                    needsGemini = true, wantSample = true,
                    reason = "قناة فقط — تحقق من صاحبها بالممثل"
                )
            }
            continue
        }

        val local = localDecisionFor(members, candidateName, candidateKey, strongestSource)
        if (local != null) {
            addCluster(
                members, candidateName, candidateKey, strongestSource,
                needsGemini = false, wantSample = false,
                localName = local.first, localSource = local.second,
                confidence = local.third,
                reason = when (local.second) {
                    OrganizerDecisionSource.CACHE -> "قرار سابق لنفس بصمة البيانات"
                    OrganizerDecisionSource.LOCAL_KNOWN_FOLDER -> "يطابق مجلداً معروفاً"
                    else -> "اسم وسمٍ متسق بلا تعارض قناة/صوت"
                }
            )
        } else {
            addCluster(
                members, candidateName, candidateKey, strongestSource,
                needsGemini = true,
                wantSample = strongestSource == ArtistNameSource.FILE_NAME,
                reason = "اسم من مصدر أضعف — تأكيد بالممثل"
            )
        }
    }

    // ---- بلا اسم ولا قناة: عناقيد بصمة، والمفرد وحده ----
    val unnamedEmbedded = unnamed.filter {
        it.embedding != null && it.quality >= VOICE_SUGGEST_MIN_QUALITY
    }
    val unnamedRest = unnamed.filterNot { it in unnamedEmbedded }
    if (unnamedEmbedded.isNotEmpty()) {
        val prints = unnamedEmbedded.map {
            TrackVoiceprint(personTrackKey(it.item), it.embedding, it.quality)
        }
        val byKey = unnamedEmbedded.associateBy { personTrackKey(it.item) }
        for (keys in clusterVoiceprints(prints, ORGANIZER_VOICE_SPLIT_LINKAGE)) {
            val members = keys.mapNotNull { byKey[it] }
            if (members.isEmpty()) continue
            // كاش بممثل العنقود قد يحسمه بلا طلب جديد.
            val rep = representativeOf(members)
            val cached = cache[fingerprintFor(rep, "")]
            if (cached != null &&
                cached.confidence >= ORGANIZER_GEMINI_CONFIRM_CONFIDENCE &&
                cached.personName != AI_UNASSIGNED_FOLDER_NAME
            ) {
                addCluster(
                    members, "", "", ArtistNameSource.UNKNOWN,
                    needsGemini = false, wantSample = false,
                    localName = canonicalPersonDisplayName(
                        cached.personName, knownFolderNames
                    ),
                    localSource = OrganizerDecisionSource.CACHE,
                    confidence = cached.confidence,
                    reason = "قرار سابق لنفس بصمة البيانات"
                )
            } else {
                addCluster(
                    members, "", "", ArtistNameSource.UNKNOWN,
                    needsGemini = true, wantSample = true,
                    reason = if (members.size > 1) {
                        "عنقود بصمة صوت بلا اسم — ممثل واحد"
                    } else {
                        "بلا اسم — تحقق بالممثل"
                    }
                )
            }
        }
    }
    for (member in unnamedRest) {
        val rep = member
        val cached = cache[fingerprintFor(rep, "")]
        if (cached != null &&
            cached.confidence >= ORGANIZER_GEMINI_CONFIRM_CONFIDENCE &&
            cached.personName != AI_UNASSIGNED_FOLDER_NAME
        ) {
            addCluster(
                listOf(member), "", "", ArtistNameSource.UNKNOWN,
                needsGemini = false, wantSample = false,
                localName = canonicalPersonDisplayName(
                    cached.personName, knownFolderNames
                ),
                localSource = OrganizerDecisionSource.CACHE,
                confidence = cached.confidence,
                reason = "قرار سابق لنفس بصمة البيانات"
            )
        } else {
            addCluster(
                listOf(member), "", "", ArtistNameSource.UNKNOWN,
                needsGemini = true, wantSample = true,
                reason = "بلا اسم ولا بصمة — بيانات وصفية للممثل"
            )
        }
    }

    // الأكبر أولاً: تقدم سريع ملموس وETA أصدق.
    val ordered = clusters.sortedByDescending { it.itemIds.size }
    return OrganizerPlan(clusters = ordered, totalItems = signals.size)
}

/** قرارات العناقيد المحلية جاهزة للإسناد فوراً. */
fun localDecisionsOf(plan: OrganizerPlan): List<OrganizerDecision> =
    plan.localClusters.flatMap { cluster ->
        cluster.itemIds.map { itemId ->
            OrganizerDecision(
                itemId = itemId,
                personName = cluster.localDecisionName
                    .ifBlank { AI_UNASSIGNED_FOLDER_NAME },
                confidence = cluster.confidence,
                source = cluster.localSource
                    ?: OrganizerDecisionSource.UNASSIGNED_DOUBT,
                reason = cluster.reason,
                clusterId = cluster.id
            )
        }
    }

/**
 * قبول/رفض جواب النموذج عن ممثل عنقود بعتبات محافظة.
 * مشكوك = «غير مصنّف» بسبب مسجل، لا اسم مخمَّن.
 */
fun decisionsFromGeminiEntry(
    cluster: OrganizerClusterPlan,
    entry: AudioClassificationEntry?,
    knownFolderNames: List<String>
): List<OrganizerDecision> {
    fun doubt(reason: String, confidence: Float): List<OrganizerDecision> =
        cluster.itemIds.map { itemId ->
            OrganizerDecision(
                itemId = itemId,
                personName = AI_UNASSIGNED_FOLDER_NAME,
                confidence = confidence,
                source = OrganizerDecisionSource.UNASSIGNED_DOUBT,
                reason = reason,
                clusterId = cluster.id,
                usedAudioSample = entry?.usedAudioSample == true
            )
        }
    if (entry == null) {
        return doubt("لم يرد النموذج عن ممثل العنقود", 0f)
    }
    val display = canonicalPersonDisplayName(
        entry.personName,
        knownFolderNames + listOf(cluster.candidateName)
    )
    if (display == AI_UNASSIGNED_FOLDER_NAME) {
        return doubt(
            entry.reason.ifBlank { "النموذج غير متأكد من المتحدث" },
            entry.confidence
        )
    }
    // رفض علي الصريح يعلو على جواب النموذج: لا إسناد
    // للمشابه إلى الشخص المرفوض مهما قال Gemini.
    if (cluster.rejectedTargetName.isNotBlank() &&
        canonicalPersonKey(display) ==
        canonicalPersonKey(cluster.rejectedTargetName)
    ) {
        return doubt(
            "رفضتَ إسناد المشابه إلى «${cluster.rejectedTargetName}» " +
                "سابقاً — بقي غير مصنّف رغم جواب النموذج",
            entry.confidence
        )
    }
    val confirmsCandidate = cluster.candidateKey.isNotBlank() &&
        canonicalPersonKey(display) == cluster.candidateKey
    val threshold = if (confirmsCandidate) {
        ORGANIZER_GEMINI_CONFIRM_CONFIDENCE
    } else {
        ORGANIZER_GEMINI_ACCEPT_CONFIDENCE
    }
    if (entry.confidence < threshold) {
        return doubt(
            "ثقة النموذج ${"%.2f".format(Locale.ROOT, entry.confidence)} " +
                "دون عتبة القبول — بقي غير مصنّف",
            entry.confidence
        )
    }
    return cluster.itemIds.map { itemId ->
        OrganizerDecision(
            itemId = itemId,
            personName = display,
            confidence = entry.confidence,
            source = OrganizerDecisionSource.GEMINI_REPRESENTATIVE,
            reason = entry.reason.ifBlank {
                if (confirmsCandidate) "أكّد النموذج اسم المرشح بالممثل"
                else "عرّف النموذج المتحدث من ممثل العنقود"
            },
            clusterId = cluster.id,
            usedAudioSample = entry.usedAudioSample
        )
    }
}

// --------------------------------------------------------------------
// حالة مهمة قابلة للاستئناف
// --------------------------------------------------------------------

enum class OrganizerJobStatus { RUNNING, PAUSED, CANCELLED, DONE, FAILED }
enum class OrganizerClusterStatus { PENDING, DONE, FAILED }

data class OrganizerClusterState(
    val plan: OrganizerClusterPlan,
    val status: OrganizerClusterStatus = OrganizerClusterStatus.PENDING,
    val decidedName: String = "",
    val confidence: Float = 0f,
    val source: OrganizerDecisionSource? = null,
    val reason: String = "",
    val attempts: Int = 0,
    val usedAudioSample: Boolean = false
)

data class OrganizerJobState(
    val id: String,
    val status: OrganizerJobStatus,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val useSamples: Boolean,
    val totalItems: Int,
    val clusters: List<OrganizerClusterState>,
    val geminiRequestsDone: Int = 0,
    val decisions: List<OrganizerDecision> = emptyList()
) {
    val processedItems: Int
        get() = clusters
            .filter { it.status == OrganizerClusterStatus.DONE }
            .sumOf { it.plan.itemIds.size }
    val remainingItems: Int get() = (totalItems - processedItems).coerceAtLeast(0)
    val pendingGeminiClusters: Int
        get() = clusters.count {
            it.plan.needsGemini && it.status != OrganizerClusterStatus.DONE
        }
    val failedClusters: Int
        get() = clusters.count { it.status == OrganizerClusterStatus.FAILED }
    val isResumable: Boolean
        get() = status == OrganizerJobStatus.PAUSED ||
            status == OrganizerJobStatus.RUNNING ||
            (status == OrganizerJobStatus.DONE && failedClusters > 0) ||
            status == OrganizerJobStatus.FAILED
}

fun newOrganizerJob(
    id: String,
    plan: OrganizerPlan,
    useSamples: Boolean,
    nowMs: Long
): OrganizerJobState {
    val localDecisions = localDecisionsOf(plan)
    val clusters = plan.clusters.map { cluster ->
        if (cluster.needsGemini) {
            OrganizerClusterState(plan = cluster)
        } else {
            OrganizerClusterState(
                plan = cluster,
                status = OrganizerClusterStatus.DONE,
                decidedName = cluster.localDecisionName,
                confidence = cluster.confidence,
                source = cluster.localSource,
                reason = cluster.reason
            )
        }
    }
    return OrganizerJobState(
        id = id,
        status = OrganizerJobStatus.RUNNING,
        createdAtMs = nowMs,
        updatedAtMs = nowMs,
        useSamples = useSamples,
        totalItems = plan.totalItems,
        clusters = clusters,
        decisions = localDecisions
    )
}

/** طلب ممثل واحد داخل دفعة Gemini مجمعة. */
data class RepresentativeRequest(
    val clusterId: String,
    val item: MediaItemData,
    val candidateName: String,
    val clusterSize: Int,
    val wantSample: Boolean,
    val reason: String
)

/**
 * تقسيم العناقيد المعلقة إلى طلبات مجمعة: حتى
 * [ORGANIZER_METADATA_BATCH] ممثلاً، لكن لا أكثر من
 * [ORGANIZER_SAMPLE_BATCH] راغبين بعينة في الطلب الواحد
 * (العينات لا تُطلب أصلاً إن لم يوافق المستخدم — 3362).
 */
fun chunkRepresentativeClusters(
    pending: List<OrganizerClusterState>,
    useSamples: Boolean
): List<List<OrganizerClusterState>> {
    val chunks = mutableListOf<List<OrganizerClusterState>>()
    var current = mutableListOf<OrganizerClusterState>()
    var samplesInCurrent = 0
    for (cluster in pending) {
        val wantsSample = useSamples && cluster.plan.wantSample
        val wouldOverflow = current.size >= ORGANIZER_METADATA_BATCH ||
            (wantsSample && samplesInCurrent >= ORGANIZER_SAMPLE_BATCH)
        if (wouldOverflow && current.isNotEmpty()) {
            chunks += current
            current = mutableListOf()
            samplesInCurrent = 0
        }
        current += cluster
        if (wantsSample) samplesInCurrent++
    }
    if (current.isNotEmpty()) chunks += current
    return chunks
}

/** تراجع أسي عند 429/عابر: 2s، 4s، 8s + اهتزاز ثابت صغير. */
fun organizerBackoffMs(attempt: Int): Long {
    val base = 2_000L shl attempt.coerceIn(0, 4)
    val jitter = (attempt * 137L) % 500L
    return base + jitter
}

data class OrganizerRunProgress(
    val job: OrganizerJobState,
    val etaMs: Long?,
    val requestsRemaining: Int
)

/**
 * مشغّل المهمة: طلبات مجمعة بتوازٍ محدود وتباعد بدء وتراجع
 * أسي، إيقاف مؤقت/إلغاء بين الطلبات، وحفظ بعد كل طلب عبر
 * [onUpdate] فلا يضيع منجز عند إغلاق التطبيق. المصنّف
 * المحقون يستلم ممثلين فقط — لا كل ملف أبداً.
 */
suspend fun runOrganizerJob(
    initialJob: OrganizerJobState,
    itemsById: Map<String, MediaItemData>,
    knownFolderNames: List<String>,
    classifyBatch: suspend (List<RepresentativeRequest>) -> List<AudioClassificationEntry>,
    isTransientFailure: (Exception) -> Boolean,
    shouldPause: () -> Boolean = { false },
    onUpdate: suspend (OrganizerRunProgress) -> Unit = {},
    clockMs: () -> Long = { System.currentTimeMillis() },
    delayFn: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
    maxParallel: Int = ORGANIZER_MAX_PARALLEL
): OrganizerJobState {
    var job = initialJob.copy(
        status = OrganizerJobStatus.RUNNING,
        updatedAtMs = clockMs()
    )
    val pending = job.clusters.filter {
        it.plan.needsGemini && it.status != OrganizerClusterStatus.DONE
    }
    if (pending.isEmpty()) {
        job = job.copy(status = OrganizerJobStatus.DONE, updatedAtMs = clockMs())
        onUpdate(OrganizerRunProgress(job, etaMs = 0L, requestsRemaining = 0))
        return job
    }
    val chunks = chunkRepresentativeClusters(pending, job.useSamples)
    val mutex = Mutex()
    val semaphore = Semaphore(maxParallel.coerceAtLeast(1))
    var lastRequestStartMs = 0L
    var emaRequestMs: Double? = null
    var completedChunks = 0
    var pauseRequested = false

    suspend fun publish() {
        val remainingChunks = chunks.size - completedChunks
        val eta = emaRequestMs?.let { ema ->
            (remainingChunks * ema / maxParallel.coerceAtLeast(1)).toLong()
        }
        onUpdate(
            OrganizerRunProgress(
                job = job,
                etaMs = eta,
                requestsRemaining = remainingChunks
            )
        )
    }

    publish()
    coroutineScope {
        val tasks = chunks.map { chunk ->
            async {
                semaphore.withPermit {
                    val shouldStop = mutex.withLock {
                        if (shouldPause()) pauseRequested = true
                        pauseRequested
                    }
                    if (shouldStop) return@withPermit
                    // تباعد بدء الطلبات احتراماً لحد المعدل.
                    val waitMs = mutex.withLock {
                        val now = clockMs()
                        val earliest = lastRequestStartMs + ORGANIZER_MIN_REQUEST_GAP_MS
                        val wait = (earliest - now).coerceAtLeast(0L)
                        lastRequestStartMs = maxOf(now, earliest)
                        wait
                    }
                    if (waitMs > 0) delayFn(waitMs)

                    val requests = chunk.mapNotNull { clusterState ->
                        val item = itemsById[clusterState.plan.representativeId]
                            ?: return@mapNotNull null
                        RepresentativeRequest(
                            clusterId = clusterState.plan.id,
                            item = item,
                            candidateName = clusterState.plan.candidateName,
                            clusterSize = clusterState.plan.itemIds.size,
                            wantSample = job.useSamples && clusterState.plan.wantSample,
                            reason = clusterState.plan.reason
                        )
                    }
                    var attempt = 0
                    var entries: List<AudioClassificationEntry>? = null
                    var failure: Exception? = null
                    while (attempt < ORGANIZER_MAX_ATTEMPTS) {
                        val startedAt = clockMs()
                        try {
                            entries = classifyBatch(requests)
                            failure = null
                            val duration = (clockMs() - startedAt).coerceAtLeast(1L)
                            mutex.withLock {
                                emaRequestMs = emaRequestMs?.let { it * 0.6 + duration * 0.4 }
                                    ?: duration.toDouble()
                            }
                            break
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            failure = e
                            attempt++
                            if (!isTransientFailure(e) ||
                                attempt >= ORGANIZER_MAX_ATTEMPTS
                            ) {
                                break
                            }
                            delayFn(organizerBackoffMs(attempt - 1))
                            if (shouldPause()) {
                                mutex.withLock { pauseRequested = true }
                                break
                            }
                        }
                    }

                    mutex.withLock {
                        completedChunks++
                        val byRepresentative = entries
                            ?.associateBy { it.itemId }
                            .orEmpty()
                        val newDecisions = mutableListOf<OrganizerDecision>()
                        val updatedClusters = job.clusters.map { clusterState ->
                            if (chunk.none { it.plan.id == clusterState.plan.id }) {
                                clusterState
                            } else if (entries == null) {
                                // فشل طلب: يبقى للاستئناف، لا إسناد كاذب.
                                clusterState.copy(
                                    status = OrganizerClusterStatus.FAILED,
                                    attempts = clusterState.attempts + attempt,
                                    // سبب عربي مصنّف، لا رسالة استثناء خام
                                    // (App Check مثلاً بسببه وخطوته).
                                    reason = failure?.let {
                                        organizerErrorInfo(it).arabicMessage
                                    } ?: "فشل طلب Gemini — يُستأنف لاحقاً"
                                )
                            } else {
                                val entry =
                                    byRepresentative[clusterState.plan.representativeId]
                                val decisions = decisionsFromGeminiEntry(
                                    clusterState.plan, entry, knownFolderNames
                                )
                                newDecisions += decisions
                                val first = decisions.firstOrNull()
                                clusterState.copy(
                                    status = OrganizerClusterStatus.DONE,
                                    decidedName = first?.personName.orEmpty(),
                                    confidence = first?.confidence ?: 0f,
                                    source = first?.source,
                                    reason = first?.reason.orEmpty(),
                                    attempts = clusterState.attempts + attempt + 1,
                                    usedAudioSample = entry?.usedAudioSample == true
                                )
                            }
                        }
                        job = job.copy(
                            clusters = updatedClusters,
                            geminiRequestsDone = job.geminiRequestsDone + 1,
                            decisions = (job.decisions + newDecisions)
                                .distinctBy { it.itemId to it.clusterId },
                            updatedAtMs = clockMs()
                        )
                        publish()
                    }
                }
            }
        }
        tasks.awaitAll()
    }

    val stillPending = job.clusters.any {
        it.plan.needsGemini && it.status == OrganizerClusterStatus.PENDING
    }
    job = job.copy(
        status = when {
            pauseRequested && (stillPending || job.failedClusters > 0) ->
                OrganizerJobStatus.PAUSED
            else -> OrganizerJobStatus.DONE
        },
        updatedAtMs = clockMs()
    )
    onUpdate(
        OrganizerRunProgress(
            job = job,
            etaMs = if (job.status == OrganizerJobStatus.DONE) 0L else null,
            requestsRemaining = chunkRepresentativeClusters(
                job.clusters.filter {
                    it.plan.needsGemini &&
                        it.status == OrganizerClusterStatus.PENDING
                },
                job.useSamples
            ).size
        )
    )
    return job
}
