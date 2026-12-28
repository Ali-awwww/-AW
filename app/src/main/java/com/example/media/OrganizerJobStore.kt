package com.example.media

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * حفظ حالة مهمة فرز المنظّم واسعة النطاق: المهمة نفسها (عناقيد
 * وحالاتها وقراراتها) لقطةَ مجلدات ما قبل الفرز للتراجع عن
 * الدفعة كاملة، وكاش قرارات ببصمة بيانات الممثل. كل حفظ
 * كتابة واحدة متزامنة (commit) بعد كل طلب Gemini، فإغلاق
 * التطبيق أو موت العملية لا يعيد المنجز ولا يفقد القرارات.
 * SharedPreferences كسائر مخازن المنظّم — لا تغيير مخطط Room.
 */
class OrganizerJobStore(context: Context) {
    private val prefs =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveJob(job: OrganizerJobState, foldersBefore: List<AiPersonFolder>) {
        val root = JSONObject()
            .put("job", encodeJob(job))
            .put("foldersBefore", encodeFolders(foldersBefore))
        prefs.edit().putString(KEY_JOB, root.toString()).commit()
    }

    /** المهمة المحفوظة ولقطة ما قبلها، أو null إن لا مهمة. */
    fun loadJob(): Pair<OrganizerJobState, List<AiPersonFolder>>? {
        val raw = prefs.getString(KEY_JOB, null) ?: return null
        return runCatching {
            val root = JSONObject(raw)
            val job = decodeJob(root.getJSONObject("job"))
            val folders = decodeFolders(root.optJSONArray("foldersBefore"))
            job to folders
        }.getOrNull()
    }

    fun clearJob() {
        prefs.edit().remove(KEY_JOB).commit()
    }

    /** لقطة ما قبل نقل جماعي للتراجع عن الدفعة كاملة. */
    fun saveBulkMoveUndo(foldersBefore: List<AiPersonFolder>, description: String) {
        val root = JSONObject()
            .put("foldersBefore", encodeFolders(foldersBefore))
            .put("description", description)
        prefs.edit().putString(KEY_BULK_UNDO, root.toString()).commit()
    }

    fun loadBulkMoveUndo(): Pair<List<AiPersonFolder>, String>? {
        val raw = prefs.getString(KEY_BULK_UNDO, null) ?: return null
        return runCatching {
            val root = JSONObject(raw)
            decodeFolders(root.optJSONArray("foldersBefore")) to
                root.optString("description")
        }.getOrNull()
    }

    fun clearBulkMoveUndo() {
        prefs.edit().remove(KEY_BULK_UNDO).commit()
    }

    fun loadCache(): Map<String, CachedOrganizerDecision> {
        val raw = prefs.getString(KEY_CACHE, null) ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            buildMap {
                for (key in obj.keys()) {
                    val entry = obj.optJSONObject(key) ?: continue
                    val name = entry.optString("personName")
                    if (name.isBlank()) continue
                    put(
                        key,
                        CachedOrganizerDecision(
                            personName = name,
                            confidence = entry.optDouble("confidence", 0.0).toFloat(),
                            reason = entry.optString("reason"),
                            decidedAtMs = entry.optLong("decidedAtMs", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyMap())
    }

    /** يدمج قرارات جديدة في الكاش ويقصّه للأحدث [MAX_CACHE_ENTRIES]. */
    fun mergeCache(newEntries: Map<String, CachedOrganizerDecision>) {
        if (newEntries.isEmpty()) return
        val merged = (loadCache() + newEntries).entries
            .sortedByDescending { it.value.decidedAtMs }
            .take(MAX_CACHE_ENTRIES)
        val obj = JSONObject()
        for ((key, value) in merged) {
            obj.put(
                key,
                JSONObject()
                    .put("personName", value.personName)
                    .put("confidence", value.confidence.toDouble())
                    .put("reason", value.reason)
                    .put("decidedAtMs", value.decidedAtMs)
            )
        }
        prefs.edit().putString(KEY_CACHE, obj.toString()).commit()
    }

    companion object {
        private const val PREFS_NAME = "aw_organizer_job_prefs"
        private const val KEY_JOB = "organizer_job_v1"
        private const val KEY_CACHE = "organizer_decision_cache_v1"
        private const val KEY_BULK_UNDO = "organizer_bulk_move_undo_v1"
        // دفعة LMK (2026-12-28): الكاش يُقرأ ويُفرز
        // ويُعاد كتابته JSON كاملاً عند كل دفعة، وعدد
        // العناقيد لا يتجاوز عناصر المكتبة (1527 عند
        // علي) فـ5000 مدخل احتجاز بلا فائدة: سلسلة
        // تفضيلات وشجرة JSON أكبر بثلاثة أضعاف الحاجة.
        private const val MAX_CACHE_ENTRIES = 1600
        private const val MAX_DECISION_LOG = 4000
    }

    // --------------------------------------------------------------
    // ترميز/فك — دوال داخلية قابلة للاختبار عبر الحفظ/التحميل
    // --------------------------------------------------------------

    private fun encodeJob(job: OrganizerJobState): JSONObject {
        val clusters = JSONArray()
        for (cluster in job.clusters) {
            val plan = cluster.plan
            clusters.put(
                JSONObject()
                    .put("id", plan.id)
                    .put("itemIds", JSONArray(plan.itemIds))
                    .put("representativeId", plan.representativeId)
                    .put("candidateName", plan.candidateName)
                    .put("candidateKey", plan.candidateKey)
                    .put("nameSource", plan.nameSource.name)
                    .put("needsGemini", plan.needsGemini)
                    .put("wantSample", plan.wantSample)
                    .put("localDecisionName", plan.localDecisionName)
                    .put("localSource", plan.localSource?.name ?: "")
                    .put("planConfidence", plan.confidence.toDouble())
                    .put("planReason", plan.reason)
                    .put("fingerprint", plan.fingerprint)
                    .put("learnedRuleId", plan.learnedRuleId)
                    .put("rejectedTargetName", plan.rejectedTargetName)
                    .put("status", cluster.status.name)
                    .put("decidedName", cluster.decidedName)
                    .put("confidence", cluster.confidence.toDouble())
                    .put("source", cluster.source?.name ?: "")
                    .put("reason", cluster.reason)
                    .put("attempts", cluster.attempts)
                    .put("usedAudioSample", cluster.usedAudioSample)
            )
        }
        val decisions = JSONArray()
        for (decision in job.decisions.takeLast(MAX_DECISION_LOG)) {
            decisions.put(
                JSONObject()
                    .put("itemId", decision.itemId)
                    .put("personName", decision.personName)
                    .put("confidence", decision.confidence.toDouble())
                    .put("source", decision.source.name)
                    .put("reason", decision.reason)
                    .put("clusterId", decision.clusterId)
                    .put("usedAudioSample", decision.usedAudioSample)
            )
        }
        return JSONObject()
            .put("id", job.id)
            .put("status", job.status.name)
            .put("createdAtMs", job.createdAtMs)
            .put("updatedAtMs", job.updatedAtMs)
            .put("useSamples", job.useSamples)
            .put("totalItems", job.totalItems)
            .put("geminiRequestsDone", job.geminiRequestsDone)
            .put("clusters", clusters)
            .put("decisions", decisions)
    }

    private fun decodeJob(obj: JSONObject): OrganizerJobState {
        val clustersArr = obj.optJSONArray("clusters") ?: JSONArray()
        val clusters = buildList(clustersArr.length()) {
            for (i in 0 until clustersArr.length()) {
                val c = clustersArr.optJSONObject(i) ?: continue
                val itemIdsArr = c.optJSONArray("itemIds") ?: JSONArray()
                val itemIds = buildList(itemIdsArr.length()) {
                    for (j in 0 until itemIdsArr.length()) {
                        val id = itemIdsArr.optString(j)
                        if (id.isNotBlank()) add(id)
                    }
                }
                if (itemIds.isEmpty()) continue
                val plan = OrganizerClusterPlan(
                    id = c.optString("id"),
                    itemIds = itemIds,
                    representativeId = c.optString("representativeId"),
                    candidateName = c.optString("candidateName"),
                    candidateKey = c.optString("candidateKey"),
                    nameSource = runCatching {
                        ArtistNameSource.valueOf(c.optString("nameSource"))
                    }.getOrDefault(ArtistNameSource.UNKNOWN),
                    needsGemini = c.optBoolean("needsGemini", false),
                    wantSample = c.optBoolean("wantSample", false),
                    localDecisionName = c.optString("localDecisionName"),
                    localSource = runCatching {
                        OrganizerDecisionSource.valueOf(c.optString("localSource"))
                    }.getOrNull(),
                    confidence = c.optDouble("planConfidence", 0.0).toFloat(),
                    reason = c.optString("planReason"),
                    fingerprint = c.optString("fingerprint"),
                    learnedRuleId = c.optString("learnedRuleId"),
                    rejectedTargetName = c.optString("rejectedTargetName")
                )
                add(
                    OrganizerClusterState(
                        plan = plan,
                        status = runCatching {
                            OrganizerClusterStatus.valueOf(c.optString("status"))
                        }.getOrDefault(OrganizerClusterStatus.PENDING),
                        decidedName = c.optString("decidedName"),
                        confidence = c.optDouble("confidence", 0.0).toFloat(),
                        source = runCatching {
                            OrganizerDecisionSource.valueOf(c.optString("source"))
                        }.getOrNull(),
                        reason = c.optString("reason"),
                        attempts = c.optInt("attempts", 0),
                        usedAudioSample = c.optBoolean("usedAudioSample", false)
                    )
                )
            }
        }
        val decisionsArr = obj.optJSONArray("decisions") ?: JSONArray()
        val decisions = buildList(decisionsArr.length()) {
            for (i in 0 until decisionsArr.length()) {
                val d = decisionsArr.optJSONObject(i) ?: continue
                val itemId = d.optString("itemId")
                if (itemId.isBlank()) continue
                add(
                    OrganizerDecision(
                        itemId = itemId,
                        personName = d.optString("personName")
                            .ifBlank { AI_UNASSIGNED_FOLDER_NAME },
                        confidence = d.optDouble("confidence", 0.0).toFloat(),
                        source = runCatching {
                            OrganizerDecisionSource.valueOf(d.optString("source"))
                        }.getOrDefault(OrganizerDecisionSource.UNASSIGNED_DOUBT),
                        reason = d.optString("reason"),
                        clusterId = d.optString("clusterId"),
                        usedAudioSample = d.optBoolean("usedAudioSample", false)
                    )
                )
            }
        }
        return OrganizerJobState(
            id = obj.optString("id"),
            status = runCatching {
                OrganizerJobStatus.valueOf(obj.optString("status"))
            }.getOrDefault(OrganizerJobStatus.PAUSED),
            createdAtMs = obj.optLong("createdAtMs", 0L),
            updatedAtMs = obj.optLong("updatedAtMs", 0L),
            useSamples = obj.optBoolean("useSamples", false),
            totalItems = obj.optInt("totalItems", 0),
            clusters = clusters,
            geminiRequestsDone = obj.optInt("geminiRequestsDone", 0),
            decisions = decisions
        )
    }

    private fun encodeFolders(folders: List<AiPersonFolder>): JSONArray {
        val array = JSONArray()
        for (folder in folders) {
            array.put(
                JSONObject()
                    .put("id", folder.id)
                    .put("name", folder.name)
                    .put("matchSource", folder.matchSource.name)
                    .put("summary", folder.summary)
                    .put("createdAtMs", folder.createdAtMs)
                    .put("itemIds", JSONArray(folder.itemIds))
            )
        }
        return array
    }

    private fun decodeFolders(array: JSONArray?): List<AiPersonFolder> {
        if (array == null) return emptyList()
        return buildList(array.length()) {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                val name = obj.optString("name").takeIf { it.isNotBlank() } ?: continue
                val itemsArr = obj.optJSONArray("itemIds") ?: JSONArray()
                val itemIds = buildList(itemsArr.length()) {
                    for (j in 0 until itemsArr.length()) {
                        val itemId = itemsArr.optString(j)
                        if (itemId.isNotBlank()) add(itemId)
                    }
                }.distinct()
                add(
                    AiPersonFolder(
                        id = id,
                        name = name,
                        itemIds = itemIds,
                        matchSource = runCatching {
                            AiAudioMatchSource.valueOf(obj.optString("matchSource"))
                        }.getOrDefault(AiAudioMatchSource.METADATA_ONLY),
                        summary = obj.optString("summary", ""),
                        createdAtMs = obj.optLong("createdAtMs", 0L)
                    )
                )
            }
        }
    }
}
