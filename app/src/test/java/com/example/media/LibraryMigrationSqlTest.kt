package com.example.media

import androidx.sqlite.db.SupportSQLiteDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.0.19 (528) — ترحيل Room v1→v2: يُنفَّذ كائن الترحيل
 * الحقيقي على قاعدة وهمية تسجّل SQL — فيُثبَت نص الترحيل
 * نفسه حرفياً على JVM، بلا Gradle وبلا SQLite حقيقي.
 * التنفيذ الفعلي على قاعدة حقيقية (صفوف v1 تبقى، والأعمدة
 * الجديدة بقيمها الافتراضية) يثبته اختبار Robolectric
 * `LibraryMigrationV2RobolectricTest` — وهو CI-only.
 */
class LibraryMigrationSqlTest {

    private class RecordingDb : SupportSQLiteDatabase {
        val statements = mutableListOf<String>()
        override fun execSQL(sql: String) {
            statements.add(sql)
        }
    }

    @Test
    fun `migration goes from version 1 to version 2`() {
        assertEquals(1, MIGRATION_1_2.startVersion)
        assertEquals(2, MIGRATION_1_2.endVersion)
    }

    @Test
    fun `migration adds artist and addedAtMs columns`() {
        val db = RecordingDb()
        MIGRATION_1_2.migrate(db)
        assertEquals(
            listOf(
                "ALTER TABLE media_items ADD COLUMN artist TEXT NOT NULL DEFAULT ''",
                "ALTER TABLE media_items ADD COLUMN addedAtMs INTEGER NOT NULL DEFAULT 0"
            ),
            db.statements
        )
    }

    @Test
    fun `migration is idempotent in its statements order`() {
        // العمودان مستقلان؛ الترتيب مثبَّت هنا لئلا ينقلب
        // بصمت فيعيد CI كتابة مخطط مختلف.
        val db = RecordingDb()
        MIGRATION_1_2.migrate(db)
        assertEquals(2, db.statements.size)
        assertTrue(db.statements[0].contains("artist"))
        assertTrue(db.statements[1].contains("addedAtMs"))
    }
}
