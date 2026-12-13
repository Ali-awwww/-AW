package com.example.media

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R

/**
 * الجولة 21 (حزمة E — مقارنة قمة الفئة): وصول من
 * الشاشة الرئيسية. الويدجت قياسي عند القمة (VLC
 * وPoweramp وRetro) والاختصارات تختصر مهام علي
 * الثلاث — تحميل واستماع وتشغيل — إلى ضغطة مطوّلة
 * ثم نقرة، بدل فتح التطبيق ثم تبديل التبويب.
 * كان الغياب كاملاً: لا ويدجت ولا اختصارات في
 * الشجرة (بحث widget/shortcut بلا نتيجة إنتاجية).
 *
 * صدق الحالة: الويدجت لا يدّعي تشغيلاً لا يعرفه.
 * إن ماتت العملية وبقي عنوان محفوظ ظهر العنوان مع
 * «اضغط للفتح» وأيقونة تشغيل، ونقرة التشغيل تفتح
 * تبويب الاستماع بدل زر ميت لا يفعل شيئاً.
 */

/** مفتاح تبويب الاختصار في نية الفتح. */
const val EXTRA_SHORTCUT_TAB: String = "aw_shortcut_tab"

/** قيم الاختصارات الثابتة في shortcuts.xml. */
internal const val SHORTCUT_TAB_DOWNLOADER: String = "downloader"
internal const val SHORTCUT_TAB_MUSIC: String = "music"
internal const val SHORTCUT_TAB_VIDEOS: String = "videos"

/** قيمة اختصار → تبويب؛ قيمة مجهولة لا تفتح شيئاً. */
fun shortcutTabFor(value: String?): AppTab? = when (value) {
    SHORTCUT_TAB_DOWNLOADER -> AppTab.DOWNLOADER
    SHORTCUT_TAB_MUSIC -> AppTab.MUSIC
    SHORTCUT_TAB_VIDEOS -> AppTab.VIDEOS
    else -> null
}

/** أوامر أزرار الويدجت. */
enum class HomeWidgetCommand { TOGGLE, NEXT, PREVIOUS, REWIND }

internal const val ACTION_WIDGET_TOGGLE: String =
    "com.example.media.widget.TOGGLE"
internal const val ACTION_WIDGET_NEXT: String =
    "com.example.media.widget.NEXT"
internal const val ACTION_WIDGET_PREVIOUS: String =
    "com.example.media.widget.PREVIOUS"
internal const val ACTION_WIDGET_REWIND: String =
    "com.example.media.widget.REWIND"

/** فعل البث → أمر؛ فعل مجهول يُتجاهَل. */
fun homeWidgetCommandFor(action: String?): HomeWidgetCommand? =
    when (action) {
        ACTION_WIDGET_TOGGLE -> HomeWidgetCommand.TOGGLE
        ACTION_WIDGET_NEXT -> HomeWidgetCommand.NEXT
        ACTION_WIDGET_PREVIOUS -> HomeWidgetCommand.PREVIOUS
        ACTION_WIDGET_REWIND -> HomeWidgetCommand.REWIND
        else -> null
    }

/** ما يعرضه الويدجت فعلاً — درز نقي قابل للاختبار. */
data class HomeWidgetState(
    val title: String,
    val subtitle: String,
    val isPlaying: Boolean,
    val hasActiveQueue: Boolean
)

/**
 * حالة الويدجت الصادقة:
 * - طابور حي: العنوان الجاري وحالة التشغيل الحقيقية.
 * - لا طابور لكن عنوان أخير محفوظ: العنوان مع
 *   «اضغط للفتح» وبلا ادعاء تشغيل.
 * - لا شيء: اسم التطبيق ومهامه الثلاث.
 */
fun resolveHomeWidgetState(
    currentTitle: String?,
    currentArtist: String?,
    isPlaying: Boolean,
    hasActiveQueue: Boolean,
    lastTitle: String?,
    lastArtist: String?
): HomeWidgetState = when {
    hasActiveQueue && !currentTitle.isNullOrBlank() ->
        HomeWidgetState(
            title = currentTitle,
            subtitle = currentArtist?.takeIf { it.isNotBlank() }
                ?: "مشغل AW",
            isPlaying = isPlaying,
            hasActiveQueue = true
        )
    !lastTitle.isNullOrBlank() -> HomeWidgetState(
        title = lastTitle,
        subtitle = listOfNotNull(
            lastArtist?.takeIf { it.isNotBlank() },
            "اضغط للفتح"
        ).joinToString(" • "),
        isPlaying = false,
        hasActiveQueue = false
    )
    else -> HomeWidgetState(
        title = "مشغل AW",
        subtitle = "تحميل • استماع • تشغيل",
        isPlaying = false,
        hasActiveQueue = false
    )
}

/**
 * نقرة تشغيل بلا طابور حي تفتح الاستماع — زر يبدو
 * حياً ولا يفعل شيئاً أسوأ من فتح صادق.
 */
fun homeWidgetToggleOpensApp(hasActiveQueue: Boolean): Boolean =
    !hasActiveQueue

/** طابور حي فعلاً: مشغّل موجود وعنصر جارٍ وطابور غير فارغ. */
internal fun hasLiveHomeQueue(): Boolean =
    PlaybackManager.getPlayer() != null &&
        PlaybackManager.currentMediaItem.value != null &&
        PlaybackManager.queue.value.isNotEmpty()

object HomeWidgetUpdater {

    private const val PREFS = "home_widget_state"
    private const val KEY_LAST_TITLE = "last_title"
    private const val KEY_LAST_ARTIST = "last_artist"

    /** يحفظ آخر عنوان ليظهر بعد موت العملية بصدق. */
    fun remember(context: Context, item: MediaItemData?) {
        if (item == null || item.title.isBlank()) return
        val prefs = context.getSharedPreferences(
            PREFS, Context.MODE_PRIVATE
        )
        if (prefs.getString(KEY_LAST_TITLE, null) == item.title &&
            prefs.getString(KEY_LAST_ARTIST, null) ==
            item.artistOrDesc
        ) {
            return
        }
        prefs.edit()
            .putString(KEY_LAST_TITLE, item.title)
            .putString(KEY_LAST_ARTIST, item.artistOrDesc)
            .apply()
    }

    /** يحدّث كل نسخ الويدجت؛ بلا نسخ لا عمل أصلاً. */
    fun updateAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(
            ComponentName(context, HomeWidgetProvider::class.java)
        )
        if (ids.isEmpty()) return
        val views = buildViews(context)
        ids.forEach { id -> manager.updateAppWidget(id, views) }
    }

    internal fun buildViews(context: Context): RemoteViews {
        val prefs = context.getSharedPreferences(
            PREFS, Context.MODE_PRIVATE
        )
        val current = PlaybackManager.currentMediaItem.value
        val state = resolveHomeWidgetState(
            currentTitle = current?.title,
            currentArtist = current?.artistOrDesc,
            isPlaying = PlaybackManager.isPlaying.value,
            hasActiveQueue = hasLiveHomeQueue(),
            lastTitle = prefs.getString(KEY_LAST_TITLE, null),
            lastArtist = prefs.getString(KEY_LAST_ARTIST, null)
        )
        return RemoteViews(
            context.packageName,
            R.layout.widget_home_player
        ).apply {
            setTextViewText(R.id.widget_title, state.title)
            setTextViewText(R.id.widget_subtitle, state.subtitle)
            setImageViewResource(
                R.id.widget_toggle,
                if (state.isPlaying) {
                    android.R.drawable.ic_media_pause
                } else {
                    android.R.drawable.ic_media_play
                }
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setContentDescription(
                    R.id.widget_toggle,
                    if (state.isPlaying) {
                        "إيقاف مؤقت"
                    } else {
                        "تشغيل"
                    }
                )
            }
            setOnClickPendingIntent(
                R.id.widget_root, openAppIntent(context)
            )
            setOnClickPendingIntent(
                R.id.widget_toggle,
                commandIntent(context, ACTION_WIDGET_TOGGLE, 301)
            )
            setOnClickPendingIntent(
                R.id.widget_next,
                commandIntent(context, ACTION_WIDGET_NEXT, 302)
            )
            setOnClickPendingIntent(
                R.id.widget_previous,
                commandIntent(context, ACTION_WIDGET_PREVIOUS, 303)
            )
            setOnClickPendingIntent(
                R.id.widget_rewind,
                commandIntent(context, ACTION_WIDGET_REWIND, 304)
            )
        }
    }

    private fun openAppIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(EXTRA_SHORTCUT_TAB, SHORTCUT_TAB_MUSIC)
                putExtra(
                    PlaybackService.EXTRA_OPEN_AUDIO_PLAYER, true
                )
            }
        return PendingIntent.getActivity(
            context, 300, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun commandIntent(
        context: Context,
        action: String,
        requestCode: Int
    ): PendingIntent {
        val intent = Intent(context, HomeWidgetProvider::class.java)
            .setAction(action)
        return PendingIntent.getBroadcast(
            context, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE
        )
    }
}

class HomeWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        HomeWidgetUpdater.updateAll(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (homeWidgetCommandFor(intent.action)) {
            HomeWidgetCommand.TOGGLE -> {
                if (homeWidgetToggleOpensApp(hasLiveHomeQueue())) {
                    openListenTab(context)
                } else {
                    PlaybackManager.togglePlayPause()
                }
            }
            // الجولة 23 (حزمة D): ترجيع 10 ثوانٍ من
            // الشاشة الرئيسية — أهم زر لمحاضرة طويلة
            // كان يتطلب فتح التطبيق. والتالي/السابق
            // بلا طابور حي كانا زرّين ميتين صامتين
            // خلافاً لزر التشغيل؛ الآن يفتحان الاستماع
            // بصدق مثله.
            HomeWidgetCommand.REWIND ->
                if (hasLiveHomeQueue()) {
                    PlaybackManager.skipBackward(10)
                } else {
                    openListenTab(context)
                }
            HomeWidgetCommand.NEXT ->
                if (hasLiveHomeQueue()) {
                    PlaybackManager.next()
                } else {
                    openListenTab(context)
                }
            HomeWidgetCommand.PREVIOUS ->
                if (hasLiveHomeQueue()) {
                    PlaybackManager.previous()
                } else {
                    openListenTab(context)
                }
            null -> return
        }
        HomeWidgetUpdater.updateAll(context)
    }

    private fun openListenTab(context: Context) {
        val intent = Intent(context, MainActivity::class.java)
            .apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(EXTRA_SHORTCUT_TAB, SHORTCUT_TAB_MUSIC)
            }
        context.startActivity(intent)
    }
}
