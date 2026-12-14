package com.example.media

import android.content.Context
import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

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
     * الجولة 24 (حزمة E) — سرعة التشغيل وإبقاء الشاشة
     * مضيئة ووضع التكرار إعدادات ظاهرة في شاشة
     * الإعدادات/المشغّل وكانت خارج النسخ، فتضيع عند
     * تغيير الهاتف رغم وعد «الإعدادات» في الملخص.
     * تدخل الآن بمفاتيحها حصراً وبالتحقق الصارم نفسه.
     * الخلط وحده يبقى خارجاً عمداً: حالته مربوطة
     * بترتيب الطابور الجاري (مصدر واحد)، وزرعه من
     * ملف فوق طابور يعمل يكسر ذلك المصدر — يُقال
     * في تقرير الجولة لا يُدّعى نسخه.
     */
    val PLAYBACK_SETTING_KEYS = listOf(
        "playback_speed",
        "keep_screen_on",
        "repeat_mode"
    )

    /** كل مفاتيح ملف التشغيل المنسوخة (ترجمة + تشغيل). */
    val PLAYBACK_PREFS_KEYS =
        SUBTITLE_SETTING_KEYS + PLAYBACK_SETTING_KEYS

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

    /**
     * مجموعة مفاتيح محفوظة متحقق منها: صالحة فقط،
     * بلا تكرار، بسقف. الجولة 33 (حزمة D): التكرار
     * يُزال قبل السقف — كان يستهلكه فمفتاح صالح
     * وحيد وراء آلاف النسخ من مفتاح واحد يسقط
     * صامتاً من النسخ/الاستعادة.
     */
    internal fun sanitizeWhatsAppSavedKeys(
        values: Collection<*>,
        maxKeys: Int = MAX_WHATSAPP_SAVED_KEYS
    ): Set<String> = values.asSequence()
        .filterIsInstance<String>()
        .mapNotNull { sanitizeWhatsAppSavedKey(it) }
        .distinct()
        .take(maxKeys.coerceAtLeast(0))
        .toSet()

    /**
     * الجولة 33 (حزمة D، صيد أخطاء): قصّ مجموعة
     * مفاتيح محفوظة إلى سقفها بالأحدث — دمج
     * الاستعادة (اتحاد الحالي والمستعاد) كان بلا
     * سقف، فينمو السجل فوق حدّ التصدير نفسه ثم
     * يسقط فائضه عند أول نسخ بترتيب مجموعة
     * عشوائي. مفاتيح `uri|` بلا وقت تُحفظ أولاً
     * (تقليم العمر يبقيها دائماً)، ثم الأحدث
     * وقت تعديل، وكسر التعادل بالمفتاح حتمياً.
     */
    internal fun capWhatsAppSavedKeys(
        keys: Set<String>,
        maxKeys: Int = MAX_WHATSAPP_SAVED_KEYS
    ): Set<String> {
        val cap = maxKeys.coerceAtLeast(0)
        if (keys.size <= cap) return keys
        fun modifiedMs(key: String): Long =
            if (key.startsWith("uri|")) {
                Long.MAX_VALUE
            } else {
                key.substringAfterLast('|', "")
                    .toLongOrNull() ?: 0L
            }
        return keys.sortedWith(
            compareByDescending<String> { modifiedMs(it) }
                .thenBy { it }
        ).take(cap).toSet()
    }

    /** قيم الترجمة الافتراضية عند غيابها من التفضيلات. */
    private val SUBTITLE_SETTING_DEFAULTS: Map<String, Any> = mapOf(
        "subtitle_delay_ms" to 0L,
        "subtitle_color_id" to SUBTITLE_COLOR_OPTIONS.first().id,
        "subtitle_text_size_scale" to 1.0f
    )

    /** قيم إعدادات التشغيل الافتراضية عند غيابها (جولة 24). */
    private val PLAYBACK_SETTING_DEFAULTS: Map<String, Any> = mapOf(
        "playback_speed" to 1.0f,
        "keep_screen_on" to true,
        "repeat_mode" to RepeatState.OFF.name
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
        // جولة 24: سرعة/شاشة/تكرار — نوع صارم ونطاق
        // كقراءة الإقلاع نفسها (تكرار اسم معروف حصراً).
        // الجولة 26: نطاق السرعة 0.25–3.0 بثوابته
        // الواحدة فلا تُقصّ سرعة النسخة عند الاستعادة.
        "playback_speed" -> (value as? Float)
            ?.takeIf { it.isFinite() }
            ?.coerceIn(MIN_PLAYBACK_SPEED, MAX_PLAYBACK_SPEED)
        "keep_screen_on" -> value as? Boolean
        "repeat_mode" -> (value as? String)?.takeIf { name ->
            RepeatState.entries.any { it.name == name }
        }
        else -> null
    }

    /**
     * الجولة 24 (حزمة E) — مفاتيح ملفي الإعدادات
     * العامة المعروفة حصراً عند الاستعادة: كان أي
     * مفتاح غريب في ملف نسخ معدَّل يُزرع في تفضيلات
     * التطبيق كما هو، وقيمة بنوع خاطئ لمفتاح معروف
     * تُسقط صامتاً ثم يمسح `clear()` قيمة الجهاز.
     * الآن: مفتاح مجهول أو نوع خاطئ أو قيمة خارج
     * النطاق = null يُتخطى ويُعدّ في الملخص.
     * التصدير من جهازنا يبقى شاملاً (تفضيلاتنا
     * موثوقة، ومفتاح مستقبلي لا يضيع من النسخ) —
     * الصرامة عند باب الدخول: التحليل والتطبيق.
     */
    internal fun sanitizeKnownSetting(
        file: String,
        key: String,
        value: Any?
    ): Any? = when (file) {
        "vibe_player_checkpoints" -> when (key) {
            "library_sort_video", "library_sort_audio" ->
                (value as? String)?.takeIf { name ->
                    LibrarySort.entries.any { it.name == name }
                }
            "library_sort_video_ascending",
            "library_sort_audio_ascending" -> value as? Boolean
            "library_exclusions" -> (value as? Set<*>)
                ?.filterIsInstance<String>()
                ?.filter {
                    (it.startsWith("folder:") &&
                        it.length > "folder:".length) ||
                        (it.startsWith("track:") &&
                            it.length > "track:".length)
                }
                ?.toSet()
            "person_overrides", "person_cover_hashes",
            "speaker_album_state" -> (value as? Set<*>)
                ?.filterIsInstance<String>()
                ?.filter { it.isNotBlank() }
                ?.toSet()
            // نقاط استئناف القوائم: cp_<حقل>_<معرّف قائمة>
            else -> when {
                key.startsWith("cp_trackId_") &&
                    key.length > "cp_trackId_".length ->
                    (value as? String)?.takeIf {
                        it.isNotBlank() && it.length <= 512
                    }
                key.startsWith("cp_trackTitle_") &&
                    key.length > "cp_trackTitle_".length ->
                    value as? String
                (key.startsWith("cp_pos_") &&
                    key.length > "cp_pos_".length) ||
                    (key.startsWith("cp_dur_") &&
                        key.length > "cp_dur_".length) ->
                    when (value) {
                        is Long -> value.takeIf { it >= 0L }
                        is Int -> value.toLong()
                            .takeIf { it >= 0L }
                        else -> null
                    }
                else -> null
            }
        }
        "aw_player_banners_prefs" -> when (key) {
            "restriction_banner_dismissed",
            "notification_banner_dismissed",
            "notification_banner_last_granted",
            "restriction_banner_last_protected",
            "notification_permission_asked" ->
                value as? Boolean
            else -> null
        }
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
        /**
         * هل حمل الملف إعدادات تشغيل (سرعة/شاشة/تكرار،
         * جولة 24)؟ نسخ أقدم لا يحملها: الاستعادة تترك
         * إعدادات الجهاز الحالية كما هي وتقول ذلك.
         */
        val hasPlaybackSettings: Boolean = false,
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
        /** إعدادات التشغيل (سرعة/شاشة/تكرار) — جولة 24. */
        val playbackSettings: Boolean = false,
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
            val playbackNote = when {
                playbackSettings ->
                    " وإعدادات التشغيل (السرعة وإبقاء الشاشة" +
                        " مضيئة ووضع التكرار)."
                restored ->
                    " ملف النسخ لا يحمل إعدادات التشغيل" +
                        " (السرعة وإبقاء الشاشة مضيئة ووضع" +
                        " التكرار — نسخ أقدم منها) فبقيت" +
                        " إعداداتك الحالية كما هي."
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
                subtitleNote + playbackNote + playCountNote +
                externalSubtitleNote +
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
                // مفاتيح الترجمة والتشغيل المعروفة حصراً
                // وبقيم متحقق منها — الخلط لا يُصدَّر
                // (مربوط بترتيب الطابور الجاري).
                val fileObj = JSONObject()
                for (key in PLAYBACK_PREFS_KEYS) {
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
            // الجولة 31 (حزمة D): غلاف فارغ/فوق الحد/
            // غير JPEG كان يدخل ملف النسخ فيُعدّ في
            // ملخص التصدير ثم ترفضه الاستعادة نفسها
            // (parse يشترط JPEG والحد) — التصدير لا
            // يحمل ما لا تقبله استعادته، كالترجمات.
            if (bytes.isEmpty() ||
                bytes.size > MAX_ARTWORK_BYTES || !isJpeg(bytes)
            ) {
                continue
            }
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

    /**
     * الجولة 24 (حزمة E) — رابط وسائط مستعاد مسموح:
     * مخططاتنا فقط (محتوى/ملف/شبكة). رابط بمخطط
     * غريب (`intent:`/`javascript:`…) في ملف معدَّل
     * لا يدخل المكتبة أصلاً.
     */
    internal fun isAllowedRestoredUri(uri: String): Boolean =
        uri.startsWith("content://") ||
            uri.startsWith("file://") ||
            uri.startsWith("https://") ||
            uri.startsWith("http://")

    /**
     * تنظيف عنصر مستعاد واحد: معرّف/رابط صالحان أو
     * null يُتخطى ويُعدّ؛ مدد/أوقات/أرقام مقصوصة
     * لنطاقها الحقيقي؛ روابط غلاف/ترجمة/مصدر غريبة
     * المخطط تُمسح وحدها لا تُسقط العنصر؛ عنوان
     * فارغ يأخذ بديلاً ظاهراً بدل صف أعمى.
     */
    internal fun sanitizeRestoredItem(
        item: MediaItemData
    ): MediaItemData? {
        if (item.id.isBlank() || item.id.length > 512 ||
            item.mediaUri.isBlank() ||
            item.mediaUri.length > MAX_SETTING_STRING_CHARS ||
            !isAllowedRestoredUri(item.mediaUri)
        ) {
            return null
        }
        return item.copy(
            title = item.title.ifBlank { "بدون عنوان" },
            artworkUri = item.artworkUri.takeIf {
                it.isEmpty() || isAllowedRestoredUri(it)
            } ?: "",
            durationMs = item.durationMs.coerceAtLeast(0L),
            addedAtMs = item.addedAtMs.coerceIn(
                0L, 4_102_444_800_000L
            ),
            trackNumber = item.trackNumber.coerceAtLeast(0),
            discNumber = item.discNumber.coerceAtLeast(0),
            subtitleUri = item.subtitleUri?.takeIf {
                isAllowedRestoredUri(it)
            },
            sourceUrl = item.sourceUrl.takeIf {
                it.startsWith("https://") ||
                    it.startsWith("http://")
            } ?: ""
        )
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
        // جولة 24: إصدار الصيغة رقم صحيح حصراً — نص
        // «1» كان يُحوَّل صامتاً بـ optInt فيمرّ ملف
        // لم نكتبه. والحقول الأساسية الخمسة إلزامية
        // بمصفوفاتها كما كتبها كل نسخ منذ الجولة 12:
        // غيابها أو نوع خاطئ لها كان يُقرأ «قائمة
        // فارغة» فتستعيد الاستعادة فراغاً فوق مكتبة
        // المستخدم. الآن رفض كامل بلا لمس شيء.
        val version = root.opt("formatVersion")
        val versionOk = when (version) {
            is Int -> version == FORMAT_VERSION
            is Long -> version == FORMAT_VERSION.toLong()
            else -> false
        }
        if (!versionOk) return null
        for (key in listOf(
            "audios", "videos", "downloaded",
            "playlists", "history"
        )) {
            if (root.opt(key) !is JSONArray) return null
        }
        // حقول اختيارية (أقدم/أحدث): حاضرة بنوع خاطئ
        // = ملف تالف يُرفض، لا «غائبة» تُقرأ فراغاً
        // يمسح عدّادات/أغلفة/إعدادات الجهاز.
        for (key in listOf(
            "settings", "manualArtwork",
            "externalSubtitles"
        )) {
            val value = root.opt(key)
            if (value != null && value !is JSONObject) {
                return null
            }
        }
        if (root.has("playCounts") &&
            root.opt("playCounts") !is JSONArray
        ) {
            return null
        }
        var skipped = 0

        // معرّف واحد لا يعيش في الصوت والفيديو معاً:
        // دمج الواجهة بـ distinctBy كان يُسقط أحدهما
        // صامتاً. المنزّلة مستثناة (تكرارها للمكتبة
        // مقصود ويُدمج عند العرض).
        val libraryIds = HashSet<String>()
        fun items(
            key: String,
            expectedType: MediaType?
        ): List<MediaItemData>? {
            val arr = root.optJSONArray(key) ?: return null
            if (arr.length() > MAX_ITEMS_PER_LIST) return null
            val (parsed, bad) = parseMediaItemJsonArray(arr.toString())
            skipped += bad
            val seen = HashSet<String>()
            return parsed.mapNotNull { item ->
                val clean = sanitizeRestoredItem(item)
                val ok = clean != null &&
                    (expectedType == null ||
                        clean.mediaType == expectedType) &&
                    seen.add(clean.id) &&
                    (expectedType == null ||
                        libraryIds.add(clean.id))
                if (!ok) skipped++
                if (ok) clean else null
            }
        }

        val audios = items("audios", MediaType.AUDIO) ?: return null
        val videos = items("videos", MediaType.VIDEO) ?: return null
        val downloaded = items("downloaded", null) ?: return null

        val playlistsArr = root.optJSONArray("playlists") ?: return null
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
            val ok = playlist.id.isNotBlank() &&
                playlist.id.length <= 512 &&
                seenPlaylists.add(playlist.id)
            if (!ok) skipped++
            ok
        }.map { playlist ->
            val seenItems = HashSet<String>()
            val cleanItems = playlist.items.mapNotNull { item ->
                val clean = sanitizeRestoredItem(item)
                val ok = clean != null && seenItems.add(clean.id)
                if (!ok) skipped++
                if (ok) clean else null
            }
            // نقطة استئناف تشير لمقطع غير موجود في
            // القائمة أو بموضع خارج مدته نقطة ميتة
            // تُسقط وتُعدّ، لا تُستعاد لتفشل عند
            // أول محاولة استئناف.
            val checkpoint = playlist.checkpoint?.let { cp ->
                val track = cleanItems.firstOrNull {
                    it.id == cp.trackId
                }
                val valid = track != null &&
                    cp.positionMs >= 0L &&
                    (cp.durationMs <= 0L ||
                        cp.positionMs <= cp.durationMs)
                if (!valid) skipped++
                if (valid) {
                    cp.copy(
                        playlistId = playlist.id,
                        positionMs = cp.positionMs,
                        durationMs = if (cp.durationMs > 0L) {
                            cp.durationMs
                        } else {
                            track.durationMs
                        },
                        updatedAt = cp.updatedAt.coerceAtLeast(0L)
                    )
                } else {
                    null
                }
            }
            playlist.copy(
                name = playlist.name.ifBlank { "قائمة بلا اسم" },
                items = cleanItems,
                checkpoint = checkpoint,
                sourceTreeUri = playlist.sourceTreeUri?.takeIf {
                    isSafUri(it)
                }
            )
        }

        val historyArr = root.optJSONArray("history") ?: return null
        // الجولة 21: السجل كان بلا سقف — ملف غريب ضخم
        // يُرفض كله بدل استهلاك ذاكرة بلا حد.
        if (historyArr.length() > MAX_ITEMS_PER_LIST) return null
        val (parsedHistory, badHistory) = parseHistoryJsonArray(historyArr.toString())
        skipped += badHistory
        // جولة 24: التخزين يحتفظ بـ MAX_HISTORY فقط
        // (take صامت عند الحفظ) بينما الواجهة كانت
        // تعرض المستعاد كله حتى إعادة التشغيل ثم
        // يختفي فائضه. القصّ هنا صريح ومعدود،
        // والتكرار بمعرّف المقطع يبقي الأحدث (الأول).
        val seenHistory = HashSet<String>()
        val history = parsedHistory.mapNotNull { entry ->
            val cleanItem = sanitizeRestoredItem(entry.item)
            val ok = cleanItem != null &&
                seenHistory.add(cleanItem.id)
            if (!ok) {
                skipped++
                null
            } else {
                val duration = entry.durationMs.coerceAtLeast(0L)
                entry.copy(
                    item = cleanItem,
                    lastPositionMs = entry.lastPositionMs
                        .coerceAtLeast(0L)
                        .let {
                            if (duration > 0L) {
                                it.coerceAtMost(duration)
                            } else {
                                it
                            }
                        },
                    durationMs = duration,
                    playedAt = entry.playedAt.coerceAtLeast(0L)
                )
            }
        }.let { entries ->
            if (entries.size > LibraryPersistence.MAX_HISTORY) {
                skipped += entries.size -
                    LibraryPersistence.MAX_HISTORY
                entries.take(LibraryPersistence.MAX_HISTORY)
            } else {
                entries
            }
        }

        val settings = mutableMapOf<String, Map<String, Any>>()
        val settingsObj = root.optJSONObject("settings")
        if (settingsObj != null) {
            // جولة 24: ملف إعدادات حاضر بنوع خاطئ ملف
            // تالف يُرفض كله، وملف إعدادات غريب لا
            // نعرفه يُتخطى ويُعدّ لا يُبتلع صامتاً.
            val knownFiles = SETTINGS_PREFS +
                listOf(PLAYBACK_PREFS, WHATSAPP_PREFS)
            val fileKeys = settingsObj.keys()
            while (fileKeys.hasNext()) {
                val file = fileKeys.next()
                if (file !in knownFiles) {
                    skipped++
                } else if (
                    settingsObj.opt(file) !is JSONObject
                ) {
                    return null
                }
            }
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
                    if (isVoiceprintSettingKey(key)) {
                        skipped++
                        continue
                    }
                    val encoded = fileObj.optJSONObject(key)
                    if (encoded == null) {
                        skipped++
                        continue
                    }
                    val decoded = decodeSetting(encoded)
                    // الجولة 22/24: إعداد غريب/فاسد
                    // (مفتاح مجهول، نوع خاطئ، قيمة خارج
                    // النطاق) يُتخطى ويُعدّ في كل الملفات
                    // — لا يُستعاد بصمت ولا يُزرع في
                    // تفضيلات التطبيق. مدخلات مجموعة
                    // فاسدة وحدها تُعدّ ويبقى صالحها.
                    val clean = if (file == EQ_PREFS) {
                        sanitizeEqSetting(key, decoded)
                    } else {
                        sanitizeKnownSetting(file, key, decoded)
                    }
                    if (clean == null) {
                        skipped++
                    } else {
                        if (decoded is Set<*> &&
                            clean is Set<*>
                        ) {
                            skipped += decoded.size - clean.size
                        }
                        values[key] = clean
                    }
                }
                // الجولة 31 (حزمة D، صيد أخطاء): ملف
                // إعدادات كل مفاتيحه فاسدة/غريبة كان
                // يدخل الخريطة فارغاً فيمسح applySettings
                // بـclear() إعدادات الجهاز كلها رغم أن
                // شيئاً صالحاً لم يأتِ من النسخ — الفاسد
                // يُتخطى ويُعدّ ولا يدهس القائم. ملف
                // فارغ أصلاً في النسخ (تفضيلات فارغة
                // عند التصدير) يبقى مرآة صادقة تُصفّر.
                if (values.isNotEmpty() || fileObj.length() == 0) {
                    settings[file] = values
                }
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
                    val clean = if (key in PLAYBACK_PREFS_KEYS) {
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
                // جولة 24: أنواع صارمة — optLong كان
                // يحوّل «5» نصاً و1.9 كسراً إلى عدّاد
                // لم يكن في النسخ.
                fun integral(field: String): Long? =
                    when (val v = obj?.opt(field)) {
                        is Int -> v.toLong()
                        is Long -> v
                        else -> null
                    }
                val itemId = obj?.opt("itemId") as? String
                val type = (obj?.opt("mediaType") as? String)
                    ?.let { name ->
                        MediaType.entries.firstOrNull {
                            it.name == name
                        }
                    }
                val count = integral("count")
                val lastPlayed = integral("lastPlayedAtMs")
                if (obj == null || itemId.isNullOrBlank() ||
                    itemId.length > 512 ||
                    type == null || count == null ||
                    count !in 1..Int.MAX_VALUE.toLong() ||
                    lastPlayed == null ||
                    lastPlayed !in 0L..4_102_444_800_000L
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
            hasSubtitleSettings = settings[PLAYBACK_PREFS]
                ?.keys?.any { it in SUBTITLE_SETTING_KEYS } == true,
            hasPlaybackSettings = settings[PLAYBACK_PREFS]
                ?.keys?.any { it in PLAYBACK_SETTING_KEYS } == true,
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
        playbackSettings: Boolean = false,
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
            playbackSettings = playbackSettings,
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
     * الجولة 24 (حزمة E) — اسم ملف النسخ بتاريخه:
     * اسم ثابت واحد كان يجعل كل تصدير يدهس سابقه
     * في المجلد نفسه أو يلتبس به عند الاستعادة.
     */
    fun backupFileName(exportedAtMs: Long): String {
        val format = java.text.SimpleDateFormat(
            "yyyy-MM-dd", java.util.Locale.US
        )
        return "aw-player-backup-" +
            format.format(java.util.Date(exportedAtMs)) +
            ".json"
    }

    /**
     * تحذير صادق بعد التصدير إن تجاوز الملف حدود
     * الاستعادة نفسها (حجم/أعداد): كان التصدير
     * ينجح بملخص مطمئن ثم ترفض الاستعادة الملف
     * كله عند الحاجة إليه. فارغ = ضمن الحدود.
     */
    fun restoreLimitWarning(
        jsonBytes: Long,
        audios: Int,
        videos: Int,
        downloaded: Int,
        playlists: Int,
        playlistItems: Int,
        manualArtwork: Int,
        externalSubtitles: Int,
        playCounts: Int
    ): String {
        val over = mutableListOf<String>()
        if (jsonBytes > MAX_BACKUP_BYTES) {
            over += "حجم الملف " +
                "${jsonBytes / (1024 * 1024)} ميغابايت" +
                " فوق حد الاستعادة " +
                "${MAX_BACKUP_BYTES / (1024 * 1024)} ميغابايت"
        }
        if (audios > MAX_ITEMS_PER_LIST) over += "مقاطع الصوت"
        if (videos > MAX_ITEMS_PER_LIST) over += "الفيديوهات"
        if (downloaded > MAX_ITEMS_PER_LIST) {
            over += "المنزّلة"
        }
        if (playlists > MAX_PLAYLISTS) over += "قوائم التشغيل"
        if (playlistItems > MAX_TOTAL_PLAYLIST_ITEMS) {
            over += "عناصر قوائم التشغيل"
        }
        if (manualArtwork > MAX_MANUAL_ARTWORK) {
            over += "الأغلفة اليدوية"
        }
        if (externalSubtitles > MAX_EXTERNAL_SUBTITLES) {
            over += "الترجمات الخارجية"
        }
        if (playCounts > MAX_PLAY_COUNTS) {
            over += "عدّادات التشغيل"
        }
        if (over.isEmpty()) return ""
        return " تنبيه مهم: هذا الملف يتجاوز حدود" +
            " الاستعادة (${over.joinToString("، ")})" +
            " — الاستعادة سترفضه كله كما هو. قلّل" +
            " الأغلفة اليدوية/الترجمات المحفوظة أو" +
            " حجم المكتبة ثم صدّر مجدداً."
    }

    /** نتيجة دمج ما وصل أثناء الاستعادة (جولة 25). */
    data class RestoreArrivalMerge(
        /** صوت نهائي: الواصل أثناء الاستعادة ثم المستعاد. */
        val audios: List<MediaItemData>,
        /** فيديو نهائي بالترتيب نفسه. */
        val videos: List<MediaItemData>,
        /** منزّلة نهائية (واصل dl_ في المقدمة). */
        val downloaded: List<MediaItemData>,
        /** كم عنصراً حُفظ لأنه وصل أثناء الاستعادة. */
        val preservedCount: Int
    )

    /**
     * الجولة 25 (حزمة C، باقٍ موثق من الجولة 24):
     * سباق اكتمال تنزيل جارٍ أثناء استعادة نسخة
     * احتياطية. الاستعادة تكتب التخزين من خيط خلفي
     * ثم تستبدل حالة الواجهة على الرئيسي؛ تنزيل
     * يكمل بينهما كان يدخل المكتبة وقائمة التحميلات
     * والتخزين ثم تمحوه الاستعادة كلها صامتاً رغم
     * ملفه المحفوظ وحالته «مكتمل» — وحفظه المؤجل
     * قد يكتب فوق المستعاد فيتباعد التخزين عن
     * الواجهة حتى الإقلاع التالي.
     *
     * الحكم: الاستعادة تستبدل ما كان موجوداً لحظة
     * بدئها ([snapshotIds])؛ ما وصل بعدها (تنزيل
     * اكتمل، استيراد، مسح) ليس من النسخ ولا مما
     * أكّد المستخدم استبداله، فيُحفظ في المقدمة
     * ويُعاد حفظه بعد تطبيق الاستعادة. عنصر في
     * النسخ نفسها لا يُكرَّر، وواصل حُذف قبل التطبيق
     * لا يُبعث (غيابه من الحالة الجارية حكمُه).
     */
    fun mergeArrivalsDuringRestore(
        snapshotIds: Set<String>,
        currentAudios: List<MediaItemData>,
        currentVideos: List<MediaItemData>,
        restoredAudios: List<MediaItemData>,
        restoredVideos: List<MediaItemData>,
        restoredDownloaded: List<MediaItemData>
    ): RestoreArrivalMerge {
        val restoredIds = (restoredAudios + restoredVideos +
            restoredDownloaded).mapTo(HashSet()) { it.id }
        val arrivals = (currentAudios + currentVideos)
            .filter { it.id !in snapshotIds && it.id !in restoredIds }
            .distinctBy { it.id }
        val arrivalAudios = arrivals.filter {
            it.mediaType == MediaType.AUDIO
        }
        val arrivalVideos = arrivals.filter {
            it.mediaType == MediaType.VIDEO
        }
        val arrivalDownloaded = arrivals.filter {
            it.id.startsWith("dl_")
        }
        return RestoreArrivalMerge(
            audios = (arrivalAudios + restoredAudios +
                restoredDownloaded.filter {
                    it.mediaType == MediaType.AUDIO
                }).distinctBy { it.id },
            videos = (arrivalVideos + restoredVideos +
                restoredDownloaded.filter {
                    it.mediaType == MediaType.VIDEO
                }).distinctBy { it.id },
            downloaded = (arrivalDownloaded + restoredDownloaded)
                .distinctBy { it.id },
            preservedCount = arrivals.size
        )
    }

    /**
     * قوائم بعد الاستعادة كما بعد إقلاع جديد: أسماء
     * القائمتين المدمجتين مصححة، وعناصر «التحميلات»
     * مدمجة مع قائمة المنزّلة المستعادة (كانت
     * تنقص حتى إعادة التشغيل)، والمدمجتان موجودتان
     * دائماً ولو غابتا من النسخ.
     */
    fun ensureBuiltinPlaylistsForRestore(
        playlists: List<Playlist>,
        downloaded: List<MediaItemData>
    ): List<Playlist> {
        val result = playlists.map { playlist ->
            when (playlist.id) {
                "fav_playlist" -> playlist.copy(
                    name = builtinPlaylistName(playlist.id)
                )
                "downloads_playlist" -> playlist.copy(
                    name = builtinPlaylistName(playlist.id),
                    items = (downloaded + playlist.items)
                        .distinctBy { it.id }
                )
                else -> playlist
            }
        }.toMutableList()
        if (result.none { it.id == "fav_playlist" }) {
            result.add(
                0,
                Playlist(
                    id = "fav_playlist",
                    name = builtinPlaylistName("fav_playlist"),
                    description =
                        "المقاطع الصوتية والفيديوهات المفضلة لديك",
                    items = emptyList()
                )
            )
        }
        if (result.none { it.id == "downloads_playlist" }) {
            result.add(
                Playlist(
                    id = "downloads_playlist",
                    name = builtinPlaylistName(
                        "downloads_playlist"
                    ),
                    description =
                        "الملفات المحمّلة مباشرة على الجهاز",
                    items = downloaded
                )
            )
        }
        return result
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
        collected[PLAYBACK_PREFS] =
            PLAYBACK_PREFS_KEYS.associateWith { key ->
                sanitizeSubtitleSetting(key, playback[key])
                    ?: SUBTITLE_SETTING_DEFAULTS[key]
                    ?: PLAYBACK_SETTING_DEFAULTS.getValue(key)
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
     * والتشغيل المتحقق منها فقط — خلط الجهاز لا
     * يُمسح، ونسخ قديم بلا مفاتيحها لا يلمسها.
     */
    /**
     * الجولة 25 (حزمة E): يعيد نجاح كل عمليات commit —
     * كان فشل حفظ الإعدادات صامتاً والملخص يدّعي
     * استعادتها كاملة.
     */
    fun applySettings(
        context: Context,
        settings: Map<String, Map<String, Any>>
    ): Boolean {
        var allCommitted = true
        for ((file, values) in settings) {
            if (file == PLAYBACK_PREFS) {
                val editor = context.getSharedPreferences(
                    file, Context.MODE_PRIVATE
                ).edit()
                var changed = false
                for (key in PLAYBACK_PREFS_KEYS) {
                    val clean = sanitizeSubtitleSetting(
                        key, values[key]
                    ) ?: continue
                    when (clean) {
                        is Long -> editor.putLong(key, clean)
                        is Float -> editor.putFloat(key, clean)
                        is String -> editor.putString(key, clean)
                        is Boolean -> editor.putBoolean(key, clean)
                    }
                    changed = true
                }
                if (changed && !editor.commit()) {
                    allCommitted = false
                }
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
                    if (!prefs.edit().putStringSet(
                            WHATSAPP_SAVED_KEYS_KEY,
                            // الجولة 33: الاتحاد مقصوص
                            // بالأحدث إلى سقف التصدير.
                            capWhatsAppSavedKeys(
                                sanitizeWhatsAppSavedKeys(
                                    current
                                ) + restored
                            )
                        ).commit()
                    ) {
                        allCommitted = false
                    }
                }
                continue
            }
            if (file !in SETTINGS_PREFS) continue
            val editor = context.getSharedPreferences(file, Context.MODE_PRIVATE)
                .edit().clear()
            for ((key, value) in values) {
                if (isVoiceprintSettingKey(key)) continue
                // دفاع ثانٍ: كل ملف بمفاتيحه المعروفة
                // المتحقق منها حصراً حتى لو جاءت الخريطة
                // من غير تحليل النسخ (جولة 24).
                val clean = if (file == EQ_PREFS) {
                    sanitizeEqSetting(key, value) ?: continue
                } else {
                    sanitizeKnownSetting(file, key, value)
                        ?: continue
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
            if (!editor.commit()) allCommitted = false
        }
        return allCommitted
    }

    /** ملفات مجموعة للنسخ + كم ملفاً مؤهلاً تُخطي ولماذا يُقال. */
    data class CollectedFiles(
        val files: Map<String, ByteArray>,
        val skipped: Int
    )

    /**
     * الجولة 25 (حزمة E): كتابة بايتات النسخ على دفعات
     * مع إبلاغ تقدم — الكتابة الواحدة الصامتة كانت بلا
     * تقدم في الإشعار والواجهة، و`toByteArray` يُحسب
     * مرتين. يعيد عدد البايتات المكتوبة.
     */
    fun writeBytesChunked(
        output: java.io.OutputStream,
        bytes: ByteArray,
        chunkBytes: Int = 64 * 1024,
        onProgress: (writtenBytes: Long, totalBytes: Long) -> Unit =
            { _, _ -> }
    ): Long {
        val step = chunkBytes.coerceAtLeast(1)
        var offset = 0
        while (offset < bytes.size) {
            val length = minOf(step, bytes.size - offset)
            output.write(bytes, offset, length)
            offset += length
            onProgress(offset.toLong(), bytes.size.toLong())
        }
        output.flush()
        return offset.toLong()
    }

    /**
     * ملفات الأغلفة اليدوية الحالية وبايتاتها من التخزين
     * الدائم (جولة 21) بعد ترحيل القديم من الذاكرة
     * المؤقتة؛ وإن تعذّر الترحيل تُجمع النسخة القديمة
     * أيضاً فلا يضيع غلاف من النسخ.
     */
    fun collectManualArtwork(
        context: Context
    ): Map<String, ByteArray> =
        collectManualArtworkWithSkipped(context).files

    /**
     * الجولة 25 (حزمة E): غلاف يدوي أكبر من الحد أو
     * فارغ أو غير مقروء كان يُستبعد من التصدير صامتاً
     * فيظن المستخدم أن أغلفته كلها في النسخ. الآن يُعدّ
     * ويُقال في ملخص التصدير.
     */
    fun collectManualArtworkWithSkipped(
        context: Context
    ): CollectedFiles {
        migrateLegacyManualArtwork(context)
        val collected = mutableMapOf<String, ByteArray>()
        val candidateNames = mutableSetOf<String>()
        for (dir in listOf(artworkDir(context), manualArtworkDir(context))) {
            val files = dir.listFiles()?.filter {
                it.isFile && isManualArtworkFileName(it.name)
            } ?: continue
            for (file in files) {
                candidateNames += file.name
                if (file.length() !in
                    1..MAX_ARTWORK_BYTES.toLong()
                ) {
                    continue
                }
                // الجولة 31 (حزمة D): غلاف غير JPEG
                // (كتابة ممزقة/ملف غريب بالاسم نفسه)
                // كان يُجمع ويُعدّ في ملخص التصدير ثم
                // ترفضه الاستعادة — يُعدّ متخطى هنا
                // بصدق، وتوأمه الصالح في المجلد الآخر
                // لا يدهسه الفاسد أياً كان ترتيبهما.
                val bytes = runCatching { file.readBytes() }
                    .getOrNull()
                if (bytes != null && isJpeg(bytes)) {
                    collected[file.name] = bytes
                }
            }
        }
        // الاسم نفسه في المجلدين: نسخة صالحة واحدة تكفي
        // فلا يُعدّ متخطى بسبب توأمه الفاسد/الكبير.
        val skipped = candidateNames.count { it !in collected }
        return CollectedFiles(collected, skipped)
    }

    /** ملفات الترجمات الخارجية المحفوظة وبايتاتها — جولة 21. */
    fun collectExternalSubtitles(
        context: Context
    ): Map<String, ByteArray> =
        collectExternalSubtitlesWithSkipped(context).files

    /** كالأغلفة: ترجمة فوق الحد/غير مقروءة تُعدّ وتُقال. */
    fun collectExternalSubtitlesWithSkipped(
        context: Context
    ): CollectedFiles {
        val dir = externalSubtitleDir(context)
        val files = dir.listFiles()?.filter {
            it.isFile && isExternalSubtitleFileName(it.name)
        } ?: return CollectedFiles(emptyMap(), 0)
        val collected = mutableMapOf<String, ByteArray>()
        var skipped = 0
        for (file in files) {
            if (file.length() !in 1..MAX_EXTERNAL_SUBTITLE_BYTES) {
                skipped++
                continue
            }
            val bytes = runCatching { file.readBytes() }
                .getOrNull()
            // الجولة 31 (حزمة D): كالأغلفة — ترجمة
            // محتواها لا يطابق امتدادها (ممّزقة/غريبة)
            // كانت تُصدَّر وتُعدّ ثم ترفضها الاستعادة
            // بفحص الشمّ نفسه؛ تُعدّ متخطاة عند
            // التصدير فالملخص صادق من أوله.
            val sniffed = bytes?.let {
                sniffExternalSubtitleFormat(
                    it.copyOf(
                        minOf(it.size, SUBTITLE_SNIFF_HEAD_BYTES)
                    )
                )
            }
            if (bytes == null || sniffed == null ||
                sniffed != externalSubtitleFormatOfName(file.name)
            ) {
                skipped++
            } else {
                collected[file.name] = bytes
            }
        }
        return CollectedFiles(collected, skipped)
    }

    /**
     * الجولة 27 (حزمة D): كتابة ملف مستعاد بمؤقت
     * متزامن (`fd.sync`) ثم إعادة تسمية — موت العملية
     * منتصفها يبقي الهدف إما القديم كاملاً أو الجديد
     * كاملاً لا ممزقاً، والمؤقت اليتيم يُكنس عند بدء
     * الاستعادة التالية ([sweepRestoreTmp]).
     */
    private fun writeRestoredFile(
        dir: File,
        name: String,
        bytes: ByteArray
    ): Boolean =
        stageRestoredFile(dir, name, bytes) &&
            renameStagedRestoreFile(dir, name)

    /** كتابة مؤقت الاستعادة متزامناً دون إعادة تسمية. */
    private fun stageRestoredFile(
        dir: File,
        name: String,
        bytes: ByteArray
    ): Boolean {
        val target = File(dir, name)
        if (target.canonicalFile.parentFile !=
            dir.canonicalFile
        ) {
            return false
        }
        val tmp = File(dir, "$name.restore-tmp")
        val ok = runCatching {
            FileOutputStream(tmp).use { out ->
                out.write(bytes)
                out.flush()
                runCatching { out.fd.sync() }
            }
            true
        }.getOrDefault(false)
        if (!ok) runCatching { tmp.delete() }
        return ok
    }

    /** إعادة تسمية مؤقت مستعاد إلى هدفه النهائي. */
    private fun renameStagedRestoreFile(
        dir: File,
        name: String
    ): Boolean {
        val target = File(dir, name)
        if (target.canonicalFile.parentFile !=
            dir.canonicalFile
        ) {
            return false
        }
        val tmp = File(dir, "$name.restore-tmp")
        if (!tmp.isFile) return false
        val renamed = runCatching {
            if (!tmp.renameTo(target)) {
                // الجولة 31: كسجلّ الاستعادة — النسخ
                // يقصّ الهدف القديم أولاً ففشل منتصفه
                // يتركه ممزقاً؛ حذف ثم إعادة تسمية
                // قبل النسخ آخر ملاذ.
                runCatching { target.delete() }
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                }
            }
            target.isFile
        }.getOrDefault(false)
        // بعد نجاح النسخ فقط: المؤقت المتبقي يُكنس،
        // وعند الفشل يبقى لإعادة محاولة الإنهاء.
        if (renamed) runCatching { tmp.delete() }
        return renamed
    }

    /** كنس مؤقتات استعادة يتيمة من موت عملية سابقة. */
    private fun sweepRestoreTmp(dir: File) {
        dir.listFiles()?.forEach { orphan ->
            if (orphan.isFile &&
                orphan.name.endsWith(".restore-tmp")
            ) {
                runCatching { orphan.delete() }
            }
        }
    }

    /**
     * يكتب الأغلفة اليدوية المستعادة إلى ذاكرة هذا الجهاز
     * (مؤقت + إعادة تسمية) ويعيد عدد المكتوب فعلاً.
     */
    fun writeManualArtwork(context: Context, artwork: Map<String, ByteArray>): Int {
        // الجولة 21: المستعاد يهبط في التخزين الدائم لا
        // الذاكرة المؤقتة، فيصمد بعد الاستعادة.
        val dir = manualArtworkDir(context)
        sweepRestoreTmp(dir)
        var written = 0
        for ((name, bytes) in artwork) {
            if (!isManualArtworkFileName(name)) continue
            if (writeRestoredFile(dir, name, bytes)) written++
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
        sweepRestoreTmp(dir)
        val written = mutableSetOf<String>()
        for ((name, bytes) in subtitles) {
            if (!isExternalSubtitleFileName(name)) continue
            // الجولة 27: المستعاد يمرّ بمعالجة الحفظ
            // نفسها (ترميز UTF-8 ورفع تنسيق ASS) —
            // كان يُكتب خاماً فنسخة من قبل الجولة 26
            // تعيد ترجمة مجرّدة/مشوّهة رغم إصلاحهما.
            val format = externalSubtitleFormatOfName(name)
            val stored = if (format != null) {
                storedExternalSubtitleBytes(format, bytes)
            } else {
                bytes
            }
            if (writeRestoredFile(dir, name, stored)) {
                written += name
            }
        }
        return written
    }

    // الجولة 28 (حزمة D) — سجلّ استعادة (journal) يضيّق
    // نافذة «الإعدادات والأغلفة/الترجمات خارج معاملة
    // المكتبة» (حدّ الجولة 27): قبلها كانت الملفات
    // تُكتب نهائياً قبل المعاملة والإعدادات بعدها،
    // فموت العملية بينهما يترك مكتبة قديمة بأغلفة
    // جديدة أو مكتبة جديدة بإعدادات قديمة حتى يعيد
    // الاستئناف الاستعادة كاملة. الآن:
    // 1) تجهيز: ملفات بمؤقتات متزامنة بلا إعادة تسمية
    //    + سجلّ «staged» يحمل أسماءها والإعدادات.
    // 2) معاملة المكتبة، ثم السجلّ «committed» متزامناً.
    // 3) إنهاء: إعادة تسمية الملفات + تطبيق الإعدادات
    //    + حذف السجلّ.
    // موت قبل الالتزام: الإقلاع التالي يرمي التجهيز
    // فتبقى الحالة القديمة كاملة. موت بعده: الإقلاع
    // يكمل الإنهاء من السجلّ. النافذة الباقية هي بين
    // التزام المعاملة وكتابة «committed» وحدها
    // (ميلي ثوانٍ) بدل مدة كتابة الملفات والإعدادات.
    private const val RESTORE_JOURNAL_FILE =
        "restore-journal.json"

    /** ما جُهّز فعلاً من ملفات الاستعادة. */
    data class StagedRestore(
        val artworkNames: Set<String>,
        val subtitleNames: Set<String>
    )

    /** نتيجة إنهاء استعادة ملتزمة. */
    data class FinishedRestore(
        val artworkWritten: Int,
        val subtitleNames: Set<String>,
        val settingsCommitted: Boolean,
        // الجولة 29: بقاء السجلّ بعد الإنهاء يعني إعادة
        // تطبيق إعداداته عند الإقلاع التالي فوق تغييرات
        // المستخدم — يُقال في الملخص لا يُبتلع.
        val journalCleared: Boolean = true
    )

    private fun restoreJournalFile(context: Context): File =
        File(context.filesDir, RESTORE_JOURNAL_FILE)

    private fun writeRestoreJournal(
        context: Context,
        phase: String,
        artworkNames: Collection<String>,
        subtitleNames: Collection<String>,
        settings: Map<String, Map<String, Any>>
    ): Boolean {
        val root = JSONObject()
        root.put("phase", phase)
        root.put("artwork", JSONArray(artworkNames.toList()))
        root.put("subtitles", JSONArray(subtitleNames.toList()))
        val settingsObj = JSONObject()
        for ((file, values) in settings) {
            val fileObj = JSONObject()
            for ((key, value) in values) {
                encodeSetting(value)?.let { fileObj.put(key, it) }
            }
            settingsObj.put(file, fileObj)
        }
        root.put("settings", settingsObj)
        val target = restoreJournalFile(context)
        val tmp = File(
            context.filesDir, "$RESTORE_JOURNAL_FILE.tmp"
        )
        val written = runCatching {
            FileOutputStream(tmp).use { out ->
                out.write(root.toString().toByteArray(Charsets.UTF_8))
                out.flush()
                runCatching { out.fd.sync() }
            }
            if (!tmp.renameTo(target)) {
                // الجولة 31 (حزمة D، بقية عيب كونان):
                // النسخ فوق الهدف يقصّه أولاً — فشل
                // منتصفه (قرص ممتلئ) يترك سجلاً ممزقاً
                // لا «staged» ولا «committed» فيضيع
                // إنهاء استعادة التزمت مكتبتها. حذف
                // الهدف ثم إعادة التسمية أولاً، والنسخ
                // آخر ملاذ فقط.
                runCatching { target.delete() }
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                }
            }
            // الجولة 29: النجاح بوجود الهدف فعلاً، لا
            // بغياب استثناء وحده. الجولة 31: ووجوده
            // وحده لا يكفي — هدف قديم باقٍ (تعليم
            // «committed» فشلت إعادة تسميته وبقي
            // «staged») كان يُقرأ نجاحاً. القراءة
            // الراجعة تتحقق من الطور والأسماء كما
            // كُتبت الآن حرفياً.
            val readBack = readRestoreJournal(context)
            readBack != null && readBack.phase == phase &&
                readBack.artworkNames.toSet() ==
                artworkNames.toSet() &&
                readBack.subtitleNames.toSet() ==
                subtitleNames.toSet()
        }.getOrDefault(false)
        // مؤقت متبقٍّ (نسخ احتياطي أو فشل منتصف الكتابة)
        // يُكنس دائماً فلا يلتبس بسجلّ جزئي لاحقاً.
        runCatching { tmp.delete() }
        return written
    }

    private data class RestoreJournal(
        val phase: String,
        val artworkNames: List<String>,
        val subtitleNames: List<String>,
        val settings: Map<String, Map<String, Any>>
    )

    private fun readRestoreJournal(
        context: Context
    ): RestoreJournal? {
        val file = restoreJournalFile(context)
        if (!file.isFile) return null
        return runCatching {
            val root = JSONObject(
                file.readText(Charsets.UTF_8)
            )
            fun names(key: String): List<String> {
                val arr = root.optJSONArray(key)
                    ?: return emptyList()
                return (0 until arr.length())
                    .mapNotNull { arr.opt(it) as? String }
            }
            val settings = mutableMapOf<String, Map<String, Any>>()
            val settingsObj = root.optJSONObject("settings")
            if (settingsObj != null) {
                for (fileName in settingsObj.keys()) {
                    val fileObj =
                        settingsObj.optJSONObject(fileName)
                            ?: continue
                    val values = mutableMapOf<String, Any>()
                    for (key in fileObj.keys()) {
                        val encoded =
                            fileObj.optJSONObject(key) ?: continue
                        decodeSetting(encoded)?.let {
                            values[key] = it
                        }
                    }
                    settings[fileName] = values
                }
            }
            RestoreJournal(
                phase = root.optString("phase"),
                artworkNames = names("artwork"),
                subtitleNames = names("subtitles"),
                settings = settings
            )
        }.getOrNull()
    }

    /**
     * تجهيز ملفات الاستعادة وإعداداتها في السجلّ دون
     * لمس أي هدف نهائي. سجلّ سابق (استعادة ماتت ولم
     * يُستردّ بعد) يُحسم أولاً كالإقلاع تماماً.
     */
    fun stageRestore(
        context: Context,
        artwork: Map<String, ByteArray>,
        subtitles: Map<String, ByteArray>,
        settings: Map<String, Map<String, Any>>
    ): StagedRestore {
        recoverRestoreJournal(context)
        val artworkDir = manualArtworkDir(context)
        sweepRestoreTmp(artworkDir)
        val stagedArtwork = mutableSetOf<String>()
        for ((name, bytes) in artwork) {
            if (!isManualArtworkFileName(name)) continue
            if (stageRestoredFile(artworkDir, name, bytes)) {
                stagedArtwork += name
            }
        }
        val subtitleDir = externalSubtitleDir(context)
        sweepRestoreTmp(subtitleDir)
        val stagedSubtitles = mutableSetOf<String>()
        for ((name, bytes) in subtitles) {
            if (!isExternalSubtitleFileName(name)) continue
            val format = externalSubtitleFormatOfName(name)
            val stored = if (format != null) {
                storedExternalSubtitleBytes(format, bytes)
            } else {
                bytes
            }
            if (stageRestoredFile(subtitleDir, name, stored)) {
                stagedSubtitles += name
            }
        }
        // الجولة 29 (عيب كونان): فشل كتابة السجلّ كان
        // صامتاً فيمضي المستدعي لمعاملة المكتبة ثم يعود
        // الإنهاء بلا سجلّ بنجاح إعدادات كاذب. الآن رمي
        // صريح قبل المعاملة (restoreCommitted ما زال
        // false فرسالة «لم يتغير شيء» صادقة)، بعد تنظيف
        // المؤقتات المجهّزة والسجلّ الجزئي.
        val journalWritten = writeRestoreJournal(
            context, "staged",
            stagedArtwork, stagedSubtitles, settings
        )
        if (!journalWritten) {
            stagedArtwork.forEach { name ->
                runCatching {
                    File(artworkDir, "$name.restore-tmp").delete()
                }
            }
            stagedSubtitles.forEach { name ->
                runCatching {
                    File(subtitleDir, "$name.restore-tmp").delete()
                }
            }
            runCatching { restoreJournalFile(context).delete() }
            runCatching {
                File(
                    context.filesDir,
                    "$RESTORE_JOURNAL_FILE.tmp"
                ).delete()
            }
            throw IllegalStateException(
                "restore journal write failed"
            )
        }
        return StagedRestore(stagedArtwork, stagedSubtitles)
    }

    /**
     * تعليم السجلّ ملتزماً بعد معاملة المكتبة مباشرة —
     * من هنا موت العملية يُكمل عند الإقلاع لا يُرمى.
     *
     * الجولة 29 (عيب كونان): يعيد نجاح التعليم مع إعادة
     * محاولة — فشله الصامت كان يُبقي السجلّ «staged»
     * فيُرمى عند الإقلاع رغم التزام المعاملة. عند
     * الفشل على المستدعي الإنهاء فوراً في العملية
     * نفسها والإبلاغ بصدق، لا ادعاء إكمال عند الإقلاع.
     */
    fun markRestoreCommitted(context: Context): Boolean {
        val journal = readRestoreJournal(context) ?: return false
        if (journal.phase == "committed") return true
        repeat(3) {
            if (writeRestoreJournal(
                    context, "committed",
                    journal.artworkNames, journal.subtitleNames,
                    journal.settings
                )
            ) {
                return true
            }
        }
        return false
    }

    /**
     * إنهاء استعادة ملتزمة: إعادة تسمية المجهّز وتطبيق
     * الإعدادات وحذف السجلّ. يُحذف السجلّ حتى مع فشل
     * جزئي يُعدّ ويُقال — بقاؤه كان يعيد تطبيق إعدادات
     * قديمة فوق تغييرات المستخدم عند كل إقلاع.
     */
    fun finishStagedRestore(context: Context): FinishedRestore {
        // الجولة 29 (عيب كونان): بلا سجلّ لا شيء أُنهي —
        // settingsCommitted=false أبداً لا نجاح كاذب.
        // الجولة 31 (بقيته): سجلّ حاضر غير مقروء
        // (تالف/فشل قراءة عابر) ليس «ممسوحاً» —
        // journalCleared=false فيُقال بقاؤه في
        // الملخص بدل ادعاء نظافة لم تحدث، والإقلاع
        // التالي يحسمه (إنهاء أو كنس).
        val journal = readRestoreJournal(context)
            ?: return FinishedRestore(
                0, emptySet(), false,
                journalCleared =
                !restoreJournalFile(context).exists()
            )
        val artworkDir = manualArtworkDir(context)
        var artworkWritten = 0
        for (name in journal.artworkNames) {
            if (!isManualArtworkFileName(name)) continue
            if (renameStagedRestoreFile(artworkDir, name)) {
                artworkWritten++
            }
        }
        val subtitleDir = externalSubtitleDir(context)
        val subtitleNames = mutableSetOf<String>()
        for (name in journal.subtitleNames) {
            if (!isExternalSubtitleFileName(name)) continue
            if (renameStagedRestoreFile(subtitleDir, name)) {
                subtitleNames += name
            }
        }
        val settingsCommitted =
            applySettings(context, journal.settings)
        // حذف السجلّ بقيمة معلنة: فشله يعني إعادة تطبيق
        // عند الإقلاع، فيُعاد ويُقال في الملخص.
        val journalFile = restoreJournalFile(context)
        var journalCleared = !journalFile.exists()
        repeat(2) {
            if (!journalCleared) {
                journalCleared =
                    runCatching { journalFile.delete() }
                        .getOrDefault(false) ||
                        !journalFile.exists()
            }
        }
        return FinishedRestore(
            artworkWritten, subtitleNames, settingsCommitted,
            journalCleared
        )
    }

    /**
     * رمي تجهيز لم يلتزم (فشل/إلغاء قبل المعاملة أو
     * موت قبلها): مؤقتات وسجلّ يُحذفان والحالة القائمة
     * لم تُلمس أصلاً.
     */
    fun discardStagedRestore(context: Context) {
        val journal = readRestoreJournal(context)
        if (journal != null && journal.phase == "committed") {
            // ملتزم لا يُرمى أبداً — يُنهى.
            finishStagedRestore(context)
            return
        }
        val artworkDir = manualArtworkDir(context)
        journal?.artworkNames?.forEach { name ->
            if (isManualArtworkFileName(name)) {
                runCatching {
                    File(artworkDir, "$name.restore-tmp").delete()
                }
            }
        }
        val subtitleDir = externalSubtitleDir(context)
        journal?.subtitleNames?.forEach { name ->
            if (isExternalSubtitleFileName(name)) {
                runCatching {
                    File(subtitleDir, "$name.restore-tmp").delete()
                }
            }
        }
        runCatching { restoreJournalFile(context).delete() }
    }

    /**
     * حسم سجلّ استعادة عند الإقلاع قبل قراءة أي حالة:
     * «staged» يُرمى (المعاملة لم تلتزم)، «committed»
     * يُنهى (المعاملة التزمت والموت قطع الإنهاء)،
     * وسجلّ تالف يُحذف مع مؤقتاته فلا يعلّق الإقلاع.
     */
    fun recoverRestoreJournal(context: Context) {
        val file = restoreJournalFile(context)
        if (!file.isFile) return
        val journal = readRestoreJournal(context)
        when (journal?.phase) {
            "committed" -> finishStagedRestore(context)
            "staged" -> discardStagedRestore(context)
            else -> {
                sweepRestoreTmp(manualArtworkDir(context))
                sweepRestoreTmp(externalSubtitleDir(context))
                runCatching { file.delete() }
            }
        }
    }
}
