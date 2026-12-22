package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * طلب علي 2026-12-22 «اجعله يحدد المجلد لوحده»:
 * الوصول التلقائي مفعّل = التطبيق حدّد مجلدي .Statuses
 * بنفسه؛ فراغهما «لا حالات مشاهدة» لا «لا منح»، ولا
 * منح منفصل لواتساب أعمال ولا إلغاء SAF في الواجهة.
 */
class WhatsAppAutoAccess20261222Test {

    private fun item(name: String) = WhatsAppStatusItem(
        uri = "file:///storage/$name",
        name = name,
        kind = WhatsAppStatusKind.VIDEO,
        sizeBytes = 1_000L,
        modifiedMs = 1_700_000_000_000L,
        sourceLabel = "واتساب"
    )

    @Test
    fun autoAccessWithNoFoldersIsHonestEmptyNotNoGrant() {
        val state = whatsAppStatusStateFor(
            grantedTreeCount = 0,
            failedTreeCount = 0,
            grantedLabels = emptyList(),
            items = emptyList(),
            autoAccess = true
        )
        assertTrue(state is WhatsAppStatusState.Empty)
        assertTrue((state as WhatsAppStatusState.Empty).autoAccess)
    }

    @Test
    fun autoAccessWithOneSourceShowsIt() {
        val state = whatsAppStatusStateFor(
            grantedTreeCount = 0,
            failedTreeCount = 0,
            grantedLabels = listOf("واتساب"),
            items = listOf(item("VID-1.mp4")),
            autoAccess = true
        )
        assertTrue(state is WhatsAppStatusState.Ready)
        state as WhatsAppStatusState.Ready
        assertEquals(listOf("واتساب"), state.grantedLabels)
        assertTrue(state.autoAccess)
    }

    @Test
    fun autoAccessOldSafFailureDoesNotBecomeTotalFailure() {
        val state = whatsAppStatusStateFor(
            grantedTreeCount = 1,
            failedTreeCount = 1,
            grantedLabels = emptyList(),
            items = emptyList(),
            autoAccess = true
        )
        assertTrue(state is WhatsAppStatusState.Empty)
    }

    @Test
    fun withoutAutoOrGrantStillNoGrant() {
        val state = whatsAppStatusStateFor(
            grantedTreeCount = 0,
            failedTreeCount = 0,
            grantedLabels = emptyList(),
            items = emptyList(),
            autoAccess = false
        )
        assertEquals(WhatsAppStatusState.NoGrant, state)
    }

    @Test
    fun autoEnabledHidesSeparateGrantAndRevoke() {
        val ui = whatsAppAccessUi(autoAccess = true, hasSafGrant = true)
        assertFalse(ui.showAutoEnable)
        assertTrue(ui.showAutoEnabled)
        assertFalse(ui.showSeparateGrant)
        assertFalse(ui.showRevokeSaf)
    }

    @Test
    fun autoDisabledKeepsSafAsSecondaryFallback() {
        val ui = whatsAppAccessUi(autoAccess = false, hasSafGrant = true)
        assertTrue(ui.showAutoEnable)
        assertFalse(ui.showAutoEnabled)
        assertTrue(ui.showSeparateGrant)
        assertTrue(ui.showRevokeSaf)
        val noSaf = whatsAppAccessUi(autoAccess = false, hasSafGrant = false)
        assertFalse(noSaf.showRevokeSaf)
    }
}
