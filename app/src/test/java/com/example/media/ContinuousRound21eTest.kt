package com.example.media

import android.content.Context
import android.view.LayoutInflater
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.example.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * الجولة 21 (حزمة E — مقارنة قمة الفئة): وصول من
 * الشاشة الرئيسية (ويدجت + اختصارات المهام الثلاث)
 * كان غائباً كاملاً وهو قياسي عند VLC/Poweramp/Retro.
 * الاختبارات على الدروز النقية: تحويل الاختصار،
 * أوامر الويدجت، وصدق حالته عند موت العملية.
 */
class ContinuousRound21eTest {

    @Test
    fun `shortcut values open the three task tabs`() {
        assertEquals(AppTab.DOWNLOADER, shortcutTabFor("downloader"))
        assertEquals(AppTab.MUSIC, shortcutTabFor("music"))
        assertEquals(AppTab.VIDEOS, shortcutTabFor("videos"))
    }

    @Test
    fun `unknown shortcut value opens nothing`() {
        assertNull(shortcutTabFor(null))
        assertNull(shortcutTabFor(""))
        assertNull(shortcutTabFor("settings"))
        assertNull(shortcutTabFor("MUSIC"))
    }

    @Test
    fun `widget actions map to commands and unknown is ignored`() {
        assertEquals(
            HomeWidgetCommand.TOGGLE,
            homeWidgetCommandFor(ACTION_WIDGET_TOGGLE)
        )
        assertEquals(
            HomeWidgetCommand.NEXT,
            homeWidgetCommandFor(ACTION_WIDGET_NEXT)
        )
        assertEquals(
            HomeWidgetCommand.PREVIOUS,
            homeWidgetCommandFor(ACTION_WIDGET_PREVIOUS)
        )
        assertNull(homeWidgetCommandFor(null))
        assertNull(
            homeWidgetCommandFor(
                "android.appwidget.action.APPWIDGET_UPDATE"
            )
        )
    }

    @Test
    fun `live queue shows current title and real playing state`() {
        val playing = resolveHomeWidgetState(
            currentTitle = "محاضرة",
            currentArtist = "الشيخ",
            isPlaying = true,
            hasActiveQueue = true,
            lastTitle = "قديم",
            lastArtist = null
        )
        assertEquals("محاضرة", playing.title)
        assertEquals("الشيخ", playing.subtitle)
        assertTrue(playing.isPlaying)
        assertTrue(playing.hasActiveQueue)

        val paused = resolveHomeWidgetState(
            currentTitle = "محاضرة",
            currentArtist = "  ",
            isPlaying = false,
            hasActiveQueue = true,
            lastTitle = null,
            lastArtist = null
        )
        assertEquals("مشغل AW", paused.subtitle)
        assertFalse(paused.isPlaying)
    }

    @Test
    fun `dead process shows last title without claiming playback`() {
        val state = resolveHomeWidgetState(
            currentTitle = null,
            currentArtist = null,
            isPlaying = true,
            hasActiveQueue = false,
            lastTitle = "محاضرة الأمس",
            lastArtist = "الشيخ"
        )
        assertEquals("محاضرة الأمس", state.title)
        assertEquals("الشيخ • اضغط للفتح", state.subtitle)
        // حالة تشغيل قديمة لا تُعرَض كأنها حية.
        assertFalse(state.isPlaying)
        assertFalse(state.hasActiveQueue)
    }

    @Test
    fun `empty widget names the app and its three tasks`() {
        val state = resolveHomeWidgetState(
            currentTitle = null,
            currentArtist = null,
            isPlaying = false,
            hasActiveQueue = false,
            lastTitle = " ",
            lastArtist = null
        )
        assertEquals("مشغل AW", state.title)
        assertEquals("تحميل • استماع • تشغيل", state.subtitle)
        assertFalse(state.isPlaying)
    }

    @Test
    fun `toggle without live queue opens the app instead of a dead button`() {
        assertTrue(homeWidgetToggleOpensApp(hasActiveQueue = false))
        assertFalse(homeWidgetToggleOpensApp(hasActiveQueue = true))
    }
}

/** تخطيط الويدجت وموارده تُنفَخ فعلاً لا تُفترَض. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ContinuousRound21eWidgetLayoutTest {

    @Test
    fun `widget layout inflates with title and three controls`() {
        val context =
            ApplicationProvider.getApplicationContext<Context>()
        val root = LayoutInflater.from(context).inflate(
            R.layout.widget_home_player, null
        )
        val title = root.findViewById<TextView>(R.id.widget_title)
        assertNotNull(title)
        assertEquals("مشغل AW", title.text.toString())
        assertNotNull(root.findViewById(R.id.widget_subtitle))
        assertNotNull(root.findViewById(R.id.widget_previous))
        assertNotNull(root.findViewById(R.id.widget_toggle))
        assertNotNull(root.findViewById(R.id.widget_next))
        assertEquals(
            "تحميل",
            context.getString(R.string.shortcut_downloader_short)
        )
        assertEquals(
            "استماع",
            context.getString(R.string.shortcut_music_short)
        )
        assertEquals(
            "تشغيل",
            context.getString(R.string.shortcut_videos_short)
        )
    }
}
