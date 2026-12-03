package com.dayword.app.data

import androidx.room.Room
import com.dayword.app.backup.WordbookBackup
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class WordDeletionTest {
    private fun database() = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), WordDatabase::class.java).allowMainThreadQueries().build()

    private suspend fun seed(db: WordDatabase) {
        val dao = db.wordDao()
        for (word in listOf("apple", "pear")) {
            dao.cacheWord(CachedWord(word, "", "$word meaning", "", ""))
            dao.initializeReview(ReviewState(word, 100))
            dao.addReviewLog(ReviewLog(word = word, reviewedAt = 50, grade = "KNOWN"))
            dao.saveSources(listOf(SavedSource(word, "shared", "词典", "<b>$word</b>", word, "", "")))
        }
        dao.saveStyles(listOf(SavedStyle("shared", "b{color:red}")))
        dao.addWordDay(WordDay("apple", "2026-12-01", 1))
        dao.addWordDay(WordDay("apple", "2026-12-02", 2))
        dao.addWordDay(WordDay("pear", "2026-12-01", 3))
        dao.insertDailyPlan(DailyPlanEntity("2026-12-04"))
        dao.insertDailyTasks(listOf(
            DailyTaskEntity("2026-12-04", "recent", "apple", "2026-12-01"),
            DailyTaskEntity("2026-12-04", "recent", "apple", "2026-12-02"),
            DailyTaskEntity("2026-12-04", "recent", "pear", "2026-12-01")
        ))
        dao.saveArchiveCursor(ArchiveCursorEntity(nextDate = "2026-12-01"))
    }

    @Test fun deletingOneDateKeepsOtherDatesSourcesAndReviewProgress() = runBlocking {
        val db = database()
        try {
            seed(db)
            val repo = WordRepository(db); val dao = db.wordDao()
            assertEquals(1, repo.delete(" APPLE ", "2026-12-01"))
            assertEquals(listOf("pear"), dao.wordsForDate("2026-12-01").map { it.word })
            assertEquals("apple", dao.wordsForDate("2026-12-02").single().word)
            assertEquals(setOf("apple" to "2026-12-02", "pear" to "2026-12-01"), dao.dailyTasks("2026-12-04", "recent").map { it.word to it.sourceDate }.toSet())
            assertNotNull(dao.cachedWord("apple"))
            assertEquals(1, dao.savedSources("apple").size)
            assertEquals(2, dao.observeReviewCount().first())
            assertNotNull(dao.savedStyle("shared"))
            assertEquals(0, repo.delete("apple", "2026-12-01"))
        } finally { db.close() }
    }

    @Test fun deletingEveryDateCleansSnapshotsAndTasksWithoutTouchingOtherWords() = runBlocking {
        val db = database(); val restored = database()
        try {
            seed(db)
            val repo = WordRepository(db); val dao = db.wordDao()
            assertEquals(2, repo.delete("apple", "2026-12-01", allDates = true))
            assertFalse(dao.isSaved("apple"))
            assertNull(dao.cachedWord("apple"))
            assertTrue(dao.savedSources("apple").isEmpty())
            assertEquals("pear", dao.dailyTasks("2026-12-04", "recent").single().word)
            assertEquals(listOf("pear"), dao.observeDueWords(1000).first().map { it.word })
            assertEquals(1, dao.observeReviewCount().first())
            assertNotNull(dao.savedStyle("shared"))
            // An outstanding online lookup must not recreate a deleted bookmark.
            repo.cache(DictionaryEntry(word = "apple", meanings = listOf(Meaning(definitions = listOf(Definition("A fruit"))))))
            assertTrue(dao.savedSources("apple").isEmpty())
            WordbookBackup(restored).restore(WordbookBackup(db).export())
            assertEquals(listOf("pear"), restored.wordDao().observeWordbook().first().map { it.word })
            assertTrue(restored.wordDao().savedSources("apple").isEmpty())
            assertEquals(1, repo.delete("pear", "2026-12-01"))
            assertNull(dao.savedStyle("shared"))
            assertNull(dao.archiveCursor())
            assertTrue(dao.observeWordbook().first().isEmpty())
        } finally { db.close(); restored.close() }
    }
}
