package com.example.media

import android.content.Context
import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * الجولة 12 (P0-9) — نسخ احتياطي داخل التطبيق: ملف واحد
 * (JSON) يحمل الإعدادات وقوائم التشغيل والمكتبة والسجل
 * والأغلفة اليدوية (Base64) — ما كان يضيع كله عند تغيير
 * الهاتف بلا نسخ سحابي، والأغلفة اليدوية في cacheDir
 * خارج نسخ أندرويد التلقائي أصلاً.
 *
 * صدق النطاق:
 * - ملفات الوسائط نفسها لا تُنسخ (حجمها أكبر من أي ملف
 *   نسخ)؛ تُحفظ بياناتها وروابطها.
 * - روابط SAF (مستندات/مجلدات ممنوحة) لا تنتقل منحتها
 *   لجهاز آخر: تُحفظ كما هي وتُعَدّ في التقرير، فيعرف
 *   المستخدم كم عنصراً يحتاج إعادة منح/استيراد بدل
 *   روابط ميتة صامتة.
 * - مهام التحميل الجارية لا تُنسخ (روابطها موقّعة منتهية
 *   غالباً) — عناصر «المنزّلة» في المكتبة تُنسخ.
 * - الاستعادة تتحقق من الملف كاملاً قبل لمس أي بيانات:
 *   ملف تالف/غريب = رفض بلا تغيير، لا فقدان صامت.
 */
object AppBackup {

    const val FORMAT = "aw-player-backup"
    const val FORMAT_VERSION = 1

    /** سقف حجم ملف النسخ المقروء — أكبر منه ليس نسخنا. */
    const val MAX_BACKUP_BYTES: Long = 64L * 1024 * 1024
    private const val MAX_ITEMS_PER_LIST = 20_000
    private const val MAX_PLAYLISTS = 1_000
    private const val MAX_MANUAL_ARTWORK = 2_000
    private const val MAX_EXTERNAL_SUBTITLES = 2_000
    private const val MAX_SETTING_KEYS_PER_FILE = 10_000
    private const val MAX_PLAY_COUNTS = 50_000
    private const val MAX_ARTWORK_BYTES = 5 * 1024 * 1024
    /** مجموع عناصر كل القوائم — سقف ضد ملف غريب ضخم. */
    private const val MAX_TOTAL_PLAYLIST_ITEMS = 200_000
    /** سقوف قيم الإعدادات: أطول منها ليست من تطبيقنا. */
    private const val MAX_SETTING_STRING_CHARS = 65_536
    private const val MAX_SETTING_SET_ENTRIES = 50_000
    private const val MAX_SETTING_SET_ENTRY_CHARS = 8_192
    /** مفاتيح حالات واتساب المحفوظة المنسوخة كحد أقصى. */
    const val MAX_WHATSAPP_SAVED_KEYS = 20_000

    /**
     * ملفات تفضيلات الإعدادات المنسوخة حصراً: فرز/استبعاد/
     * قرارات مجلد الشخص/نقاط استئناف القوائم، المعادل،
     * لافتات الإشعارات/الحماية. لا كوكيز ولا روابط موقّعة
     * ولا حالة تحديث — تلك لا تُنسخ أبداً.
     */
    /** ملف تفضيلات المعادل وملفات مخارجه (جولة 22). */
    const val EQ_PREFS = "vibe_player_eq"

    val SETTINGS_PREFS = listOf(
        "vibe_player_checkpoints",
        EQ_PREFS,
        "aw_player_banners_prefs"
    )

    /**
     * الجولة 19 (حزمة C) — إعدادات الترجمة (تأخير/لون/
     * حجم خط، جولتا 17–18) تعيش في ملف إعدادات التشغيل
     * نفسه مع السرعة/التكرار/الخلط، وكانت خارج النسخ
     * الاحتياطي فتضيع عند تغيير الهاتف. تدخل النسخ
     * الآن بمفاتيحها الثلاثة حصراً: بقية ملف التشغيل
     * لا تُصدَّر ولا تُستعاد ولا تُمسح عند الاستعادة
     * (دمج لا استبدال)، وكل قيمة تُتحقق من نوعها
     * ونطاقها قبل قبولها. نسخ قديم بلا هذه المفاتيح
     * يبقى صالحاً ويترك إعدادات الترجمة الحالية كما
     * هي — ويقول الملخص ذلك صراحة.
     */
    const val PLAYBACK_PREFS = "vibe_player_playback"

    /** مفاتيح إعدادات الترجمة المنسوخة حصراً. */
    val SUBTITLE_SETTING_KEYS = listOf(
        "subtitle_delay_ms",
        "subtitle_color_id",
        "subtitle_text_size_scale"
    )

    /**
     * الجولة 23 (حزمة E) — حالات واتساب المحفوظة
     * (جولة 22) كانت خارج النسخ الاحتياطي كلياً: علامة
     * «محفوظة» وسجل منع التكرار — وخصوصاً الصور التي
     * لا عنصر مكتبة لها — تضيع عند تغيير الهاتف فيُعاد
     * حفظها مكررة. تدخل الآن مفاتيح المحفوظة حصراً
     * بتحقق صارم من صيغة الهوية. روابط مجلدات SAF
     * الممنوحة (`tree_uris`) لا تُصدَّر أبداً: منحتها
     * لا تنتقل لهاتف آخر، ويُعدّ عددها في ملخص
     * التصدير ليُعاد منحها هناك بصدق. نسخ قديم بلا
     * المفاتيح يبقى صالحاً ويترك محفوظة الجهاز كما
     * هي — ويقول الملخص ذلك صراحة.
     */
    const val WHATSAPP_PREFS = "whatsapp_status_prefs"
    const val WHATSAPP_SAVED_KEYS_KEY = "saved_keys"
    const val WHATSAPP_TREE_URIS_KEY = "tree_uris"

    /**
     * تحقق مفتاح هوية حالة محفوظة واحد كما يكتبه
     * [whatsAppStatusIdentityKey]: ‏`uri|<رابط>` عند
     * غياب الحجم والوقت، أو `<اسم>|<حجم>|<وقت تعديل>`
     * (الاسم قد يحوي `|` فيُفكّ من اليمين). غيره
     * غريب/فاسد يُرفض ويُعدّ، لا يُستعاد بصمت.
     */
    internal fun sanitizeWhatsAppSavedKey(key: String): String? {
        if (key.isBlank() || key.length > MAX_SETTING_SET_ENTRY_CHARS) {
            return null
        }
        if (key.startsWith("uri|")) {
            return key.takeIf { it.length > 4 }
        }
        val modifiedSep = key.lastIndexOf('|')
        if (modifiedSep <= 0) return null
        val sizeSep = key.lastIndexOf('|', modifiedSep - 1)
        if (sizeSep <= 0) return null
        val name = key.substring(0, sizeSep)
        val size = key.substring(sizeSep + 1, modifiedSep)
            .toLongOrNull() ?: return null
        val modified = key.substring(modifiedSep + 1)
            .toLongOrNull() ?: return null
        // 2100-01-01: وقت تعديل أبعد منها ليس حالة حقيقية.
        if (name.isBlank() || size < -1L ||
            modified !in 0L..4_102_444_800_000L ||
            (size <= 0L && modified <= 0L)
        ) {
            return null
        }
        return key
    }

    /** مجموعة مفاتيح محفوظة متحقق منها: صالحة فقط، بلا تكرار، بسقف. */
    internal fun sanitizeWhatsAppSavedKeys(
        values: Collection<*>
    ): Set<String> = values.asSequence()
        .filterIsInstance<String>()
        .mapNotNull { sanitizeWhatsAppSavedKey(it) }
        .take(MAX_WHATSAPP_SAVED_KEYS)
        .toSet()

    /** قيم الترجمة الافتراضية عند غيابها من التفضيلات. */
    private val SUBTITLE_SETTING_DEFAULTS: Map<String, Any> = mapOf(
        "subtitle_delay_ms" to 0L,
        "subtitle_color_id" to SUBTITLE_COLOR_OPTIONS.first().id,
        "subtitle_text_size_scale" to 1.0f
    )

    /**
     * تحقق قيمة إعداد ترجمة واحدة: نوع صارم كما يكتبه
     * التطبيق (تأخير Long/Int، لون معرّف معروف، حجم
     * Float منتهٍ) ونطاق مقصوص كقراءة الإقلاع نفسها.
     * null = قيمة فاسدة/غريبة تُرفض وتُعدّ، لا تُستعاد
     * بصمت ولا تدهس قيمة الجهاز الحالية.
     */
    internal fun sanitizeSubtitleSetting(
        key: String,
        value: Any?
    ): Any? = when (key) {
        "subtitle_delay_ms" -> when (value) {
            is Long -> resolveSubtitleDelayMs(value)
            is Int -> resolveSubtitleDelayMs(value.toLong())
            else -> null
        }
        "subtitle_color_id" -> (value as? String)?.takeIf { id ->
            SUBTITLE_COLOR_OPTIONS.any { it.id == id }
        }
        "subtitle_text_size_scale" -> (value as? Float)
            ?.takeIf { it.isFinite() }
            ?.let { resolveSubtitleTextSizeScale(it) }
        else -> null
    }

    /**
     * الجولة 13 (حزمة A) — بصمات صوت المتحدث مستثناة
     * صراحة من النسخ الاحتياطي والمشاركة: تعيش في جدول
     * Room محلي فقط (`voiceprints`) ولا تُقرأ هنا أصلاً،
     * وهذا الحارس دفاع ثانٍ يمنع أي مفتاح تفضيلات يحمل
     * بصمة من التصدير أو الاستعادة لو ظهر مستقبلاً.
     * قرارات ألبومات الصوت (أسماء/نقولات/رفض) ليست
     * بصمات — تُنسخ كقرارات الدمج اليدوية القائمة.
     */
    fun isVoiceprintSettingKey(key: String): Boolean =
        key.contains("voiceprint", ignoreCase = true) ||
            key.contains("speaker_embedding", ignoreCase = true)

    data class Parsed(
        val audios: List<MediaItemData>,
        val videos: List<MediaItemData>,
        val downloaded: List<MediaItemData>,
        val playlists: List<Playlist>,
        val history: List<PlaybackHistoryEntry>,
        /** اسم ملف تفضيلات ← (مفتاح ← قيمة بأنواعها). */
        val settings: Map<String, Map<String, Any>>,
        /** اسم ملف غلاف يدوي (manual_*.jpg) ← بايتاته. */
        val manualArtwork: Map<String, ByteArray>,
        /** عناصر تالفة/مكررة تُخطّيت عند التحليل — تُبلَّغ. */
        val skippedEntries: Int,
        /**
         * هل حمل الملف إعدادات ترجمة صالحة؟ نسخ قديم
         * (قبل الجولة 19) لا يحملها: الاستعادة تترك
         * إعدادات الجهاز الحالية كما هي وتقول ذلك.
         */
        val hasSubtitleSettings: Boolean = false,
        /** عدّادات التشغيل (الأكثر تشغيلاً) — جولة 20. */
        val playCounts: List<PlayCount> = emptyList(),
        /**
         * هل حمل الملف عدّادات تشغيل أصلاً؟ نسخ قبل
         * الجولة 20 لا يحملها: الاستعادة تترك عدّادات
         * الجهاز الحالية كما هي وتقول ذلك، لا تصفّرها.
         */
        val hasPlayCounts: Boolean = false,
        /** اسم ملف ترجمة خارجية محفوظة (sub_*) ← بايتاته — جولة 21. */
        val externalSubtitles: Map<String, ByteArray> = emptyMap(),
        /**
         * هل حمل الملف ملفات معادل لكل مخرج (جولة 22)؟
         * نسخ أقدم يحمل ضبطاً واحداً قديماً: الاستعادة
         * ترحّله لملف المخرج الحالي وتقول ذلك، لا
         * تدّعي ملفات مخارج غير موجودة.
         */
        val hasEqOutputProfiles: Boolean = false,
        /** مفاتيح حالات واتساب المحفوظة — جولة 23. */
        val whatsAppSavedKeys: Set<String> = emptySet(),
        /**
         * هل حمل الملف مفاتيح الحالات المحفوظة أصلاً؟
         * نسخ قبل الجولة 23 لا يحملها: الاستعادة تترك
         * محفوظة الجهاز الحالية كما هي وتقول ذلك.
         */
        val hasWhatsAppSavedKeys: Boolean = false
    )

    /** ملخص صادق بعد التصدير أو الاستعادة يُعرض للمستخدم. */
    data class Report(
        val audios: Int,
        val videos: Int,
        val playlists: Int,
        val manualArtwork: Int,
        /** عناصر بروابط SAF منحتها لا تنتقل لجهاز آخر. */
        val safItems: Int,
        /** قوائم مجلدات متزامنة برابط شجرة SAF. */
        val safPlaylists: Int,
        val skippedEntries: Int = 0,
        /** إعدادات الترجمة (تأخير/لون/حجم) ضمن النسخ/الاستعادة. */
        val subtitleSettings: Boolean = false,
        /** عدد عدّادات التشغيل المنسوخة/المستعادة. */
        val playCountEntries: Int = 0,
        /** هل شمل النسخ عدّادات التشغيل أصلاً (جولة 20+)؟ */
        val playCountsIncluded: Boolean = false,
        /** ترجمات خارجية محفوظة ضمن النسخ/الاستعادة — جولة 21. */
        val externalSubtitles: Int = 0,
        /** ملفات معادل لكل مخرج صوت ضمن النسخ/الاستعادة — جولة 22. */
        val eqOutputProfiles: Boolean = false,
        /** عدد حالات واتساب المحفوظة المنسوخة/المستعادة — جولة 23. */
        val whatsAppSavedStatuses: Int = 0,
        /** هل شمل النسخ مفاتيح الحالات المحفوظة أصلاً (جولة 23+)؟ */
        val whatsAppSavedIncluded: Boolean = false,
        /**
         * مجلدات حالات ممنوحة (SAF) عند التصدير: منحتها
         * لا تنتقل، فيُقال عددها ليُعاد منحها على الهاتف
         * الجديد بدل اكتشاف غيابها صامتاً.
         */
        val whatsAppTreeGrants: Int = 0
    ) {
        fun summaryArabic(restored: Boolean): String {
            val verb = if (restored) "استُعيد" else "نُسخ"
            val subtitleNote = when {
                subtitleSettings ->
                    " وإعدادات الترجمة (التأخير واللون وحجم الخط)."
                restored ->
                    " ملف النسخ لا يحمل إعدادات الترجمة" +
                        " (التأخير واللون وحجم الخط) — نسخ أقدم" +
                        " منها — فبقيت إعداداتك الحالية كما هي."
                else -> ""
            }
            val playCountNote = when {
                playCountsIncluded ->
                    " وعدّادات التشغيل ($playCountEntries مقطعاً)."
                restored ->
                    " ملف النسخ لا يحمل عدّادات التشغيل" +
                        " (نسخ أقدم منها) — فبقيت عدّاداتك" +
                        " الحالية كما هي."
                else -> ""
            }
            val externalSubtitleNote = if (externalSubtitles > 0) {
                " و$externalSubtitles ترجمة خارجية محفوظة."
            } else {
                ""
            }
            val eqProfileNote = when {
                eqOutputProfiles ->
                    " وملفات معادل الصوت لكل مخرج" +
                        " (سماعة/سلكي/USB/بلوتوث)."
                restored ->
                    " ملف النسخ لا يحمل ملفات معادل لكل مخرج" +
                        " (نسخ أقدم منها) — ضُبط معادله الواحد" +
                        " على مخرجك الحالي كما هو."
                else -> ""
            }
            val whatsAppNote = when {
                whatsAppSavedIncluded && whatsAppSavedStatuses > 0 ->
                    " وسجل $whatsAppSavedStatuses حالة واتساب محفوظة" +
                        " (علامة «محفوظة» ومنع تكرارها)."
                whatsAppSavedIncluded -> ""
                restored ->
                    " ملف النسخ لا يحمل سجل حالات واتساب المحفوظة" +
                        " (نسخ أقدم منها) — فبقي سجلّك الحالي كما هو."
                else -> ""
            }
            val whatsAppGrantNote = if (!restored &&
                whatsAppTreeGrants > 0
            ) {
                " تنبيه: منح مجلد حالات واتساب ($whatsAppTreeGrants)" +
                    " لا ينتقل لهاتف آخر — أعد منحه هناك من قسم" +
                    " «حالات واتساب»."
            } else {
                ""
            }
            val base = "$verb: $audios مقطع صوت، $videos فيديو، " +
                "$playlists قائمة تشغيل، $manualArtwork غلاف يدوي، والإعدادات." +
                subtitleNote + playCountNote + externalSubtitleNote +
                eqProfileNote + whatsAppNote + whatsAppGrantNote
            val saf = if (safItems > 0 || safPlaylists > 0) {
                " تنبيه: $safItems عنصراً و$safPlaylists قائمة مجلد بروابط ملفات ممنوحة (SAF) — " +
                    "منحتها لا تنتقل لهاتف آخر، فأعد منحها/استيرادها هناك إن لم تعمل."
            } else {
                ""
            }
            val skipped = if (skippedEntries > 0) {
                " تُخطّي $skippedEntries عنصر تالف أو مكرر في الملف."
            } else {
                ""
            }
            return base + saf + skipped
        }
    }

    // --- بناء ملف النسخ ---

    fun buildJson(
        audios: List<MediaItemData>,
        videos: List<MediaItemData>,
        downloaded: List<MediaItemData>,
        playlists: List<Playlist>,
        history: List<PlaybackHistoryEntry>,
        settings: Map<String, Map<String, Any>>,
        manualArtwork: Map<String, ByteArray>,
        appVersion: String,
        exportedAtMs: Long,
        // الجولة 20: عدّادات التشغيل كانت خارج النسخ
        // (حدّ موثق جولة 17) فتضيع «الأكثر تشغيلاً»
        // عند تغيير الهاتف.
        playCounts: List<PlayCount> = emptyList(),
        // الجولة 21: الترجمات الخارجية المحفوظة في
        // تخزين التطبيق تدخل النسخ بايتاتها، فلا تضيع
        // عند تغيير الهاتف كروابط SAF قبلها.
        externalSubtitles: Map<String, ByteArray> = emptyMap()
    ): String {
        val root = JSONObject()
        root.put("format", FORMAT)
        root.put("formatVersion", FORMAT_VERSION)
        root.put("appVersion", appVersion)
        root.put("exportedAtMs", exportedAtMs)
        root.put("audios", itemsArray(audios))
        root.put("videos", itemsArray(videos))
        root.put("downloaded", itemsArray(downloaded))
        root.put("playlists", playlistsArray(playlists))
        root.put("history", historyArray(history))
        root.put("playCounts", playCountsArray(playCounts))
        val settingsObj = JSONObject()
        for ((file, values) in settings) {
            if (file == PLAYBACK_PREFS) {
                // مفاتيح الترجمة الثلاثة حصراً وبقيم
                // متحقق منها — سرعة/تكرار/خلط لا تُصدَّر.
                val fileObj = JSONObject()
                for (key in SUBTITLE_SETTING_KEYS) {
                    val clean = sanitizeSubtitleSetting(
                        key, values[key]
                    ) ?: continue
                    encodeSetting(clean)?.let {
                        fileObj.put(key, it)
                    }
                }
                if (fileObj.length() > 0) {
                    settingsObj.put(file, fileObj)
                }
                continue
            }
            if (file == WHATSAPP_PREFS) {
                // مفاتيح المحفوظة المتحقق منها حصراً —
                // روابط مجلدات SAF الممنوحة لا تُصدَّر.
                val saved = sanitizeWhatsAppSavedKeys(
                    values[WHATSAPP_SAVED_KEYS_KEY]
                        as? Collection<*> ?: emptyList<Any>()
                )
                val fileObj = JSONObject()
                encodeSetting(saved)?.let {
                    fileObj.put(WHATSAPP_SAVED_KEYS_KEY, it)
                }
                settingsObj.put(file, fileObj)
                continue
            }
            if (file !in SETTINGS_PREFS) continue
            val fileObj = JSONObject()
            for ((key, value) in values) {
                if (isVoiceprintSettingKey(key)) continue
                // الجولة 22: مفاتيح المعادل معروفة حصراً
                // وبقيم متحقق منها — ملفات المخارج تدخل
                // النسخ، وأي مفتاح غريب في الملف لا يخرج.
                val clean = if (file == EQ_PREFS) {
                    sanitizeEqSetting(key, value) ?: continue
                } else {
                    value
                }
                encodeSetting(clean)?.let { fileObj.put(key, it) }
            }
            settingsObj.put(file, fileObj)
        }
        root.put("settings", settingsObj)
        val artworkObj = JSONObject()
        for ((name, bytes) in manualArtwork) {
            if (!isManualArtworkFileName(name)) continue
            artworkObj.put(name, Base64.encodeToString(bytes, Base64.NO_WRAP))
        }
        root.put("manualArtwork", artworkObj)
        val subtitlesObj = JSONObject()
        for ((name, bytes) in externalSubtitles) {
            if (!isExternalSubtitleFileName(name)) continue
            if (bytes.isEmpty() ||
                bytes.size > MAX_EXTERNAL_SUBTITLE_BYTES
            ) {
                continue
            }
            subtitlesObj.put(
                name, Base64.encodeToString(bytes, Base64.NO_WRAP)
            )
        }
        root.put("externalSubtitles", subtitlesObj)
        return root.toString()
    }

    private fun itemsArray(items: List<MediaItemData>): JSONArray =
        JSONArray().apply { items.forEach { put(it.toJsonObject()) } }

    private fun playlistsArray(playlists: List<Playlist>): JSONArray =
        JSONArray().apply {
            playlists.forEach { playlist ->
                put(
                    JSONObject().apply {
                        put("id", playlist.id)
                        put("name", playlist.name)
                        put("description", playlist.description)
                        put("items", itemsArray(playlist.items))
                        playlist.checkpoint?.let { cp ->
                            put(
                                "checkpoint",
                                JSONObject().apply {
                                    put("playlistId", cp.playlistId)
                                    put("trackId", cp.trackId)
                                    put("trackTitle", cp.trackTitle)
                                    put("positionMs", cp.positionMs)
                                    put("durationMs", cp.durationMs)
                                    put("updatedAt", cp.updatedAt)
                                }
                            )
                        }
                        put("sourceTreeUri", playlist.sourceTreeUri ?: "")
                    }
                )
            }
        }

    private fun historyArray(history: List<PlaybackHistoryEntry>): JSONArray =
        JSONArray().apply {
            history.forEach { entry ->
                put(
                    JSONObject().apply {
                        put("item", entry.item.toJsonObject())
                        put("lastPositionMs", entry.lastPositionMs)
                        put("durationMs", entry.durationMs)
                        put("playedAt", entry.playedAt)
                    }
                )
            }
        }

    private fun playCountsArray(
        playCounts: List<PlayCount>
    ): JSONArray = JSONArray().apply {
        playCounts
            .filter { it.itemId.isNotBlank() && it.count > 0 }
            .forEach { entry ->
                put(
                    JSONObject().apply {
                        put("itemId", entry.itemId)
                        put("mediaType", entry.mediaType.name)
                        put("count", entry.count)
                        put("lastPlayedAtMs", entry.lastPlayedAtMs)
                    }
                )
            }
    }

    /** قيمة تفضيل ← {t: نوع, v: قيمة} — الأنواع محفوظة تماماً. */
    internal fun encodeSetting(value: Any): JSONObject? = when (value) {
        is String -> JSONObject().put("t", "s").put("v", value)
        is Int -> JSONObject().put("t", "i").put("v", value)
        is Long -> JSONObject().put("t", "l").put("v", value)
        // قيمة غير منتهية في التفضيلات كانت تُسقط تصدير
        // النسخ كله (org.json يرفض NaN) — تُتخطى وحدها.
        is Float -> value.takeIf { it.isFinite() }
            ?.let { JSONObject().put("t", "f").put("v", it.toDouble()) }
        is Boolean -> JSONObject().put("t", "b").put("v", value)
        is Set<*> -> JSONObject().put("t", "ss").put(
            "v",
            JSONArray().apply { value.forEach { if (it is String) put(it) } }
        )
        else -> null
    }

    /**
     * فك قيمة إعداد بتحقق نوع صارم (جولة 23): كان
     * `optInt/optLong/optBoolean` يحوّل قيمة من نوع
     * غريب إلى 0/false صامتاً فتُستعاد قيمة لم تكن
     * في النسخ. الآن النوع الخاطئ أو الحجم فوق
     * السقف = null يُتخطى ويُعدّ عند المتصل.
     */
    internal fun decodeSetting(obj: JSONObject): Any? {
        val value = obj.opt("v") ?: return null
        fun integralLong(): Long? = when (value) {
            is Int -> value.toLong()
            is Long -> value
            is Double -> value.takeIf {
                it.isFinite() && it % 1.0 == 0.0 &&
                    it >= Long.MIN_VALUE.toDouble() &&
                    it <= Long.MAX_VALUE.toDouble()
            }?.toLong()
            else -> null
        }
        return when (obj.optString("t")) {
            "s" -> (value as? String)?.takeIf {
                it.length <= MAX_SETTING_STRING_CHARS
            }
            "i" -> integralLong()?.takeIf {
                it in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()
            }?.toInt()
            "l" -> integralLong()
            "f" -> (value as? Number)?.toDouble()
                ?.takeIf { it.isFinite() }?.toFloat()
                ?.takeIf { it.isFinite() }
            "b" -> value as? Boolean
            "ss" -> {
                val arr = value as? JSONArray ?: return null
                if (arr.length() > MAX_SETTING_SET_ENTRIES) {
                    return null
                }
                val entries = mutableSetOf<String>()
                for (i in 0 until arr.length()) {
                    val entry = arr.opt(i) as? String
                        ?: return null
                    if (entry.length >
                        MAX_SETTING_SET_ENTRY_CHARS
                    ) {
                        return null
                    }
                    if (entry.isNotEmpty()) entries += entry
                }
                entries
            }
            else -> null
        }
    }

    // --- تحليل ملف النسخ والتحقق منه ---

    /**
     * يحلّل ملف نسخ ويتحقق منه كاملاً قبل أي استعادة:
     * صيغة/إصدار معروفان، سقوف أحجام، عناصر بمعرّف ورابط،
     * بلا تكرار معرّف داخل القائمة. يعيد null لملف غريب/
     * تالف — والمتصل لا يلمس بيانات المستخدم عندها.
     */
    fun parse(jsonText: String): Parsed? {
        val root = runCatching { JSONObject(jsonText) }.getOrNull() ?: return null
        if (root.optString("format") != FORMAT) return null
        if (root.optInt("formatVersion", -1) != FORMAT_VERSION) return null
        var skipped = 0

        fun items(key: String): List<MediaItemData>? {
            val arr = root.optJSONArray(key) ?: return emptyList()
            if (arr.length() > MAX_ITEMS_PER_LIST) return null
            val (parsed, bad) = parseMediaItemJsonArray(arr.toString())
            skipped += bad
            val seen = HashSet<String>()
            return parsed.filter { item ->
                val ok = item.id.isNotBlank() && item.mediaUri.isNotBlank() &&
                    seen.add(item.id)
                if (!ok) skipped++
                ok
            }
        }

        val audios = items("audios") ?: return null
        val videos = items("videos") ?: return null
        val downloaded = items("downloaded") ?: return null

        val playlistsArr = root.optJSONArray("playlists") ?: JSONArray()
        if (playlistsArr.length() > MAX_PLAYLISTS) return null
        // جولة 23: مجموع عناصر القوائم كان بلا سقف —
        // ألف قائمة × عناصر ضخمة تُرفض كاملة بدل
        // استعادة تكتب مئات الآلاف من الصفوف.
        var totalPlaylistItems = 0
        for (i in 0 until playlistsArr.length()) {
            totalPlaylistItems += playlistsArr.optJSONObject(i)
                ?.optJSONArray("items")?.length() ?: 0
            if (totalPlaylistItems > MAX_TOTAL_PLAYLIST_ITEMS) {
                return null
            }
        }
        val (parsedPlaylists, badPlaylists) = parsePlaylistJsonArray(playlistsArr.toString())
        skipped += badPlaylists
        val seenPlaylists = HashSet<String>()
        val playlists = parsedPlaylists.filter { playlist ->
            val ok = playlist.id.isNotBlank() && seenPlaylists.add(playlist.id)
            if (!ok) skipped++
            ok
        }.map { playlist ->
            val seenItems = HashSet<String>()
            playlist.copy(
                items = playlist.items.filter { item ->
                    val ok = item.id.isNotBlank() && item.mediaUri.isNotBlank() &&
                        seenItems.add(item.id)
                    if (!ok) skipped++
                    ok
                }
            )
        }

        val historyArr = root.optJSONArray("history") ?: JSONArray()
        // الجولة 21: السجل كان بلا سقف — ملف غريب ضخم
        // يُرفض كله بدل استهلاك ذاكرة بلا حد.
        if (historyArr.length() > MAX_ITEMS_PER_LIST) return null
        val (parsedHistory, badHistory) = parseHistoryJsonArray(historyArr.toString())
        skipped += badHistory
        val history = parsedHistory.filter { entry ->
            val ok = entry.item.id.isNotBlank() && entry.item.mediaUri.isNotBlank()
            if (!ok) skipped++
            ok
        }

        val settings = mutableMapOf<String, Map<String, Any>>()
        val settingsObj = root.optJSONObject("settings")
        if (settingsObj != null) {
            for (file in SETTINGS_PREFS) {
                val fileObj = settingsObj.optJSONObject(file) ?: continue
                val values = mutableMapOf<String, Any>()
                val keys = fileObj.keys()
                var keyCount = 0
                while (keys.hasNext()) {
                    val key = keys.next()
                    if (++keyCount > MAX_SETTING_KEYS_PER_FILE) {
                        skipped++
                        continue
                    }
                    if (isVoiceprintSettingKey(key)) continue
                    val encoded = fileObj.optJSONObject(key)
                    if (encoded == null) {
                        if (file == EQ_PREFS) skipped++
                        continue
                    }
                    val decoded = decodeSetting(encoded)
                    // الجولة 22: إعداد معادل غريب/فاسد
                    // (مفتاح مجهول، نوع خاطئ، نمط غير
                    // معروف) يُتخطى ويُعدّ — لا يُستعاد
                    // بصمت ولا يدهس ضبط الجهاز.
                    val clean = if (file == EQ_PREFS) {
                        sanitizeEqSetting(key, decoded)
                    } else {
                        decoded
                    }
                    if (clean == null) {
                        if (file == EQ_PREFS) skipped++
                    } else {
                        values[key] = clean
                    }
                }
                settings[file] = values
            }
            // إعدادات الترجمة: مفاتيحها الثلاثة حصراً،
            // وكل قيمة تتحقق من نوعها ونطاقها؛ الفاسد
            // أو الغريب يُتخطى ويُعدّ في التقرير بدل
            // استعادة صامتة تدهس قيمة الجهاز. غياب
            // الملف كله (نسخ قديم) ليس خطأ ولا يُعدّ.
            val playbackObj = settingsObj.optJSONObject(PLAYBACK_PREFS)
            if (playbackObj != null) {
                val values = mutableMapOf<String, Any>()
                val keys = playbackObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val encoded = playbackObj.optJSONObject(key)
                    val decoded = encoded?.let { decodeSetting(it) }
                    val clean = if (key in SUBTITLE_SETTING_KEYS) {
                        sanitizeSubtitleSetting(key, decoded)
                    } else {
                        null
                    }
                    if (clean == null) {
                        skipped++
                    } else {
                        values[key] = clean
                    }
                }
                if (values.isNotEmpty()) {
                    settings[PLAYBACK_PREFS] = values
                }
            }
            // حالات واتساب المحفوظة (جولة 23): مفتاحها
            // وحده، وكل هوية تتحقق من صيغتها؛ الغريب
            // (روابط مجلدات ممنوحة مثلاً) والفاسد
            // يُتخطى ويُعدّ. غياب الملف كله نسخ قديم
            // صالح لا خطأ ولا يُعدّ.
            val whatsAppObj = settingsObj.optJSONObject(WHATSAPP_PREFS)
            if (whatsAppObj != null) {
                val keys = whatsAppObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    if (key != WHATSAPP_SAVED_KEYS_KEY) {
                        skipped++
                        continue
                    }
                    val decoded = whatsAppObj.optJSONObject(key)
                        ?.let { decodeSetting(it) }
                    val raw = decoded as? Collection<*>
                    if (raw == null) {
                        skipped++
                        continue
                    }
                    val clean = sanitizeWhatsAppSavedKeys(raw)
                    skipped += raw.size - clean.size
                    settings[WHATSAPP_PREFS] = mapOf(
                        WHATSAPP_SAVED_KEYS_KEY to clean
                    )
                }
            }
        }

        // عدّادات التشغيل (جولة 20): تحقق صارم لكل
        // صف، والتكرار (نوع+معرّف) يبقي الأكبر عدّاً،
        // والفاسد يُتخطى ويُعدّ. غياب الحقل كله نسخ
        // قديم صالح لا خطأ.
        val hasPlayCounts = root.has("playCounts")
        val playCountsByKey = LinkedHashMap<String, PlayCount>()
        val playCountsArr = root.optJSONArray("playCounts")
        if (playCountsArr != null) {
            if (playCountsArr.length() > MAX_PLAY_COUNTS) return null
            for (i in 0 until playCountsArr.length()) {
                val obj = playCountsArr.optJSONObject(i)
                val itemId = obj?.optString("itemId").orEmpty()
                val type = obj?.optString("mediaType")
                    ?.let { name ->
                        MediaType.entries.firstOrNull {
                            it.name == name
                        }
                    }
                val count = obj?.optLong("count", 0L) ?: 0L
                val lastPlayed = obj?.optLong(
                    "lastPlayedAtMs", -1L
                ) ?: -1L
                if (obj == null || itemId.isBlank() ||
                    type == null || count !in 1..Int.MAX_VALUE.toLong() ||
                    lastPlayed < 0L
                ) {
                    skipped++
                    continue
                }
                val entry = PlayCount(
                    itemId = itemId,
                    mediaType = type,
                    count = count.toInt(),
                    lastPlayedAtMs = lastPlayed
                )
                val key = playCountKey(type, itemId)
                val existing = playCountsByKey[key]
                if (existing == null ||
                    entry.count > existing.count
                ) {
                    playCountsByKey[key] = entry
                }
            }
        }

        val artwork = mutableMapOf<String, ByteArray>()
        val artworkObj = root.optJSONObject("manualArtwork")
        if (artworkObj != null) {
            if (artworkObj.length() > MAX_MANUAL_ARTWORK) return null
            val names = artworkObj.keys()
            while (names.hasNext()) {
                val name = names.next()
                if (!isManualArtworkFileName(name)) {
                    skipped++
                    continue
                }
                val bytes = runCatching {
                    Base64.decode(artworkObj.optString(name), Base64.DEFAULT)
                }.getOrNull()
                if (bytes == null || bytes.isEmpty() || bytes.size > MAX_ARTWORK_BYTES ||
                    !isJpeg(bytes)
                ) {
                    skipped++
                    continue
                }
                artwork[name] = bytes
            }
        }

        // ترجمات خارجية (جولة 21): اسم آمن وحجم مقيد
        // ومحتوى يطابق امتداده فعلاً — غيره يُتخطى ويُعدّ.
        val subtitles = mutableMapOf<String, ByteArray>()
        val subtitlesObj = root.optJSONObject("externalSubtitles")
        if (subtitlesObj != null) {
            if (subtitlesObj.length() > MAX_EXTERNAL_SUBTITLES) {
                return null
            }
            val names = subtitlesObj.keys()
            while (names.hasNext()) {
                val name = names.next()
                if (!isExternalSubtitleFileName(name)) {
                    skipped++
                    continue
                }
                val bytes = runCatching {
                    Base64.decode(
                        subtitlesObj.optString(name), Base64.DEFAULT
                    )
                }.getOrNull()
                val sniffed = bytes?.let {
                    sniffExternalSubtitleFormat(
                        it.copyOf(minOf(it.size, SUBTITLE_SNIFF_HEAD_BYTES))
                    )
                }
                if (bytes == null || bytes.isEmpty() ||
                    bytes.size > MAX_EXTERNAL_SUBTITLE_BYTES ||
                    sniffed == null ||
                    sniffed != externalSubtitleFormatOfName(name)
                ) {
                    skipped++
                    continue
                }
                subtitles[name] = bytes
            }
        }

        return Parsed(
            audios = audios,
            videos = videos,
            downloaded = downloaded,
            playlists = playlists,
            history = history,
            settings = settings,
            manualArtwork = artwork,
            skippedEntries = skipped,
            hasSubtitleSettings =
                settings[PLAYBACK_PREFS]?.isNotEmpty() == true,
            playCounts = playCountsByKey.values.toList(),
            hasPlayCounts = hasPlayCounts,
            externalSubtitles = subtitles,
            hasEqOutputProfiles = hasEqOutputProfileSettings(
                settings[EQ_PREFS] ?: emptyMap()
            ),
            whatsAppSavedKeys = (
                settings[WHATSAPP_PREFS]
                    ?.get(WHATSAPP_SAVED_KEYS_KEY)
                    as? Collection<*>
                )?.let { sanitizeWhatsAppSavedKeys(it) }
                ?: emptySet(),
            hasWhatsAppSavedKeys =
                settings[WHATSAPP_PREFS]
                    ?.containsKey(WHATSAPP_SAVED_KEYS_KEY) == true
        )
    }

    /** اسم ملف غلاف يدوي آمن حصراً — لا مسار ولا اجتياز. */
    fun isManualArtworkFileName(name: String): Boolean =
        name.matches(Regex("""manual_[A-Za-z0-9._-]+\.jpg""")) && !name.contains("..")

    /** بصمة JPEG (FF D8 FF) — غلاف يدوي مكتوب عندنا JPEG دائماً. */
    internal fun isJpeg(bytes: ByteArray): Boolean =
        bytes.size >= 3 &&
            bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte()

    // --- روابط SAF والأغلفة ---

    /**
     * هل الرابط رابط مستند/شجرة SAF منحته لا تنتقل لجهاز
     * آخر؟ روابط MediaStore (`content://media/…`) ليست
     * SAF — يعيد المسح بناءها على الجهاز الجديد.
     */
    fun isSafUri(uri: String): Boolean {
        if (!uri.startsWith("content://")) return false
        if (uri.startsWith("content://media/")) return false
        return uri.contains("/tree/") || uri.contains("/document/") ||
            uri.contains("documents")
    }

    /** عناصر (مميزة بالمعرّف) تحمل رابط SAF في الوسائط أو الترجمة. */
    fun countSafItems(items: List<MediaItemData>): Int =
        items.distinctBy { it.id }.count { item ->
            isSafUri(item.mediaUri) || (item.subtitleUri?.let { isSafUri(it) } == true)
        }

    fun reportFor(
        audios: List<MediaItemData>,
        videos: List<MediaItemData>,
        downloaded: List<MediaItemData>,
        playlists: List<Playlist>,
        manualArtworkCount: Int,
        skippedEntries: Int = 0,
        subtitleSettings: Boolean = false,
        playCountEntries: Int = 0,
        playCountsIncluded: Boolean = false,
        externalSubtitleCount: Int = 0,
        eqOutputProfiles: Boolean = false,
        whatsAppSavedStatuses: Int = 0,
        whatsAppSavedIncluded: Boolean = false,
        whatsAppTreeGrants: Int = 0
    ): Report {
        val allItems = audios + videos + downloaded +
            playlists.flatMap { it.items }
        return Report(
            audios = audios.size,
            videos = videos.size,
            playlists = playlists.size,
            manualArtwork = manualArtworkCount,
            safItems = countSafItems(allItems),
            safPlaylists = playlists.count {
                it.sourceTreeUri?.let { uri -> isSafUri(uri) } == true
            },
            skippedEntries = skippedEntries,
            subtitleSettings = subtitleSettings,
            playCountEntries = playCountEntries,
            playCountsIncluded = playCountsIncluded,
            externalSubtitles = externalSubtitleCount,
            eqOutputProfiles = eqOutputProfiles,
            whatsAppSavedStatuses = whatsAppSavedStatuses,
            whatsAppSavedIncluded = whatsAppSavedIncluded,
            whatsAppTreeGrants = whatsAppTreeGrants
        )
    }

    /**
     * يعيد توجيه رابط غلاف من ذاكرة الجهاز القديم إلى
     * مجلد أغلفة هذا الجهاز: اليدوي المستعاد يعود حياً،
     * والتلقائي (art_/vthumb_) يشير لمكانه الصحيح هنا
     * فيُعاد توليده/جلبه بدل مسار ميت من جهاز آخر.
     * روابط غير ذاكرتنا تبقى كما هي.
     */
    fun rewriteArtworkUri(artworkUri: String, artworkDirPath: String): String {
        if (!isArtworkCacheFileUri(artworkUri)) return artworkUri
        val name = artworkUri.substringAfterLast('/')
        return Uri.fromFile(File(artworkDirPath, name)).toString()
    }

    fun rewriteItemArtwork(item: MediaItemData, artworkDirPath: String): MediaItemData {
        val rewritten = rewriteArtworkUri(item.artworkUri, artworkDirPath)
        return if (rewritten == item.artworkUri) item else item.copy(artworkUri = rewritten)
    }

    /** نتيجة إعادة توجيه عنصر عند الاستعادة وما أُسقط بصدق. */
    data class ItemRewrite(
        val item: MediaItemData,
        val droppedManualArtwork: Boolean = false,
        val droppedSubtitle: Boolean = false
    )

    /**
     * الجولة 21 — إعادة توجيه روابط عنصر مستعاد بصدق:
     * غلاف يدوي/ترجمة محفوظة لا يُعاد توجيه رابطهما إلى
     * ملف غير موجود على هذا الجهاز (نسخ قديم بلا
     * بايتاتهما، أو فشلت كتابتهما) بل يُمسح الرابط
     * ويُعدّ الإسقاط في الملخص، بدل رابط ميت صامت.
     * الغلاف التلقائي يُعاد توجيهه كالسابق (يُعاد
     * توليده/جلبه)، وروابط SAF تبقى وتُعدّ في التقرير.
     */
    fun rewriteItemForRestore(
        item: MediaItemData,
        artworkCacheDirPath: String,
        manualArtworkDirPath: String,
        subtitleDirPath: String,
        availableManualArtwork: Set<String>,
        availableSubtitles: Set<String>
    ): ItemRewrite {
        var droppedManual = false
        var droppedSubtitle = false
        var artworkUri = item.artworkUri
        if (isManualArtworkUri(artworkUri)) {
            val name = artworkUri.substringAfterLast('/')
            val target = File(manualArtworkDirPath, name)
            if (name in availableManualArtwork || target.isFile) {
                artworkUri = Uri.fromFile(target).toString()
            } else {
                artworkUri = ""
                droppedManual = true
            }
        } else if (isArtworkCacheFileUri(artworkUri)) {
            artworkUri = rewriteArtworkUri(artworkUri, artworkCacheDirPath)
        }
        var subtitleUri = item.subtitleUri
        val subName = subtitleUri?.substringAfterLast('/')
        if (subtitleUri != null &&
            subtitleUri.startsWith("file://") &&
            subName != null && isExternalSubtitleFileName(subName)
        ) {
            val target = File(subtitleDirPath, subName)
            if (subName in availableSubtitles || target.isFile) {
                subtitleUri = Uri.fromFile(target).toString()
            } else {
                subtitleUri = null
                droppedSubtitle = true
            }
        }
        return ItemRewrite(
            item = item.copy(
                artworkUri = artworkUri,
                subtitleUri = subtitleUri
            ),
            droppedManualArtwork = droppedManual,
            droppedSubtitle = droppedSubtitle
        )
    }

    // --- قراءة/كتابة على الجهاز ---

    /**
     * إعدادات الجهاز الحالية للملفات المسموحة فقط،
     * زائد مفاتيح الترجمة الثلاثة من ملف التشغيل
     * (بقيمها الافتراضية إن لم تُضبط قط، فالنسخ
     * الجديد يحملها دائماً صراحة).
     */
    fun collectSettings(context: Context): Map<String, Map<String, Any>> {
        val collected = SETTINGS_PREFS.associateWith { file ->
            context.getSharedPreferences(file, Context.MODE_PRIVATE).all
                .filterKeys { !isVoiceprintSettingKey(it) }
                .filterValues { it != null }
                .mapValues { it.value as Any }
        }.toMutableMap()
        val playback = context.getSharedPreferences(
            PLAYBACK_PREFS, Context.MODE_PRIVATE
        ).all
        collected[PLAYBACK_PREFS] = SUBTITLE_SETTING_KEYS.associateWith { key ->
            sanitizeSubtitleSetting(key, playback[key])
                ?: SUBTITLE_SETTING_DEFAULTS.getValue(key)
        }
        // جولة 23: مفاتيح حالات واتساب المحفوظة دائماً
        // صراحة (ولو فارغة) فالنسخ الجديد يحملها
        // ويُميَّز عن القديم؛ روابط المجلدات الممنوحة
        // لا تُجمع أصلاً.
        val whatsApp = context.getSharedPreferences(
            WHATSAPP_PREFS, Context.MODE_PRIVATE
        )
        collected[WHATSAPP_PREFS] = mapOf(
            WHATSAPP_SAVED_KEYS_KEY to sanitizeWhatsAppSavedKeys(
                whatsApp.getStringSet(
                    WHATSAPP_SAVED_KEYS_KEY, emptySet()
                ).orEmpty()
            )
        )
        return collected
    }

    /**
     * يطبّق إعدادات النسخ: استبدال كامل لكل ملف إعدادات
     * موجود فيه، إلا ملف التشغيل فدمج مفاتيح الترجمة
     * المتحقق منها فقط — سرعة/تكرار/خلط الجهاز لا
     * تُمسح، ونسخ قديم بلا مفاتيح ترجمة لا يلمسها.
     */
    fun applySettings(context: Context, settings: Map<String, Map<String, Any>>) {
        for ((file, values) in settings) {
            if (file == PLAYBACK_PREFS) {
                val editor = context.getSharedPreferences(
                    file, Context.MODE_PRIVATE
                ).edit()
                var changed = false
                for (key in SUBTITLE_SETTING_KEYS) {
                    val clean = sanitizeSubtitleSetting(
                        key, values[key]
                    ) ?: continue
                    when (clean) {
                        is Long -> editor.putLong(key, clean)
                        is Float -> editor.putFloat(key, clean)
                        is String -> editor.putString(key, clean)
                    }
                    changed = true
                }
                if (changed) editor.commit()
                continue
            }
            if (file == WHATSAPP_PREFS) {
                // دمج اتحاد لا استبدال: علامة «محفوظة»
                // على هذا الجهاز لا تضيع باستعادة نسخ
                // أقدم، وروابط المجلدات الممنوحة هنا لا
                // تُمسّ. نسخ قديم بلا المفتاح لا يصل هنا
                // أصلاً فيبقى السجل كما هو.
                val restored = sanitizeWhatsAppSavedKeys(
                    values[WHATSAPP_SAVED_KEYS_KEY]
                        as? Collection<*> ?: emptyList<Any>()
                )
                if (WHATSAPP_SAVED_KEYS_KEY in values) {
                    val prefs = context.getSharedPreferences(
                        file, Context.MODE_PRIVATE
                    )
                    val current = prefs.getStringSet(
                        WHATSAPP_SAVED_KEYS_KEY, emptySet()
                    ).orEmpty()
                    prefs.edit().putStringSet(
                        WHATSAPP_SAVED_KEYS_KEY,
                        sanitizeWhatsAppSavedKeys(current) + restored
                    ).commit()
                }
                continue
            }
            if (file !in SETTINGS_PREFS) continue
            val editor = context.getSharedPreferences(file, Context.MODE_PRIVATE)
                .edit().clear()
            for ((key, value) in values) {
                if (isVoiceprintSettingKey(key)) continue
                // دفاع ثانٍ: ملف المعادل بمفاتيحه المعروفة
                // المتحقق منها حصراً حتى لو جاءت الخريطة
                // من غير تحليل النسخ.
                val clean = if (file == EQ_PREFS) {
                    sanitizeEqSetting(key, value) ?: continue
                } else {
                    value
                }
                when (clean) {
                    is String -> editor.putString(key, clean)
                    is Int -> editor.putInt(key, clean)
                    is Long -> editor.putLong(key, clean)
                    is Float -> editor.putFloat(key, clean)
                    is Boolean -> editor.putBoolean(key, clean)
                    is Set<*> -> editor.putStringSet(
                        key,
                        clean.filterIsInstance<String>().toSet()
                    )
                }
            }
            editor.commit()
        }
    }

    /**
     * ملفات الأغلفة اليدوية الحالية وبايتاتها من التخزين
     * الدائم (جولة 21) بعد ترحيل القديم من الذاكرة
     * المؤقتة؛ وإن تعذّر الترحيل تُجمع النسخة القديمة
     * أيضاً فلا يضيع غلاف من النسخ.
     */
    fun collectManualArtwork(context: Context): Map<String, ByteArray> {
        migrateLegacyManualArtwork(context)
        val collected = mutableMapOf<String, ByteArray>()
        for (dir in listOf(artworkDir(context), manualArtworkDir(context))) {
            val files = dir.listFiles()?.filter {
                it.isFile && isManualArtworkFileName(it.name) &&
                    it.length() in 1..MAX_ARTWORK_BYTES.toLong()
            } ?: continue
            for (file in files) {
                runCatching { file.readBytes() }.getOrNull()
                    ?.let { collected[file.name] = it }
            }
        }
        return collected
    }

    /** ملفات الترجمات الخارجية المحفوظة وبايتاتها — جولة 21. */
    fun collectExternalSubtitles(
        context: Context
    ): Map<String, ByteArray> {
        val dir = externalSubtitleDir(context)
        val files = dir.listFiles()?.filter {
            it.isFile && isExternalSubtitleFileName(it.name) &&
                it.length() in 1..MAX_EXTERNAL_SUBTITLE_BYTES
        } ?: return emptyMap()
        return files.mapNotNull { file ->
            runCatching { file.name to file.readBytes() }.getOrNull()
        }.toMap()
    }

    /**
     * يكتب الأغلفة اليدوية المستعادة إلى ذاكرة هذا الجهاز
     * (مؤقت + إعادة تسمية) ويعيد عدد المكتوب فعلاً.
     */
    fun writeManualArtwork(context: Context, artwork: Map<String, ByteArray>): Int {
        // الجولة 21: المستعاد يهبط في التخزين الدائم لا
        // الذاكرة المؤقتة، فيصمد بعد الاستعادة.
        val dir = manualArtworkDir(context)
        var written = 0
        for ((name, bytes) in artwork) {
            if (!isManualArtworkFileName(name)) continue
            val target = File(dir, name)
            if (target.canonicalFile.parentFile != dir.canonicalFile) continue
            val tmp = File(dir, "$name.restore-tmp")
            val ok = runCatching {
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                true
            }.getOrDefault(false)
            if (ok) written++ else runCatching { tmp.delete() }
        }
        return written
    }

    /**
     * يكتب الترجمات الخارجية المستعادة إلى تخزينها
     * الدائم ويعيد أسماء المكتوب فعلاً — إعادة التوجيه
     * تعتمد عليها فلا تشير لملف غائب.
     */
    fun writeExternalSubtitles(
        context: Context,
        subtitles: Map<String, ByteArray>
    ): Set<String> {
        val dir = externalSubtitleDir(context)
        val written = mutableSetOf<String>()
        for ((name, bytes) in subtitles) {
            if (!isExternalSubtitleFileName(name)) continue
            val target = File(dir, name)
            if (target.canonicalFile.parentFile != dir.canonicalFile) {
                continue
            }
            val tmp = File(dir, "$name.restore-tmp")
            val ok = runCatching {
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                true
            }.getOrDefault(false)
            if (ok) written += name else runCatching { tmp.delete() }
        }
        return written
    }
}
