package com.example.media

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * مخزن مكتبة Room (البند 84، v1.0.7) — بديل قاعدة JSON الهشة في
 * SharedPreferences. الإصدار 3، مع تصدير مخطط (exportSchema=true،
 * البند 139، v1.0.8) — انظر سياسة الترحيل عند تعريف القاعدة أدناه.
 *
 * لماذا Room: ملف JSON الواحد بلا إصدار مخطط وبلا نسخة احتياطية،
 * وعنصر واحد تالف كان يمسح القائمة كلها (`catch → emptyList()`).
 * Room يعطي صفوفاً مستقلة (عنصر تالف لا يمسح غيره) ونسخة احتياطية
 * من JSON الأصلي تحت مفاتيح `<key>.bak_v1` (انظر
 * [LibraryPersistence.migrateFromJsonIfNeeded]).
 */

/**
 * الجولة 12 (حزمة B) — المفتاح مركّب (`list`, `id`): العنصر
 * نفسه يعيش في قائمتين معاً فعلاً (المكتبة `audios`/`videos`
 * وقائمة `downloaded` بالمعرّف نفسه `dl_<id>`)، والمفتاح
 * القديم `id` وحده مع REPLACE كان ينقل الصف لأي قائمة
 * كُتبت أخيراً ويحذفه من الأخرى بسباق حفظ. الآن لكل قائمة
 * صفّها المستقل، وكل الاستعلامات أصلاً مقيّدة بـ `list`.
 */
@Entity(tableName = "media_items", primaryKeys = ["list", "id"])
data class MediaItemEntity(
    val id: String,
    val title: String,
    val artistOrDesc: String,
    /**
     * v1.0.19 (528) — الفنان وحده، بلا ألبوم؛ للفيديو "".
     * القيمة الافتراضية SQL مطابقة لتعريف الكيان
     * (`@ColumnInfo(defaultValue)`) — فيطابق مخطط ما بعد
     * الترحيل المخطط المتوقع عند تحقق Room منه.
     */
    @ColumnInfo(defaultValue = "''")
    val artist: String,
    /**
     * v1.0.19 (528) — وقت أول ظهور في المكتبة (ms)؛ 0 =
     * غير مسجّل (صفوف ما قبل الترقية).
     */
    @ColumnInfo(defaultValue = "0")
    val addedAtMs: Long,
    /**
     * v1.0.20 (557) — الألبوم وحده؛ للفيديو "". القيمة
     * الافتراضية SQL مطابقة لتعريف الكيان
     * (`@ColumnInfo(defaultValue)`) — فيطابق مخطط ما بعد
     * الترحيل المخطط المتوقع عند تحقق Room منه.
     */
    @ColumnInfo(defaultValue = "''")
    val album: String,
    /**
     * v1.0.20 (557) — رقم المقطع في ألبومه؛ 0 = غير
     * معروف (يُفرَز أخيراً داخل الألبوم).
     */
    @ColumnInfo(defaultValue = "0")
    val trackNumber: Int,
    /**
     * v1.0.20 (557) — رقم القرص؛ 0 = غير معروف (انظر
     * `MediaItemData.discNumber`: لماذا 0 لا 1).
     */
    @ColumnInfo(defaultValue = "0")
    val discNumber: Int,
    val mediaUri: String,
    val artworkUri: String,
    val durationMs: Long,
    val mediaType: String,
    val category: String,
    val isFavorite: Boolean,
    val isLocal: Boolean,
    val subtitleUri: String?,
    /** أي قائمة ينتمي إليها العنصر: "audios" | "videos" | "downloaded". */
    val list: String,
    /**
     * مجلد الشخص — قناة المصدر ومسار مجلد الملف النسبي؛
     * "" إن لم يُعرَفا. القيمة الافتراضية SQL مطابقة
     * لتعريف الكيان كما في الأعمدة السابقة.
     */
    @ColumnInfo(defaultValue = "''")
    val sourceChannel: String,
    @ColumnInfo(defaultValue = "''")
    val folderPath: String,
    /**
     * الجولة 13 (حزمة B) — الرابط الأصلي القابل لإعادة
     * الفحص («إعادة التحميل بصيغة أخرى»)؛ "" إن لم يُعرَف.
     * آخر عمود قصداً (ترتيب الإعلان = ما يضيفه ALTER TABLE
     * في آخر الجدول عند الترحيل v7→v8).
     */
    @ColumnInfo(defaultValue = "''")
    val sourceUrl: String,
    /**
     * الجولة 21 (حزمة D) — وسوم معدّلة يدوياً حقلاً
     * حقلاً؛ null = لم يُحرَّر فيتبع المسح، وقيمة
     * (ولو فارغة) = تحرير صريح تصمد به المصالحة.
     * أعمدة أخيرة قصداً (ترتيب الإعلان = ما يضيفه
     * ALTER TABLE في آخر الجدول عند الترحيل v10→v11)،
     * وقابلة للغياب فلا DEFAULT — صف قديم يقرأ null
     * أي «لا تحرير» بصدق.
     */
    val manualTitle: String? = null,
    val manualArtist: String? = null,
    val manualAlbum: String? = null,
    val manualDescription: String? = null
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    /** عناصر القائمة بالشكل JSON نفسه الذي كانت تكتبه LibraryPersistence. */
    val itemsJson: String,
    val checkpointJson: String?,
    val sourceTreeUri: String?
)

@Entity(tableName = "history")
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0L,
    val itemJson: String,
    val lastPositionMs: Long,
    val durationMs: Long,
    val playedAt: Long
)

@Entity(tableName = "download_tasks")
data class DownloadTaskEntity(
    @PrimaryKey val id: String,
    val url: String,
    val fileName: String,
    val progress: Float,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val status: String,
    val mediaType: String,
    val savedUri: String?,
    val errorMessage: String?,
    val supportsResume: Boolean,
    val timestamp: Long,
    // v1.0.23 (580) — آخر عمود قصداً (ترتيب الإعلان =
    // ترتيب `createSql` = ما يضيفه ALTER TABLE في آخر
    // الجدول): رابط صفحة فيسبوك الأصلي؛ "" لغيره وللصفوف
    // القديمة (DEFAULT '' في الترحيل).
    val originUrl: String,
    // v1.0.24 — عمودان أخيران (الترتيب نفسه): رابط الصوت
    // المنفصل لخيار DASH ("" بلا صوت منفصل)، وانتهاء
    // صلاحية الرابط الموقَّع (0 = غير معروف).
    val audioUrl: String,
    val expiresAtMs: Long,
    // مجلد الشخص — عمود أخير (الترتيب نفسه): اسم قناة
    // المصدر عند التنزيل؛ "" إن لم يُعرَف.
    val sourceChannel: String,
    // الجولة 14 (تدقيق P3) — عمود أخير: رابط غلاف
    // المنصة؛ كان يضيع عند موت العملية إلا عبر تفضيل
    // جانبي. "" إن لم يُعرَف.
    @ColumnInfo(defaultValue = "''")
    val thumbnailUrl: String = "",
    // الجولة 17 — عمود أخير: هوية الوسيط المختار من
    // وسائط متعددة (تسميته) لاستئناف نفس الوسيط؛ ""
    // لوسيط وحيد وللصفوف القديمة.
    @ColumnInfo(defaultValue = "''")
    val mediaLabel: String = ""
)

/**
 * الجولة 13 (حزمة A) — بصمة صوت متحدث لمقطع واحد
 * («مجلد الشخص» ببصمة الصوت): مفتاح المقطع
 * ([personTrackKey])، بصمة ملف (حجم+مدة) لكشف تغيّر
 * الملف، إصدار النموذج، البصمة نفسها fp16 (192 قيمة =
 * 384 بايت) أو سبب فشل صادق، وجودة اتفاق العيّنات.
 *
 * خصوصية صريحة: هذا الجدول محلي فقط — مستثنى من النسخ
 * الاحتياطي والمشاركة (AppBackup لا يقرأه أصلاً، وحارس
 * مفاتيح فيه يمنع أي مفتاح بصمة)، وزر «حذف بصمات
 * الصوت» في الإعدادات يمسحه كله. لا مسار شبكة في
 * الميزة: النموذج مضمّن في APK والاستخراج على الجهاز.
 */
@Entity(tableName = "voiceprints")
data class VoiceprintEntity(
    @PrimaryKey val trackKey: String,
    /** «حجم:مدة» الملف وقت الاستخراج؛ تغيّره = إعادة حساب. */
    val fileFingerprint: String,
    /** إصدار نموذج البصمة؛ تبديله يعيد حساب الكل. */
    val modelVersion: String,
    /** بصمة fp16؛ null عند فشل الاستخراج. */
    val embedding: ByteArray?,
    /** اتفاق العيّنات الثلاث 0..1؛ 0 عند الفشل. */
    val quality: Float,
    /** سبب الفشل الصادق للعرض؛ null عند النجاح. */
    val failureReason: String?,
    val updatedAtMs: Long
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VoiceprintEntity) return false
        return trackKey == other.trackKey &&
            fileFingerprint == other.fileFingerprint &&
            modelVersion == other.modelVersion &&
            quality == other.quality &&
            failureReason == other.failureReason &&
            updatedAtMs == other.updatedAtMs &&
            (embedding?.contentEquals(other.embedding ?: ByteArray(0))
                ?: (other.embedding == null))
    }

    override fun hashCode(): Int {
        var result = trackKey.hashCode()
        result = 31 * result + fileFingerprint.hashCode()
        result = 31 * result + modelVersion.hashCode()
        result = 31 * result + (embedding?.contentHashCode() ?: 0)
        result = 31 * result + quality.hashCode()
        result = 31 * result + (failureReason?.hashCode() ?: 0)
        result = 31 * result + updatedAtMs.hashCode()
        return result
    }
}

@Dao
interface VoiceprintDao {
    @Query("SELECT * FROM voiceprints ORDER BY rowid ASC")
    fun getAll(): List<VoiceprintEntity>

    @Query("SELECT * FROM voiceprints WHERE trackKey = :trackKey")
    fun get(trackKey: String): VoiceprintEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insert(entity: VoiceprintEntity)

    @Query("DELETE FROM voiceprints")
    fun deleteAll()

    @Query("SELECT COUNT(*) FROM voiceprints WHERE embedding IS NOT NULL")
    fun countEmbedded(): Int
}

/**
 * الجولة 17 (حزمة B، تدقيق P3 بند 50) — عدّاد تشغيل
 * مقطع واحد لقائمة «الأكثر تشغيلاً» الذكية. العدّ
 * يبدأ من أول تشغيل بعد هذه الجولة؛ لا تاريخ سابق
 * يُدَّعى ولا يُستنتج من سجل المتابعة (سقفه 30 ويمسحه
 * المستخدم). المفتاح مركّب (النوع، المعرّف) كـ
 * `media_items` — المعرّف وحده قد يتكرر بين صوت
 * وفيديو. صف مقطع حُذف من المكتبة يبقى عدّاده:
 * إن عاد بالمعرّف نفسه عاد عدّاده، والقائمة الذكية
 * لا تعرض إلا عناصر المكتبة الحالية فلا شبح يظهر.
 */
@Entity(tableName = "play_counts", primaryKeys = ["mediaType", "itemId"])
data class PlayCountEntity(
    val mediaType: String,
    val itemId: String,
    val count: Int,
    val lastPlayedAtMs: Long
)

@Dao
interface PlayCountDao {
    @Query("SELECT * FROM play_counts ORDER BY rowid ASC")
    fun getAll(): List<PlayCountEntity>

    @Query(
        "SELECT * FROM play_counts " +
            "WHERE mediaType = :mediaType AND itemId = :itemId"
    )
    fun get(mediaType: String, itemId: String): PlayCountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insert(entity: PlayCountEntity)

    @Query("DELETE FROM play_counts")
    fun deleteAll()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertAll(entities: List<PlayCountEntity>)

    /** استبدال كامل بمعاملة — استعادة نسخ احتياطي (جولة 20). */
    @Transaction
    fun replaceAll(entities: List<PlayCountEntity>) {
        deleteAll()
        insertAll(entities)
    }

    /** زيادة ذرّية بمعاملة: قراءة الصف ثم كتابته +1. */
    @Transaction
    fun increment(
        mediaType: String,
        itemId: String,
        nowMs: Long
    ): PlayCountEntity {
        val next = PlayCountEntity(
            mediaType = mediaType,
            itemId = itemId,
            count = (get(mediaType, itemId)?.count ?: 0) + 1,
            lastPlayedAtMs = nowMs
        )
        insert(next)
        return next
    }
}

// الجولة 16 (حزمة C، تدقيق 55): كل استعلام قائمة
// بـ ORDER BY rowid ASC — ترتيب الإدراج مصرَّح لا ضمني،
// فلا ينكسر صامتاً مع REPLACE أو خطة استعلام مختلفة.
@Dao
interface MediaItemDao {
    @Query("SELECT * FROM media_items WHERE `list` = :list ORDER BY rowid ASC")
    fun getByList(list: String): List<MediaItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertAll(items: List<MediaItemEntity>)

    @Query("DELETE FROM media_items WHERE `list` = :list")
    fun deleteByList(list: String)

    @Query("DELETE FROM media_items")
    fun deleteAll()

    /**
     * v1.0.18 (A2 — 515 remainder) — تحديث صف واحد: غلاف
     * عنصر واحد يُكتب بـ UPDATE موجَّه بدل `replaceList`
     * (حذف القائمة كلها ثم إدراجها) — يعيد عدد الصفوف
     * المتأثرة (1 عند وجود الصف، 0 عند غيابه).
     */
    @Query("UPDATE media_items SET artworkUri = :artworkUri WHERE id = :id AND `list` = :list")
    fun updateArtworkUri(list: String, id: String, artworkUri: String): Int

    /** استبدال قائمة كاملة ذرياً: حذف القديم ثم إدراج الجديد. */
    @Transaction
    fun replaceList(list: String, items: List<MediaItemEntity>) {
        deleteByList(list)
        insertAll(items)
    }
}

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY rowid ASC")
    fun getAll(): List<PlaylistEntity>

    /** v1.0.18 (A2) — صف قائمة واحدة بالمعرّف (لتحديث عضو فيها). */
    @Query("SELECT * FROM playlists WHERE id = :id")
    fun getById(id: String): PlaylistEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertAll(items: List<PlaylistEntity>)

    @Query("DELETE FROM playlists")
    fun deleteAll()

    /**
     * v1.0.18 (A2) — تحديث صف قائمة واحد: عناصر القائمة
     * مخزَّنة JSON في الصف نفسه، فتغيير غلاف عضو يعيد كتابة
     * هذا الصف وحده — لا `replaceAll` لكل القوائم.
     */
    @Query("UPDATE playlists SET itemsJson = :itemsJson WHERE id = :id")
    fun updateItemsJson(id: String, itemsJson: String): Int

    @Transaction
    fun replaceAll(items: List<PlaylistEntity>) {
        deleteAll()
        insertAll(items)
    }
}

@Dao
interface HistoryDao {
    /** الترتيب بمفتاح الإدراج يحفظ ترتيب القائمة الأصلي. */
    @Query("SELECT * FROM history ORDER BY rowId ASC")
    fun getAll(): List<HistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertAll(items: List<HistoryEntity>)

    @Query("DELETE FROM history")
    fun deleteAll()

    /**
     * v1.0.18 (A2/O1) — تحديث مدخل سجل واحد: `itemJson`
     * لصف بعينه (`rowId` المفتاح المولَّد) بدل `replaceAll`
     * للسجل كله عند تحديث غلاف.
     */
    @Query("UPDATE history SET itemJson = :itemJson WHERE rowId = :rowId")
    fun updateItemJson(rowId: Long, itemJson: String): Int

    @Transaction
    fun replaceAll(items: List<HistoryEntity>) {
        deleteAll()
        insertAll(items)
    }
}

@Dao
interface DownloadTaskDao {
    @Query("SELECT * FROM download_tasks ORDER BY rowid ASC")
    fun getAll(): List<DownloadTaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertAll(items: List<DownloadTaskEntity>)

    @Query("DELETE FROM download_tasks")
    fun deleteAll()

    @Transaction
    fun replaceAll(items: List<DownloadTaskEntity>) {
        deleteAll()
        insertAll(items)
    }
}

/**
 * سياسة ترحيل Room (البند 139، v1.0.8) — تُقرأ قبل أي تغيير مخطط:
 *
 * 1. كل تغيير مخطط يأتي مع Migration مكتوب: رفع `version` هنا +
 *    كائن `Migration(قديم، جديد)` يُسجَّل بـ `addMigrations(...)`
 *    في بناء القاعدة (`LibraryPersistence`)، واختبار ترحيل يثبت
 *    أن مكتبة مستخدم قائم تنتقل دون فقدان.
 * 2. لا يُضاف `fallbackToDestructiveMigration()` أبداً — فهو يمحو
 *    مكتبة المستخدم (قوائمه وسجله وتنزيلاته) عند أول ترقية مخطط.
 * 3. `exportSchema = true`: ملف مخطط JSON يُصدَّر عند البناء
 *    ويُثبَّت في المستودع (`app/schemas/...`)، فيبقى تاريخ المخطط
 *    مرئياً وقابلاً للمراجعة. ملاحظة: ملف المخطط نفسه لا يولَّد
 *    إلا ببناء Room/KSP (CI)، فبعد أول بناء على هذا الإصدار يُؤخَذ
 *    الملف المولَّد ويُثبَّت في المستودع — انظر تقرير البناء.
 */
/**
 * v1.0.19 (528) — ترحيل v1→v2: عمودا `artist` و`addedAtMs`
 * في `media_items` فقط؛ الجداول الثلاثة الأخرى بلا تغيير.
 * `DEFAULT` في كل `ADD COLUMN` يملأ صفوف مكتبة قائمة
 * بالقيم نفسها التي يعلنها الكيان (`''` / `0`) — فلا صف
 * قديم يبقى بلا قيمة، ولا `NULL` يصل إلى حقل Kotlin
 * غير قابل للغياب. لا `fallbackToDestructiveMigration`
 * أبداً (سياسة الترحيل أعلاه). ملف المخطط `2.json`
 * يولَّده بناء CI (KSP) ويُثبَّت في المستودع بعده — انظر
 * تقرير البناء؛ لا يُولَّد على هذه الآلة (بلا Gradle).
 */
val MIGRATION_1_2: Migration = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE media_items ADD COLUMN artist TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE media_items ADD COLUMN addedAtMs INTEGER NOT NULL DEFAULT 0")
    }
}

/**
 * v1.0.20 (557) — ترحيل v2→v3: أعمدة `album` و`trackNumber`
 * و`discNumber` في `media_items` فقط؛ الجداول الثلاثة الأخرى
 * بلا تغيير. `DEFAULT` في كل `ADD COLUMN` يملأ صفوف مكتبة
 * قائمة بالقيم نفسها التي يعلنها الكيان (`''` / `0` / `0`) —
 * فلا صف قديم يبقى بلا قيمة، ولا `NULL` يصل إلى حقل Kotlin
 * غير قابل للغياب. 0 = غير معروف في الحقول الثلاثة عدداً
 * (انظر `MediaItemData.discNumber`: لماذا القرص 0 لا 1).
 * مستخدم v1 يمرّ 1→2→3 (Room يسلسل الترحيلين)، فترحيل
 * v1→v2 يبقى كما هو بلا مساس. لا `fallbackToDestructiveMigration`
 * أبداً (سياسة الترحيل أعلاه). ملف المخطط `3.json`
 * يولَّده بناء CI (KSP) ويُثبَّت في المستودع بعده — انظر
 * تقرير البناء؛ لا يُولَّد على هذه الآلة (بلا Gradle).
 */
val MIGRATION_2_3: Migration = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE media_items ADD COLUMN album TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE media_items ADD COLUMN trackNumber INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE media_items ADD COLUMN discNumber INTEGER NOT NULL DEFAULT 0")
    }
}

/**
 * v1.0.23 (580) — ترحيل v3→v4: عمود `originUrl` في
 * `download_tasks` فقط؛ الجداول الثلاثة الأخرى بلا تغيير.
 * `DEFAULT ''` يملأ صفوف مكتبة قائمة بالقيمة نفسها التي
 * يعلنها الكيان (`''`) — فلا صف قديم يبقى بلا قيمة، ولا
 * `NULL` يصل إلى حقل Kotlin غير قابل للغياب. مستخدم v1
 * يمرّ 1→2→3→4 (Room يسلسل الترحيلات)، فالترحيلات السابقة
 * تبقى كما هي بلا مساس. لا `fallbackToDestructiveMigration`
 * أبداً (سياسة الترحيل أعلاه). ملف المخطط `4.json`
 * يولَّده بناء CI (KSP) ويُثبَّت في المستودع بعده — انظر
 * تقرير البناء؛ لا يُولَّد على هذه الآلة (بلا Gradle).
 */
val MIGRATION_3_4: Migration = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE download_tasks ADD COLUMN originUrl TEXT NOT NULL DEFAULT ''")
    }
}

/**
 * v1.0.24 — ترحيل v4→v5: عمودا `audioUrl` و`expiresAtMs`
 * في `download_tasks` فقط؛ الجداول الثلاثة الأخرى بلا
 * تغيير. القيم الافتراضية (`''` و`0`) هي نفسها التي
 * يعلنها الكيان — فلا صف قديم يبقى بلا قيمة، ولا `NULL`
 * يصل إلى حقل Kotlin غير قابل للغياب. مستخدم v1 يمرّ
 * 1→2→3→4→5 (Room يسلسل الترحيلات)، فالترحيلات السابقة
 * تبقى كما هي بلا مساس. لا `fallbackToDestructiveMigration`
 * أبداً (سياسة الترحيل أعلاه). ملف المخطط `5.json`
 * يولَّده بناء CI (KSP) ويُثبَّت في المستودع بعده — انظر
 * تقرير البناء؛ لا يُولَّد على هذه الآلة (بلا Gradle).
 */
val MIGRATION_4_5: Migration = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE download_tasks ADD COLUMN audioUrl TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE download_tasks ADD COLUMN expiresAtMs INTEGER NOT NULL DEFAULT 0")
    }
}

/**
 * مجلد الشخص — ترحيل v5→v6: عمودا `sourceChannel` و
 * `folderPath` في `media_items` وعمود `sourceChannel`
 * في `download_tasks`. `DEFAULT ''` يملأ الصفوف القائمة
 * (لا قناة ولا مجلد معروفين لها — يُملآن عند مسح/تنزيل
 * لاحق)؛ لا `NULL` يصل إلى حقل Kotlin غير قابل للغياب.
 * الترحيلات السابقة بلا مساس، ولا
 * `fallbackToDestructiveMigration` أبداً.
 */
val MIGRATION_5_6: Migration = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE media_items ADD COLUMN sourceChannel TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE media_items ADD COLUMN folderPath TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE download_tasks ADD COLUMN sourceChannel TEXT NOT NULL DEFAULT ''")
    }
}

/**
 * الجولة 12 (حزمة B) — ترحيل v6→v7: مفتاح `media_items`
 * يصير مركّباً (`list`, `id`) بدل `id` وحده. SQLite لا
 * يغيّر مفتاحاً أساسياً بـ ALTER، فالجدول يُعاد بناؤه:
 * جدول جديد بالمخطط نفسه حرفياً عدا المفتاح، نسخ كل
 * الصفوف بأعمدتها كاملة، حذف القديم، إعادة تسمية. لا
 * فقدان: المفتاح القديم كان يمنع تكرار `id` أصلاً، فكل
 * صف قائم (`list`, `id`) فريد بالبناء وينتقل كما هو.
 * الجداول الثلاثة الأخرى بلا مساس، ولا
 * `fallbackToDestructiveMigration` أبداً.
 */
val MIGRATION_6_7: Migration = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `media_items_new` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `artistOrDesc` TEXT NOT NULL, `artist` TEXT NOT NULL DEFAULT '', `addedAtMs` INTEGER NOT NULL DEFAULT 0, `album` TEXT NOT NULL DEFAULT '', `trackNumber` INTEGER NOT NULL DEFAULT 0, `discNumber` INTEGER NOT NULL DEFAULT 0, `mediaUri` TEXT NOT NULL, `artworkUri` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `mediaType` TEXT NOT NULL, `category` TEXT NOT NULL, `isFavorite` INTEGER NOT NULL, `isLocal` INTEGER NOT NULL, `subtitleUri` TEXT, `list` TEXT NOT NULL, `sourceChannel` TEXT NOT NULL DEFAULT '', `folderPath` TEXT NOT NULL DEFAULT '', PRIMARY KEY(`list`, `id`))"
        )
        db.execSQL(
            "INSERT INTO `media_items_new` (`id`, `title`, `artistOrDesc`, `artist`, `addedAtMs`, `album`, `trackNumber`, `discNumber`, `mediaUri`, `artworkUri`, `durationMs`, `mediaType`, `category`, `isFavorite`, `isLocal`, `subtitleUri`, `list`, `sourceChannel`, `folderPath`) " +
                "SELECT `id`, `title`, `artistOrDesc`, `artist`, `addedAtMs`, `album`, `trackNumber`, `discNumber`, `mediaUri`, `artworkUri`, `durationMs`, `mediaType`, `category`, `isFavorite`, `isLocal`, `subtitleUri`, `list`, `sourceChannel`, `folderPath` FROM `media_items`"
        )
        db.execSQL("DROP TABLE `media_items`")
        db.execSQL("ALTER TABLE `media_items_new` RENAME TO `media_items`")
    }
}

/**
 * الجولة 13 — ترحيل v7→v8 موحّد (حزمتا A وB): جدول
 * `voiceprints` جديد (بصمات صوت المتحدث لمجلد الشخص)
 * وعمود `sourceUrl` في `media_items` (الرابط الأصلي
 * لـ«إعادة التحميل بصيغة أخرى»)؛ بقية الجداول بلا مساس
 * والمفتاح المركّب (`list`, `id`) كما هو. لا
 * `fallbackToDestructiveMigration` أبداً.
 */
val MIGRATION_7_8: Migration = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `voiceprints` (`trackKey` TEXT NOT NULL, `fileFingerprint` TEXT NOT NULL, `modelVersion` TEXT NOT NULL, `embedding` BLOB, `quality` REAL NOT NULL, `failureReason` TEXT, `updatedAtMs` INTEGER NOT NULL, PRIMARY KEY(`trackKey`))"
        )
        db.execSQL("ALTER TABLE media_items ADD COLUMN sourceUrl TEXT NOT NULL DEFAULT ''")
    }
}

/**
 * الجولة 14 (حزمة C) — ترحيل v8→v9: عمود `thumbnailUrl`
 * في `download_tasks` فقط (رابط غلاف المنصة ينجو من موت
 * العملية)؛ بقية الجداول بلا مساس. لا
 * `fallbackToDestructiveMigration` أبداً.
 */
val MIGRATION_8_9: Migration = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE download_tasks ADD COLUMN thumbnailUrl TEXT NOT NULL DEFAULT ''")
    }
}

/**
 * الجولة 17 — ترحيل v9→v10 موحّد (حزمتا A وB): عمود
 * `mediaLabel` في `download_tasks` (هوية الوسيط المختار
 * من وسائط متعددة) وجدول `play_counts` جديد (عدّاد
 * تشغيل «الأكثر تشغيلاً» يبدأ من الصفر بصدق)؛ بقية
 * الجداول بلا مساس فلا فقدان. لا
 * `fallbackToDestructiveMigration` أبداً.
 */
val MIGRATION_9_10: Migration = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE download_tasks ADD COLUMN mediaLabel TEXT NOT NULL DEFAULT ''")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `play_counts` (`mediaType` TEXT NOT NULL, `itemId` TEXT NOT NULL, `count` INTEGER NOT NULL, `lastPlayedAtMs` INTEGER NOT NULL, PRIMARY KEY(`mediaType`, `itemId`))"
        )
    }
}

/**
 * الجولة 21 (حزمة D) — ترحيل v10→v11: أربعة أعمدة
 * وسوم يدوية قابلة للغياب في `media_items` فقط
 * (تحرير وسوم عنصر المسح يصمد بعد إعادة المسح)؛
 * بقية الجداول بلا مساس. بلا DEFAULT: صف قائم يقرأ
 * null = لم يُحرَّر قط، وهو الصدق — لا وسم يدوي
 * يُخترع لمكتبة قائمة. لا
 * `fallbackToDestructiveMigration` أبداً.
 */
val MIGRATION_10_11: Migration = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE media_items ADD COLUMN manualTitle TEXT")
        db.execSQL("ALTER TABLE media_items ADD COLUMN manualArtist TEXT")
        db.execSQL("ALTER TABLE media_items ADD COLUMN manualAlbum TEXT")
        db.execSQL("ALTER TABLE media_items ADD COLUMN manualDescription TEXT")
    }
}

@Database(
    entities = [MediaItemEntity::class, PlaylistEntity::class, HistoryEntity::class, DownloadTaskEntity::class, VoiceprintEntity::class, PlayCountEntity::class],
    version = 11,
    exportSchema = true
)
abstract class AWLibraryDatabase : RoomDatabase() {
    abstract fun mediaItemDao(): MediaItemDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun historyDao(): HistoryDao
    abstract fun downloadTaskDao(): DownloadTaskDao
    abstract fun voiceprintDao(): VoiceprintDao
    abstract fun playCountDao(): PlayCountDao
}
