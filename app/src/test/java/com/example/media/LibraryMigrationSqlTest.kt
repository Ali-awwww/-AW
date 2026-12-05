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
 * v1.0.19 (528) — ترحيل Room v1→v2: يُنفَّذ كائن الترحيل
 * الحقيقي على قاعدة وهمية تسجّل SQL — فيُثبَت نص الترحيل
 * نفسه حرفياً على JVM، بلا Gradle وبلا SQLite حقيقي.
 * التنفيذ الفعلي على قاعدة حقيقية (صفوف v1 تبقى، والأعمدة
 * الجديدة بقيمها الافتراضية) يثبته اختبار Robolectric
 * `LibraryMigrationV2RobolectricTest` — وهو CI-only.
 */
class LibraryMigrationSqlTest {

    /**
     * قاعدة تسجيل تطبّق عقد `SupportSQLiteDatabase` كاملاً.
     *
     * إصلاح CI (run #304، v1.0.19): النسخة السابقة كانت
     * تتجاوز `execSQL(sql: String)` فقط، فرفضها تجميع CI
     * («does not implement abstract member 'execSQL'») —
     * الواجهة الحقيقية (sqlite 2.5.0 عبر Room 2.7.0) تعلن
     * أيضاً `execSQL(sql, bindArgs)` وثلاثين عضواً مجرداً
     * آخر (معاملات، استعلامات، خصائص `version`/`path`/…).
     * الترحيل نفسه لا يستدعي إلا `execSQL` أحادية المعامل،
     * فالصيغة ثنائية المعامل تسجّل الجملة بالطريقة نفسها،
     * والباقي خامل: لا-عمليات أو `TODO()` صريح لمن لا
     * يُستدعى أبداً (يفشل بصوت عالٍ إن استُدعي خطأً بدل
     * أن يصمت بقيمة كاذبة).
     *
     * ملاحظتان دقيقتان، مثبتتان ضد الصنف الحقيقي
     * sqlite-android 2.5.0 (انظر BUILD-1.0.19-FIX.md §2):
     * - نوع وسائط الربط `Array<out Any?>` حرفياً كما في
     *   المصدر الحقيقي؛ `Array<Any?>` العادية لا تتجاوزها
     *   (kotlinc: «'execSQL' overrides nothing») — وسجل
     *   CI الخام يعرضها `Array<Any?>` لأن صيغة رسالته
     *   تسقط إسقاط `out`.
     * - الأعضاء ذات التطبيقات الافتراضية في الواجهة
     *   الحقيقية (`beginTransactionReadOnly`،
     *   `beginTransactionWithListenerReadOnly`،
     *   `execPerConnectionSQL`، `isExecPerConnectionSQLSupported`)
     *   لا تُتجاوَز هنا قصداً — تُورَث كما هي.
     */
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

    @Test
    fun `two-arg execSQL records the statement too`() {
        // صيغة `bindArgs` لا يستدعيها الترحيل، لكن العقد
        // يلزمها — فهي تسجّل الجملة كما تفعل الأحادية.
        val db = RecordingDb()
        db.execSQL("ALTER TABLE t ADD COLUMN c TEXT", arrayOf())
        assertEquals(listOf("ALTER TABLE t ADD COLUMN c TEXT"), db.statements)
    }
}
