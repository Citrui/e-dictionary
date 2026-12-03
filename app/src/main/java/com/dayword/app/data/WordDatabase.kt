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
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "dictionary_cache")
data class CachedWord(
    @PrimaryKey val word: String,
    val phonetic: String,
    val meaning: String,
    val example: String,
    val audioUrl: String
)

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

data class WordbookRow(
    val word: String,
    val dateKey: String,
    val addedAt: Long,
    val phonetic: String,
    val meaning: String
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
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun cacheWord(word: CachedWord)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addWordDay(wordDay: WordDay)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun initializeReview(state: ReviewState)

    @Insert
    suspend fun addReviewLog(log: ReviewLog)

    @Query("SELECT * FROM dictionary_cache WHERE word = :word LIMIT 1")
    suspend fun cachedWord(word: String): CachedWord?

    @Query("SELECT d.word, d.dateKey, d.addedAt, c.phonetic, c.meaning FROM word_days d JOIN dictionary_cache c ON c.word = d.word ORDER BY d.dateKey DESC, d.addedAt DESC")
    fun observeWordbook(): Flow<List<WordbookRow>>

    @Query("SELECT c.word, c.phonetic, c.meaning, c.example, r.reviewCount, r.intervalDays FROM review_state r JOIN dictionary_cache c ON c.word = r.word WHERE r.nextReviewAt <= :now ORDER BY r.nextReviewAt ASC")
    fun observeDueWords(now: Long): Flow<List<DueWordRow>>

    @Query("UPDATE review_state SET nextReviewAt = :nextReviewAt, reviewCount = reviewCount + 1, intervalDays = :intervalDays, lastReviewedAt = :reviewedAt WHERE word = :word")
    suspend fun updateReview(word: String, nextReviewAt: Long, intervalDays: Int, reviewedAt: Long)

    @Query("SELECT COUNT(*) FROM review_log")
    fun observeReviewCount(): Flow<Int>
}

@Database(
    entities = [CachedWord::class, WordDay::class, ReviewState::class, ReviewLog::class],
    version = 1,
    exportSchema = false
)
abstract class WordDatabase : RoomDatabase() {
    abstract fun wordDao(): WordDao

    companion object {
        @Volatile private var instance: WordDatabase? = null

        fun get(context: Context): WordDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                WordDatabase::class.java,
                "dayword.db"
            ).build().also { instance = it }
        }
    }
}
