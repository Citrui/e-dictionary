package com.dayword.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "dictionary_cache")
data class CachedWord(
    @PrimaryKey val word: String,
    val phonetic: String,
    val meaning: String,
    val example: String,
    val audioUrl: String
)

@Entity(tableName = "saved_sources", primaryKeys = ["word", "sourceId"])
data class SavedSource(
    val word: String, val sourceId: String, val sourceName: String,
    val html: String, val meaning: String, val phonetic: String, val example: String
)

@Entity(tableName = "saved_styles")
data class SavedStyle(@PrimaryKey val dictionaryId: String, val css: String)

@Entity(tableName = "network_cache")
data class NetworkWord(
    @PrimaryKey val word: String,
    val phonetic: String,
    val meaning: String,
    val example: String,
    val audioUrl: String
)

@Entity(tableName = "chinese_network_cache")
data class ChineseNetworkWord(
    @PrimaryKey val word: String,
    val phonetic: String,
    val meaning: String,
    val example: String,
    val audioUrl: String
)

@Entity(tableName = "check_ins")
data class CheckIn(@PrimaryKey val studyDate: String, val completedAt: Long)

@Entity(tableName = "word_days", primaryKeys = ["word", "dateKey"])
data class WordDay(
    val word: String,
    val dateKey: String,
    val addedAt: Long
)

@Entity(tableName = "review_state")
data class ReviewState(
    @PrimaryKey val word: String,
    val nextReviewAt: Long,
    val reviewCount: Int = 0,
    val intervalDays: Int = 0,
    val lastReviewedAt: Long? = null
)

@Entity(tableName = "review_log")
data class ReviewLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val word: String,
    val reviewedAt: Long,
    val grade: String
)

@Entity(tableName = "daily_plans")
data class DailyPlanEntity(
    @PrimaryKey val studyDate: String,
    val recentRound: Int = 1,
    val cycleRound: Int = 1,
    val cycleStartDate: String? = null,
    val cycleEndDate: String? = null
)

@Entity(tableName = "daily_tasks", primaryKeys = ["studyDate", "bucket", "word", "sourceDate"])
data class DailyTaskEntity(
    val studyDate: String,
    val bucket: String,
    val word: String,
    val sourceDate: String,
    val known: Boolean = false,
    val lastMissedRound: Int = 0,
    val reviewOrder: Int = 0
)

@Entity(tableName = "archive_cursor")
data class ArchiveCursorEntity(
    @PrimaryKey val id: Int = 1,
    val nextDate: String
)

data class WordbookRow(
    val word: String,
    val dateKey: String,
    val addedAt: Long,
    val phonetic: String,
    val meaning: String,
    val example: String
)

data class DailyTaskRow(
    val studyDate: String,
    val bucket: String,
    val word: String,
    val sourceDate: String,
    val phonetic: String,
    val meaning: String,
    val example: String,
    val known: Boolean,
    val lastMissedRound: Int,
    val reviewOrder: Int = 0
)

data class DueWordRow(
    val word: String,
    val phonetic: String,
    val meaning: String,
    val example: String,
    val reviewCount: Int,
    val intervalDays: Int
)

@Dao
interface WordDao {
    @Query("DELETE FROM word_days WHERE word = :word AND (:allDates OR dateKey = :dateKey)")
    suspend fun deleteWordDays(word: String, dateKey: String, allDates: Boolean): Int

    @Query("DELETE FROM daily_tasks WHERE word = :word AND (:allDates OR sourceDate = :dateKey)")
    suspend fun deleteWordTasks(word: String, dateKey: String, allDates: Boolean)

    @Query("DELETE FROM dictionary_cache WHERE word = :word")
    suspend fun deleteSavedWord(word: String)

    @Query("DELETE FROM saved_sources WHERE word = :word")
    suspend fun deleteSavedSources(word: String)

    @Query("DELETE FROM review_state WHERE word = :word")
    suspend fun deleteReviewState(word: String)

    @Query("DELETE FROM review_log WHERE word = :word")
    suspend fun deleteReviewLogs(word: String)

    @Query("DELETE FROM saved_styles WHERE dictionaryId NOT IN (SELECT sourceId FROM saved_sources)")
    suspend fun deleteUnusedStyles()

    @Query("DELETE FROM archive_cursor WHERE NOT EXISTS (SELECT 1 FROM word_days)")
    suspend fun resetEmptyArchiveCursor()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveSources(sources: List<SavedSource>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveStyles(styles: List<SavedStyle>)

    @Query("SELECT * FROM saved_sources WHERE word = :word ORDER BY sourceId")
    suspend fun savedSources(word: String): List<SavedSource>

    @Query("SELECT * FROM saved_styles WHERE dictionaryId = :id")
    suspend fun savedStyle(id: String): SavedStyle?

    @Query("SELECT EXISTS(SELECT 1 FROM word_days WHERE word = :word)")
    suspend fun isSaved(word: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun cacheWord(word: CachedWord)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun cacheNetwork(word: NetworkWord)

    @Query("SELECT * FROM network_cache WHERE word = :word LIMIT 1")
    suspend fun cachedNetwork(word: String): CachedWord?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun cacheChineseNetwork(word: ChineseNetworkWord)

    @Query("SELECT * FROM chinese_network_cache WHERE word = :word LIMIT 1")
    suspend fun cachedChineseNetwork(word: String): CachedWord?

    @Query("SELECT word FROM dictionary_cache WHERE word >= :prefix AND word < :end ORDER BY word LIMIT 12")
    suspend fun suggestCached(prefix: String, end: String): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addWordDay(wordDay: WordDay)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun initializeReview(state: ReviewState)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDailyPlan(plan: DailyPlanEntity)

    @Query("UPDATE daily_plans SET cycleStartDate = :startDate, cycleEndDate = :endDate WHERE studyDate = :studyDate")
    suspend fun updateArchiveWindow(studyDate: String, startDate: String, endDate: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDailyTasks(tasks: List<DailyTaskEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveArchiveCursor(cursor: ArchiveCursorEntity)

    @Insert
    suspend fun addReviewLog(log: ReviewLog)

    @Query("SELECT * FROM dictionary_cache WHERE word = :word LIMIT 1")
    suspend fun cachedWord(word: String): CachedWord?

    @Query("SELECT * FROM daily_plans WHERE studyDate = :studyDate LIMIT 1")
    suspend fun dailyPlan(studyDate: String): DailyPlanEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM check_ins WHERE studyDate = :studyDate)")
    suspend fun hasCheckIn(studyDate: String): Boolean

    @Query("SELECT * FROM archive_cursor WHERE id = 1 LIMIT 1")
    suspend fun archiveCursor(): ArchiveCursorEntity?

    @Query("SELECT MIN(dateKey) FROM word_days")
    suspend fun oldestWordDate(): String?

    @Query("SELECT MAX(dateKey) FROM word_days")
    suspend fun newestWordDate(): String?

    @Query("SELECT d.word, d.dateKey AS sourceDate FROM word_days d WHERE d.dateKey = :dateKey ORDER BY d.addedAt, d.word")
    suspend fun wordsForDate(dateKey: String): List<WordDateRow>

    @Query("SELECT d.word, d.dateKey AS sourceDate FROM word_days d WHERE d.dateKey BETWEEN :startDate AND :endDate ORDER BY d.dateKey, d.addedAt, d.word")
    suspend fun wordsForDateRange(startDate: String, endDate: String): List<WordDateRow>

    @Query("SELECT d.studyDate, d.bucket, d.word, d.sourceDate, c.phonetic, c.meaning, c.example, d.known, d.lastMissedRound, d.reviewOrder FROM daily_tasks d JOIN dictionary_cache c ON c.word = d.word WHERE d.studyDate = :studyDate AND d.bucket = :bucket ORDER BY d.reviewOrder, d.sourceDate, d.word")
    suspend fun dailyTasks(studyDate: String, bucket: String): List<DailyTaskRow>

    @Query("SELECT d.studyDate, d.bucket, d.word, d.sourceDate, c.phonetic, c.meaning, c.example, d.known, d.lastMissedRound, d.reviewOrder FROM daily_tasks d JOIN dictionary_cache c ON c.word = d.word LEFT JOIN word_days w ON w.word = d.word AND w.dateKey = d.sourceDate WHERE d.studyDate = :studyDate AND d.bucket = 'memorize' ORDER BY d.sourceDate, w.addedAt, d.word")
    suspend fun memorizeTasks(studyDate: String): List<DailyTaskRow>

    @Query("UPDATE daily_tasks SET known = 1 WHERE studyDate = :studyDate AND bucket = 'memorize'")
    suspend fun completeMemorization(studyDate: String)

    @Query("UPDATE daily_tasks SET known = 1 WHERE studyDate = :studyDate AND bucket = :bucket AND word = :word AND sourceDate = :sourceDate")
    suspend fun markTaskKnown(studyDate: String, bucket: String, word: String, sourceDate: String)

    @Query("UPDATE daily_tasks SET lastMissedRound = :round WHERE studyDate = :studyDate AND bucket = :bucket AND word = :word AND sourceDate = :sourceDate AND known = 0")
    suspend fun markTaskMissed(studyDate: String, bucket: String, word: String, sourceDate: String, round: Int)

    @Query("UPDATE daily_plans SET recentRound = recentRound + 1 WHERE studyDate = :studyDate")
    suspend fun nextRecentRound(studyDate: String)

    @Query("UPDATE daily_plans SET cycleRound = cycleRound + 1 WHERE studyDate = :studyDate")
    suspend fun nextCycleRound(studyDate: String)

    @Query("SELECT d.word, d.dateKey, d.addedAt, c.phonetic, c.meaning, c.example FROM word_days d JOIN dictionary_cache c ON c.word = d.word ORDER BY d.dateKey DESC, d.addedAt DESC")
    fun observeWordbook(): Flow<List<WordbookRow>>

    @Query("SELECT c.word, c.phonetic, c.meaning, c.example, r.reviewCount, r.intervalDays FROM review_state r JOIN dictionary_cache c ON c.word = r.word WHERE r.nextReviewAt <= :now ORDER BY r.nextReviewAt ASC")
    fun observeDueWords(now: Long): Flow<List<DueWordRow>>

    @Query("UPDATE review_state SET nextReviewAt = :nextReviewAt, reviewCount = reviewCount + 1, intervalDays = :intervalDays, lastReviewedAt = :reviewedAt WHERE word = :word")
    suspend fun updateReview(word: String, nextReviewAt: Long, intervalDays: Int, reviewedAt: Long)

    @Query("SELECT * FROM check_ins ORDER BY studyDate DESC")
    fun observeCheckIns(): Flow<List<CheckIn>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addCheckIn(checkIn: CheckIn)

    @Query("SELECT EXISTS(SELECT 1 FROM daily_tasks WHERE studyDate = :date AND bucket IN ('recent', 'cycle')) AND NOT EXISTS(SELECT 1 FROM daily_tasks WHERE studyDate = :date AND bucket IN ('recent', 'cycle') AND known = 0) AND (NOT EXISTS(SELECT 1 FROM daily_tasks WHERE studyDate = :date AND bucket = 'memorize') OR NOT EXISTS(SELECT 1 FROM daily_tasks WHERE studyDate = :date AND bucket = 'memorize' AND known = 0))")
    suspend fun eligibleForCheckIn(date: String): Boolean

    @Query("SELECT COUNT(*) FROM review_log")
    fun observeReviewCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM daily_tasks WHERE studyDate = :studyDate AND bucket = :bucket AND known = 0")
    suspend fun unrememberedCount(studyDate: String, bucket: String): Int

    @Query("SELECT COUNT(*) FROM daily_tasks WHERE studyDate = :studyDate AND bucket = :bucket AND known = 0 AND lastMissedRound < :round")
    suspend fun pendingCount(studyDate: String, bucket: String, round: Int): Int
}

data class WordDateRow(val word: String, val sourceDate: String)

@Database(
    entities = [
        CachedWord::class, WordDay::class, ReviewState::class, ReviewLog::class,
        DailyPlanEntity::class, DailyTaskEntity::class, ArchiveCursorEntity::class, NetworkWord::class, ChineseNetworkWord::class, SavedSource::class, SavedStyle::class, CheckIn::class
    ],
    version = 8,
    exportSchema = false
)
abstract class WordDatabase : RoomDatabase() {
    abstract fun wordDao(): WordDao

    companion object {
        @Volatile private var instance: WordDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `daily_plans` (`studyDate` TEXT NOT NULL, `recentRound` INTEGER NOT NULL, `cycleRound` INTEGER NOT NULL, `cycleStartDate` TEXT, `cycleEndDate` TEXT, PRIMARY KEY(`studyDate`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `daily_tasks` (`studyDate` TEXT NOT NULL, `bucket` TEXT NOT NULL, `word` TEXT NOT NULL, `sourceDate` TEXT NOT NULL, `known` INTEGER NOT NULL, `lastMissedRound` INTEGER NOT NULL, PRIMARY KEY(`studyDate`, `bucket`, `word`, `sourceDate`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `archive_cursor` (`id` INTEGER NOT NULL, `nextDate` TEXT NOT NULL, PRIMARY KEY(`id`))")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `network_cache` (`word` TEXT NOT NULL, `phonetic` TEXT NOT NULL, `meaning` TEXT NOT NULL, `example` TEXT NOT NULL, `audioUrl` TEXT NOT NULL, PRIMARY KEY(`word`))")
                db.execSQL("INSERT INTO network_cache SELECT * FROM dictionary_cache")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `saved_sources` (`word` TEXT NOT NULL, `sourceId` TEXT NOT NULL, `sourceName` TEXT NOT NULL, `html` TEXT NOT NULL, `meaning` TEXT NOT NULL, `phonetic` TEXT NOT NULL, `example` TEXT NOT NULL, PRIMARY KEY(`word`, `sourceId`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `saved_styles` (`dictionaryId` TEXT NOT NULL, `css` TEXT NOT NULL, PRIMARY KEY(`dictionaryId`))")
            }
        }

        internal val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Recent days and the rotating archive now share one review round per day.
                db.execSQL("UPDATE daily_plans SET recentRound = MAX(recentRound, cycleRound)")
                db.execSQL("INSERT OR REPLACE INTO daily_tasks (studyDate, bucket, word, sourceDate, known, lastMissedRound) SELECT studyDate, 'recent', word, sourceDate, known, lastMissedRound FROM daily_tasks WHERE bucket = 'cycle'")
                db.execSQL("DELETE FROM daily_tasks WHERE bucket = 'cycle'")
            }
        }

        internal val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `chinese_network_cache` (`word` TEXT NOT NULL, `phonetic` TEXT NOT NULL, `meaning` TEXT NOT NULL, `example` TEXT NOT NULL, `audioUrl` TEXT NOT NULL, PRIMARY KEY(`word`))")
            }
        }

        internal val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `check_ins` (`studyDate` TEXT NOT NULL, `completedAt` INTEGER NOT NULL, PRIMARY KEY(`studyDate`))")
            }
        }

        internal val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `daily_tasks` ADD COLUMN `reviewOrder` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE daily_tasks SET reviewOrder = ABS(RANDOM() % 2147483647) WHERE bucket IN ('recent', 'cycle')")
            }
        }

        fun get(context: Context): WordDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                WordDatabase::class.java,
                "dayword.db"
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8).build().also { instance = it }
        }
    }
}
