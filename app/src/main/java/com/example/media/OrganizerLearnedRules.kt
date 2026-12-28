package com.example.media

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * ذاكرة قرارات المنظّم (اقتراح وافق عليه علي 2026-12-27:
 * «ذاكرة قرارات المنظّم والتعلم من تصحيحات علي في أسماء
 * الشيوخ ودمجهم» — «نفّذ كل الاقتراحات»).
 *
 * كل تصحيح يدوي — نقل مقطع لشخص آخر، رفض إسناد، تأكيد
 * إسناد، إعادة تسمية مجلد — يُحفَظ قاعدةً محلية بإشارات
 * المقطع لحظة التصحيح (اسم موحَّد/قناة/بصمة صوت محلية)،
 * وتُطبَّق تلقائياً على المشابه في الفرز التالي بلا سؤال
 * ولا طلب Gemini، مع سجل قرارات يعرض السبب وحذف قاعدة
 * من الواجهة. التعلم محلي بالكامل: لا عينات ولا بيانات
 * تُرفع بسبب قاعدة أبداً (موافقة العينات 3362 كما هي).
 *
 * عتبات محافظة — التصحيح لا يدمج أشخاصاً مختلفين لمجرد
 * تشابه:
 * - قاعدة اسم: مفتاح اسم قانوني مطابق حرفياً، وقناة غير
 *   متعارضة، وبصمة غير مناقضة إن وُجدت عند الطرفين.
 * - قاعدة قناة: قناة مطابقة، واسم المقطع فارغ أو هو
 *   الهدف نفسه — قناة مجمّعة لا تلتهم اسماً صريحاً آخر.
 * - قاعدة بصمة: تشابه عالٍ ([LEARNED_VOICE_MATCH_COSINE])
 *   واسم غير متعارض — الصوت وحده لا يدمج اسمين مختلفين.
 * - قاعدتان متعارضتان تطابقان مقطعاً: لا إسناد تلقائي،
 *   يذهب للتحقق بسبب مسجل.
 * - رفض إسناد: لا يُسنَد المشابه لذلك الشخص محلياً ولا
 *   يقبله جواب Gemini — يبقى للتحقق/غير مصنّف.
 */

/** تشابه بصمة أدنى لتطبيق قاعدة صوتية — أعلى بكثير من عتبة التجميع. */
const val LEARNED_VOICE_MATCH_COSINE = 0.65f

/**
 * بصمة مناقضة لقاعدة اسم: دون هذا مركزا صوت مختلفان
 * ([ORGANIZER_VOICE_DIFFERENT_CENTROID]) فلا تُطبَّق قاعدة
 * الاسم على صوت آخر يحمل الاسم نفسه.
 */
const val LEARNED_VOICE_CONFLICT_COSINE = ORGANIZER_VOICE_DIFFERENT_CENTROID

enum class LearnedRuleKind(val arabicLabel: String) {
    /** نقل يدوي لشخص آخر / إعادة تسمية مجلد إليه. */
    ASSIGN("نقل يدوي"),
    /** تأكيد إسناد قائم. */
    CONFIRM("تأكيد إسناد"),
    /** رفض إسناد: ليس هذا الشخص. */
    REJECT("رفض إسناد")
}

/**
 * قاعدة تعلّم واحدة. الإشارات مفاتيح قانونية
 * ([canonicalPersonKey]) لا نصوص خام، والبصمة مركز صوت
 * محلي اختياري لا يغادر الجهاز.
 */
data class OrganizerLearnedRule(
    val id: String,
    val kind: LearnedRuleKind,
    /** الشخص الهدف (أو المرفوض في REJECT) كما يعرضه المجلد. */
    val targetName: String,
    val nameKey: String = "",
    val channelKey: String = "",
    val voiceprint: List<Float> = emptyList(),
    /** سبب بشري يعرض في سجل القرارات. */
    val reason: String,
    val createdAtMs: Long,
    val appliedCount: Int = 0,
    val lastAppliedAtMs: Long = 0L
) {
    val targetKey: String get() = canonicalPersonKey(targetName)

    /** وصف قصير للقاعدة في الواجهة/السجل. */
    val arabicSummary: String
        get() = when (kind) {
            LearnedRuleKind.ASSIGN ->
                "المشابه يُسنَد إلى «$targetName»"
            LearnedRuleKind.CONFIRM ->
                "المشابه مؤكَّد لـ«$targetName»"
            LearnedRuleKind.REJECT ->
                "المشابه ليس «$targetName»"
        }
}

/** إشارات مقطع لمطابقة القواعد — نقية قابلة للاختبار. */
data class LearnedItemSignals(
    val nameKey: String,
    val channelKey: String,
    val embedding: FloatArray? = null
)

/**
 * مفتاح هوية قناة لقواعد التعلّم: تطبيع خفيف يحفظ اسم
 * القناة كما هو — [canonicalPersonKey] يفرّغ القنوات
 * العامة («قناة المحاضرات») لأنه مفتاح شخص لا قناة،
 * وقاعدة قناة تحتاج هوية القناة نفسها.
 */
fun learnedChannelKey(channel: String): String =
    channel.lowercase()
        .replace(Regex("[\\u064B-\\u0652\\u0640]"), "")
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()
        .replace(Regex("\\s+"), " ")

/** إشارات مقطع من بياناته وبصمته المحلية إن وُجدت. */
fun learnedSignalsOf(
    item: MediaItemData,
    voiceprint: TrackVoiceprint? = null
): LearnedItemSignals {
    val manual = item.manualArtist?.trim().orEmpty()
    val display = if (manual.isNotBlank() &&
        canonicalPersonKey(manual).isNotBlank()
    ) {
        manual
    } else {
        resolveArtistName(item).first
    }
    val embedding = voiceprint?.embedding?.takeIf { emb ->
        emb.isNotEmpty() && emb.all { it.isFinite() } && emb.any { it != 0f }
    }
    return LearnedItemSignals(
        nameKey = canonicalPersonKey(display),
        channelKey = learnedChannelKey(item.sourceChannel),
        embedding = embedding
    )
}

/**
 * هل تطابق القاعدة إشارات المقطع بعتبات محافظة؟
 * [forReject] يخفف شرط الاسم قليلاً: رفض «ليس فلاناً»
 * يطابق أيضاً مقطعاً اسمه هو المرفوض نفسه.
 */
fun learnedRuleMatches(
    rule: OrganizerLearnedRule,
    signals: LearnedItemSignals
): Boolean {
    val ruleEmbedding = rule.voiceprint
        .takeIf { it.isNotEmpty() && it.all { v -> v.isFinite() } }
        ?.toFloatArray()
    val cosine = if (ruleEmbedding != null && signals.embedding != null) {
        cosineSimilarity(ruleEmbedding, signals.embedding)
    } else {
        null
    }
    val nameMatches = rule.nameKey.isNotBlank() &&
        signals.nameKey == rule.nameKey
    val channelMatches = rule.channelKey.isNotBlank() &&
        signals.channelKey == rule.channelKey
    val channelConflicts = rule.channelKey.isNotBlank() &&
        signals.channelKey.isNotBlank() &&
        signals.channelKey != rule.channelKey
    val nameConflictsWithTarget = signals.nameKey.isNotBlank() &&
        signals.nameKey != rule.targetKey &&
        signals.nameKey != rule.nameKey

    if (rule.kind == LearnedRuleKind.REJECT) {
        // الرفض يطابق بإشارة قوية واحدة على الأقل، وبصمة
        // مناقضة تنفيه (صوت آخر قد يكون الشخص فعلاً).
        if (cosine != null && cosine < LEARNED_VOICE_CONFLICT_COSINE) {
            return false
        }
        val rejectedNameMatches = signals.nameKey.isNotBlank() &&
            signals.nameKey == rule.targetKey
        return nameMatches || rejectedNameMatches ||
            (channelMatches && !nameConflictsWithTarget) ||
            (cosine != null && cosine >= LEARNED_VOICE_MATCH_COSINE &&
                !nameConflictsWithTarget)
    }

    // إسناد/تأكيد.
    if (nameMatches) {
        if (channelConflicts) return false
        // اسم واحد بصوتين: قاعدة صوت لا تُطبَّق على الصوت الآخر.
        if (cosine != null && cosine < LEARNED_VOICE_CONFLICT_COSINE) {
            return false
        }
        return true
    }
    if (channelMatches) {
        // قناة مجمّعة لا تلتهم اسماً صريحاً لشخص آخر.
        if (nameConflictsWithTarget) return false
        if (cosine != null && cosine < LEARNED_VOICE_CONFLICT_COSINE) {
            return false
        }
        return true
    }
    if (cosine != null && cosine >= LEARNED_VOICE_MATCH_COSINE) {
        // بصمة وحدها لا تدمج اسمين مختلفين أبداً.
        if (nameConflictsWithTarget) return false
        if (channelConflicts) return false
        return true
    }
    return false
}

/** نتيجة تقييم القواعد على مقطع واحد. */
sealed interface LearnedRuleVerdict {
    /** إسناد تلقائي حاسم لشخص واحد. */
    data class Assign(
        val targetName: String,
        val rule: OrganizerLearnedRule
    ) : LearnedRuleVerdict

    /** رفض إسناد لشخص بعينه — لا إسناد محلي ولا قبول Gemini له. */
    data class Reject(
        val rejectedName: String,
        val rule: OrganizerLearnedRule
    ) : LearnedRuleVerdict

    /** قواعد متعارضة — لا حسم تلقائي. */
    data class Conflict(val rules: List<OrganizerLearnedRule>) :
        LearnedRuleVerdict

    data object None : LearnedRuleVerdict
}

/**
 * يحسم قواعد مقطع: رفضٌ يطابق هدفَ إسنادٍ يطابق أيضاً =
 * تعارض (الأحدث لا يفوز صامتاً). إسنادان لشخصين = تعارض.
 * رفض وحده = Reject. إسناد وحده (ولو بقواعد عدة للشخص
 * نفسه) = Assign.
 */
fun evaluateLearnedRules(
    rules: List<OrganizerLearnedRule>,
    signals: LearnedItemSignals
): LearnedRuleVerdict {
    if (rules.isEmpty()) return LearnedRuleVerdict.None
    val matching = rules.filter { learnedRuleMatches(it, signals) }
    if (matching.isEmpty()) return LearnedRuleVerdict.None
    val assigns = matching.filter { it.kind != LearnedRuleKind.REJECT }
    val rejects = matching.filter { it.kind == LearnedRuleKind.REJECT }
    val assignTargets = assigns.map { it.targetKey }.distinct()
    if (assignTargets.size > 1) return LearnedRuleVerdict.Conflict(matching)
    if (assigns.isNotEmpty()) {
        val targetKey = assignTargets.single()
        if (rejects.any { it.targetKey == targetKey }) {
            return LearnedRuleVerdict.Conflict(matching)
        }
        return LearnedRuleVerdict.Assign(
            targetName = assigns.first().targetName,
            rule = assigns.first()
        )
    }
    return LearnedRuleVerdict.Reject(
        rejectedName = rejects.first().targetName,
        rule = rejects.first()
    )
}

/**
 * يبني قاعدة من تصحيح يدوي على مقطع. يعيد null إن لم
 * تحمل الإشارات أي إشارة قابلة للتعميم (لا اسم ولا قناة
 * ولا بصمة) أو الهدف فارغ/غير مصنّف — تصحيح بلا إشارة
 * يبقى نقلاً للمقطع وحده، لا قاعدة تخمّن.
 */
fun learnedRuleFromCorrection(
    kind: LearnedRuleKind,
    targetName: String,
    signals: LearnedItemSignals,
    reason: String,
    nowMs: Long,
    id: String = UUID.randomUUID().toString()
): OrganizerLearnedRule? {
    val target = normalizeAiFolderName(targetName)
    if (target == AI_UNASSIGNED_FOLDER_NAME) return null
    val embedding = signals.embedding
        ?.takeIf { it.isNotEmpty() && it.all { v -> v.isFinite() } }
    if (signals.nameKey.isBlank() && signals.channelKey.isBlank() &&
        embedding == null
    ) {
        return null
    }
    return OrganizerLearnedRule(
        id = id,
        kind = kind,
        targetName = target,
        nameKey = signals.nameKey,
        channelKey = signals.channelKey,
        voiceprint = embedding?.let { l2Normalize(it).toList() }
            ?: emptyList(),
        reason = reason,
        createdAtMs = nowMs
    )
}

/**
 * يدمج قاعدة جديدة: قاعدة مطابقة الإشارات والنوع والهدف
 * تُحدَّث (سبب/وقت أحدث) بدل تكرارها، وقاعدة معاكسة
 * بنفس الإشارات تماماً تُستبدل — آخر تصحيح صريح من علي
 * على نفس الإشارة هو قصده، والتعارض يبقى لما اختلفت
 * إشاراته. السقف [MAX_LEARNED_RULES] للأحدث.
 */
fun mergeLearnedRule(
    existing: List<OrganizerLearnedRule>,
    newRule: OrganizerLearnedRule
): List<OrganizerLearnedRule> {
    fun sameSignals(rule: OrganizerLearnedRule): Boolean =
        rule.nameKey == newRule.nameKey &&
            rule.channelKey == newRule.channelKey &&
            (rule.voiceprint.isEmpty() == newRule.voiceprint.isEmpty())
    val kept = existing.filterNot { rule ->
        sameSignals(rule) && rule.targetKey == newRule.targetKey
    }
    return (listOf(newRule) + kept)
        .sortedByDescending { it.createdAtMs }
        .take(MAX_LEARNED_RULES)
}

const val MAX_LEARNED_RULES = 500
const val MAX_LEARNED_LOG_ENTRIES = 200

/** سطر سجل قرارات التعلم: قاعدة وُلدت/طُبّقت/حُذفت وسببها. */
data class LearnedDecisionLogEntry(
    val atMs: Long,
    val text: String
)

/**
 * مخزن القواعد وسجلها محلياً (SharedPreferences كسائر
 * مخازن المنظّم — لا تغيير مخطط Room، ولا مغادرة للجهاز).
 */
class OrganizerLearnedRuleStore(context: Context) {
    private val prefs =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadRules(): List<OrganizerLearnedRule> {
        val raw = prefs.getString(KEY_RULES, null) ?: return emptyList()
        return runCatching { decodeLearnedRules(raw) }
            .getOrDefault(emptyList())
    }

    fun saveRules(rules: List<OrganizerLearnedRule>) {
        prefs.edit()
            .putString(KEY_RULES, encodeLearnedRules(rules))
            .commit()
    }

    /** يحفظ قاعدة من تصحيح ويسجل سببها؛ يعيد القائمة الجديدة. */
    fun recordCorrection(
        rule: OrganizerLearnedRule
    ): List<OrganizerLearnedRule> {
        val merged = mergeLearnedRule(loadRules(), rule)
        saveRules(merged)
        appendLog(
            LearnedDecisionLogEntry(
                atMs = rule.createdAtMs,
                text = "${rule.kind.arabicLabel}: ${rule.arabicSummary} — ${rule.reason}"
            )
        )
        return merged
    }

    /** حذف قاعدة بطلب صريح؛ يعيد القائمة الجديدة. */
    fun deleteRule(ruleId: String, nowMs: Long): List<OrganizerLearnedRule> {
        val current = loadRules()
        val removed = current.firstOrNull { it.id == ruleId }
        val kept = current.filterNot { it.id == ruleId }
        if (removed != null) {
            saveRules(kept)
            appendLog(
                LearnedDecisionLogEntry(
                    atMs = nowMs,
                    text = "حُذفت قاعدة: ${removed.arabicSummary}"
                )
            )
        }
        return kept
    }

    /**
     * يسجل تطبيق قواعد في فرز (عداد لكل قاعدة + سطر سجل
     * واحد مجمع لا سطر لكل مقطع).
     */
    fun recordApplications(
        appliedRuleIds: List<String>,
        itemCount: Int,
        nowMs: Long
    ) {
        if (appliedRuleIds.isEmpty() || itemCount <= 0) return
        val counts = appliedRuleIds.groupingBy { it }.eachCount()
        val updated = loadRules().map { rule ->
            val extra = counts[rule.id] ?: return@map rule
            rule.copy(
                appliedCount = rule.appliedCount + extra,
                lastAppliedAtMs = nowMs
            )
        }
        saveRules(updated)
        appendLog(
            LearnedDecisionLogEntry(
                atMs = nowMs,
                text = "طُبّقت قواعد تعلّم على $itemCount مقطعاً بلا سؤال"
            )
        )
    }

    fun loadLog(): List<LearnedDecisionLogEntry> {
        val raw = prefs.getString(KEY_LOG, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val text = obj.optString("text")
                    if (text.isNotBlank()) {
                        add(
                            LearnedDecisionLogEntry(
                                atMs = obj.optLong("atMs", 0L),
                                text = text
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun appendLog(entry: LearnedDecisionLogEntry) {
        val updated = (listOf(entry) + loadLog())
            .take(MAX_LEARNED_LOG_ENTRIES)
        val array = JSONArray()
        for (item in updated) {
            array.put(
                JSONObject()
                    .put("atMs", item.atMs)
                    .put("text", item.text)
            )
        }
        prefs.edit().putString(KEY_LOG, array.toString()).commit()
    }

    companion object {
        private const val PREFS_NAME = "aw_organizer_learned_prefs"
        private const val KEY_RULES = "learned_rules_v1"
        private const val KEY_LOG = "learned_decision_log_v1"
    }
}

/** ترميز القواعد JSON — درز نقي للاختبار. */
internal fun encodeLearnedRules(rules: List<OrganizerLearnedRule>): String {
    val array = JSONArray()
    for (rule in rules) {
        array.put(
            JSONObject()
                .put("id", rule.id)
                .put("kind", rule.kind.name)
                .put("targetName", rule.targetName)
                .put("nameKey", rule.nameKey)
                .put("channelKey", rule.channelKey)
                .put("voiceprint", JSONArray(rule.voiceprint.map { it.toDouble() }))
                .put("reason", rule.reason)
                .put("createdAtMs", rule.createdAtMs)
                .put("appliedCount", rule.appliedCount)
                .put("lastAppliedAtMs", rule.lastAppliedAtMs)
        )
    }
    return array.toString()
}

internal fun decodeLearnedRules(raw: String): List<OrganizerLearnedRule> {
    val array = JSONArray(raw)
    return buildList(array.length()) {
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
            val target = obj.optString("targetName")
                .takeIf { it.isNotBlank() } ?: continue
            val kind = runCatching {
                LearnedRuleKind.valueOf(obj.optString("kind"))
            }.getOrNull() ?: continue
            val voiceArr = obj.optJSONArray("voiceprint") ?: JSONArray()
            val voiceprint = buildList(voiceArr.length()) {
                for (j in 0 until voiceArr.length()) {
                    val value = voiceArr.optDouble(j, Double.NaN)
                    if (value.isFinite()) add(value.toFloat())
                }
            }
            add(
                OrganizerLearnedRule(
                    id = id,
                    kind = kind,
                    targetName = target,
                    nameKey = obj.optString("nameKey"),
                    channelKey = obj.optString("channelKey"),
                    voiceprint = voiceprint,
                    reason = obj.optString("reason"),
                    createdAtMs = obj.optLong("createdAtMs", 0L),
                    appliedCount = obj.optInt("appliedCount", 0),
                    lastAppliedAtMs = obj.optLong("lastAppliedAtMs", 0L)
                )
            )
        }
    }
}
