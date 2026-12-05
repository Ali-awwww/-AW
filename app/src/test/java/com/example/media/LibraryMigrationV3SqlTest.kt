package com.example.media

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteTransactionListener
import android.os.CancellationSignal
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteQuery
import androidx.sqlite.db.SupportSQLiteStatement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * v1.0.20 (557) — ترحيل Room v2→v3: يُنفَّذ كائن الترحيل
 * الحقيقي على قاعدة وهمية تسجّل SQL — فيُثبَت نص الترحيل
 * نفسه حرفياً على JVM، بلا Gradle وبلا SQLite حقيقي.
 * التنفيذ الفعلي على قاعدة حقيقية (صفوف v2 تبقى، والأعمدة
 * الجديدة بقيمها الافتراضية) يثبته اختبار Robolectric
 * `LibraryMigrationV3RobolectricTest` — وهو CI-only.
 *
 * قاعدة التسجيل `RecordingDb` نسخة حرفية من
 * `LibraryMigrationSqlTest` (v1.0.19) — كل ترحيل يملك
 * نسخته، فلا يغيّر ترحيل لاحق اختبار ترحيل سابق بصمت.
 * انظر ملاحظتي CI هناك عن صيغة `bindArgs` والأعضاء
 * ذات التطبيقات الافتراضية.
 */
class LibraryMigrationV3SqlTest {

    private class RecordingDb : SupportSQLiteDatabase {
        val statements = mutableListOf<String>()
        override fun execSQL(sql: String) {
            statements.add(sql)
        }
        override fun execSQL(sql: String, bindArgs: Array<out Any?>) {
            statements.add(sql)
        }
        override fun compileStatement(sql: String): SupportSQLiteStatement =
            TODO("RecordingDb never compiles statements")
        override fun beginTransaction() {}
        override fun beginTransactionNonExclusive() {}
        override fun beginTransactionWithListener(
            transactionListener: SQLiteTransactionListener
        ) {}
        override fun beginTransactionWithListenerNonExclusive(
            transactionListener: SQLiteTransactionListener
        ) {}
        override fun endTransaction() {}
        override fun setTransactionSuccessful() {}
        override fun inTransaction(): Boolean = false
        override val isDbLockedByCurrentThread: Boolean get() = false
        override fun yieldIfContendedSafely(): Boolean = false
        override fun yieldIfContendedSafely(sleepAfterYieldDelayMillis: Long): Boolean = false
        override var version: Int = 1
        override val maximumSize: Long get() = 0L
        override fun setMaximumSize(numBytes: Long): Long = 0L
        override var pageSize: Long = 0L
        override fun query(query: String): Cursor =
            TODO("RecordingDb never serves queries")
        override fun query(query: String, bindArgs: Array<out Any?>): Cursor =
            TODO("RecordingDb never serves queries")
        override fun query(query: SupportSQLiteQuery): Cursor =
            TODO("RecordingDb never serves queries")
        override fun query(
            query: SupportSQLiteQuery,
            cancellationSignal: CancellationSignal?
        ): Cursor = TODO("RecordingDb never serves queries")
        override fun insert(
            table: String,
            conflictAlgorithm: Int,
            values: ContentValues
        ): Long = -1L
        override fun delete(
            table: String,
            whereClause: String?,
            whereArgs: Array<out Any?>?
        ): Int = 0
        override fun update(
            table: String,
            conflictAlgorithm: Int,
            values: ContentValues,
            whereClause: String?,
            whereArgs: Array<out Any?>?
        ): Int = 0
        override val isReadOnly: Boolean get() = false
        override val isOpen: Boolean get() = true
        override fun needUpgrade(newVersion: Int): Boolean = false
        override val path: String? get() = null
        override fun setLocale(locale: Locale) {}
        override fun setMaxSqlCacheSize(cacheSize: Int) {}
        override fun setForeignKeyConstraintsEnabled(enabled: Boolean) {}
        override fun enableWriteAheadLogging(): Boolean = false
        override fun disableWriteAheadLogging() {}
        override val isWriteAheadLoggingEnabled: Boolean get() = false
        override val attachedDbs: List<android.util.Pair<String, String>>? get() = null
        override val isDatabaseIntegrityOk: Boolean get() = false
        override fun close() {}
    }
    @Test
    fun `migration goes from version 2 to version 3`() {
        assertEquals(2, MIGRATION_2_3.startVersion)
        assertEquals(3, MIGRATION_2_3.endVersion)
    }

    @Test
    fun `migration adds album trackNumber and discNumber columns`() {
        val db = RecordingDb()
        MIGRATION_2_3.migrate(db)
        assertEquals(
            listOf(
                "ALTER TABLE media_items ADD COLUMN album TEXT NOT NULL DEFAULT ''",
                "ALTER TABLE media_items ADD COLUMN trackNumber INTEGER NOT NULL DEFAULT 0",
                "ALTER TABLE media_items ADD COLUMN discNumber INTEGER NOT NULL DEFAULT 0"
            ),
            db.statements
        )
    }

    @Test
    fun `migration statements order is pinned`() {
        // الأعمدة الثلاثة مستقلة؛ الترتيب مثبَّت هنا لئلا
        // ينقلب بصمت فيعيد CI كتابة مخطط مختلف — ترتيب
        // الأعمدة في `createSql` يتبع ترتيب الإعلان في
        // الكيان، وهو ترتيب هذه الجمل نفسه.
        val db = RecordingDb()
        MIGRATION_2_3.migrate(db)
        assertEquals(3, db.statements.size)
        assertTrue(db.statements[0].contains("album"))
        assertTrue(db.statements[1].contains("trackNumber"))
        assertTrue(db.statements[2].contains("discNumber"))
    }

    @Test
    fun `two-arg execSQL records the statement too`() {
        // صيغة `bindArgs` لا يستدعيها الترحيل، لكن العقد
        // يلزمها — فهي تسجّل الجملة كما تفعل الأحادية.
        val db = RecordingDb()
        db.execSQL("ALTER TABLE t ADD COLUMN c TEXT", arrayOf())
        assertEquals(listOf("ALTER TABLE t ADD COLUMN c TEXT"), db.statements)
    }
}
