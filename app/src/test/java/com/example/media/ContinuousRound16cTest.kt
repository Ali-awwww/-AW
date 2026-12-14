package com.example.media

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.util.UpdateChecker
import com.example.util.UpdateDownloader
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * الجولة 16 (حزمة C) — بنود P3 والتنظيف:
 * عدّاد فشل محلّل فيسبوك يُقرأ ويُصعَّد، نقطة استئناف
 * لا تُعاد كتابتها بموضع ثابت عند الإيقاف، تحديث مسحوب
 * لا يبقى من الكاش، حالة تنزيل التحديث تُصفَّر، إبقاء
 * الشاشة مضيئة إعداد حي، وترتيب Room مصرَّح.
 * الكود الميت المحذوف (FACEBOOK_DESKTOP_UA و
 * capPageBodyBytes وisShortLinkUrl وopenUpdate و
 * groupArtists/groupArtistAlbums) حارسه التجميع وغياب
 * المستدعين — لا اختبار لغياب.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ContinuousRound16cTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext<Application>()

    // ---- تصعيد فشل محلّل فيسبوك ----

    @Test
    fun `parser failure message escalates only when told`() {
        assertEquals(
            facebookFailureMessage(
                FacebookFailureKind.PAGE_STRUCTURE_CHANGED
            ),
            facebookParserFailureMessage(escalated = false)
        )
        val escalated = facebookParserFailureMessage(escalated = true)
        assertTrue(escalated.contains("متصفح التطبيق"))
        assertTrue(escalated.contains("حدّث التطبيق"))
    }

    @Test
    fun `recorded parser failures escalate at third`() {
        context.getSharedPreferences(
            "facebook_parser", Context.MODE_PRIVATE
        ).edit().clear().commit()
        assertFalse(recordFacebookParserFailure(context))
        assertFalse(recordFacebookParserFailure(context))
        assertTrue(recordFacebookParserFailure(context))
    }

    // ---- نقطة الاستئناف عند الإيقاف ----

    @Test
    fun `paused checkpoint with unchanged position is not rewritten`() {
        // موضع ثابت منذ آخر كتابة: لا كتابة مكررة.
        assertFalse(
            shouldPersistCheckpoint(
                "pl-t1", "pl-t1", 1_000L, 1_250L,
                10_000L, 10_000L, isPlaying = false
            )
        )
        // إيقاف بموضع جديد: كتابة فورية كما كان.
        assertTrue(
            shouldPersistCheckpoint(
                "pl-t1", "pl-t1", 1_000L, 1_250L,
                10_000L, 12_000L, isPlaying = false
            )
        )
    }

    // ---- تحديث مسحوب لا يبقى معروضاً ----

    private fun cachedUpdate() = UpdateChecker.UpdateInfo(
        version = "9.9.9",
        tag = "v9.9.9",
        apkUrl = "https://github.com/Ali-awwww/-AW/releases/" +
            "download/v9.9.9/app-release.apk",
        body = "جديد"
    )

    @Test
    fun `up to date answer clears cached withdrawn update`() {
        val cached = cachedUpdate()
        UpdateChecker.saveCachedUpdate(context, cached)
        val result = UpdateChecker.applyLaunchCheckResult(
            context, UpdateChecker.LatestCheckResult.UpToDate, cached
        )
        assertNull(result)
        assertNull(UpdateChecker.getCachedUpdate(context))
    }

    @Test
    fun `unreachable keeps cached update and available replaces it`() {
        val cached = cachedUpdate()
        UpdateChecker.saveCachedUpdate(context, cached)
        assertEquals(
            cached,
            UpdateChecker.applyLaunchCheckResult(
                context,
                UpdateChecker.LatestCheckResult.Unreachable,
                cached
            )
        )
        assertEquals(cached, UpdateChecker.getCachedUpdate(context))

        val fresh = cached.copy(version = "9.9.10", tag = "v9.9.10")
        assertEquals(
            fresh,
            UpdateChecker.applyLaunchCheckResult(
                context,
                UpdateChecker.LatestCheckResult.Available(fresh),
                cached
            )
        )
    }

    // ---- حالة تنزيل التحديث لا تعلق ----

    @Test
    fun `update downloader reset returns to idle after failure`() {
        runBlocking {
            UpdateDownloader.download(
                context,
                UpdateChecker.UpdateInfo(
                    version = "9.9.9",
                    tag = "v9.9.9",
                    apkUrl = "https://example.com/app.apk",
                    body = ""
                )
            )
        }
        assertTrue(
            UpdateDownloader.state.value
                is UpdateDownloader.State.Failed
        )
        UpdateDownloader.reset()
        assertEquals(
            UpdateDownloader.State.Idle, UpdateDownloader.state.value
        )
    }

    // ---- إعدادات التشغيل ----

    @Test
    fun `keep screen on setting toggles live`() {
        val before = PlaybackManager.keepScreenOn.value
        try {
            PlaybackManager.setKeepScreenOn(false)
            assertFalse(PlaybackManager.keepScreenOn.value)
            PlaybackManager.setKeepScreenOn(true)
            assertTrue(PlaybackManager.keepScreenOn.value)
        } finally {
            PlaybackManager.setKeepScreenOn(before)
        }
    }

    @Test
    fun `speed options are the shared player options`() {
        assertEquals(
            listOf(
                0.25f, 0.5f, 0.75f, 1.0f, 1.25f,
                1.5f, 1.75f, 2.0f, 2.5f, 3.0f
            ),
            PLAYBACK_SPEED_OPTIONS
        )
    }

    // ---- ترتيب Room مصرَّح ----

    @Test
    fun `room playlist query returns insertion order`() {
        val db = androidx.room.Room.inMemoryDatabaseBuilder(
            context, AWLibraryDatabase::class.java
        ).allowMainThreadQueries().build()
        try {
            db.playlistDao().insertAll(
                listOf("z", "a", "m").map { id ->
                    PlaylistEntity(
                        id = id, name = id, description = "",
                        itemsJson = "[]", checkpointJson = null,
                        sourceTreeUri = null
                    )
                }
            )
            assertEquals(
                listOf("z", "a", "m"),
                db.playlistDao().getAll().map { it.id }
            )
        } finally {
            db.close()
        }
    }
}
