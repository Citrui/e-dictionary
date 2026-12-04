package com.dayword.app.data

import androidx.room.Room
import com.dayword.app.backup.WordbookBackup
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class MemorizationTest {
    private fun database() = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), WordDatabase::class.java).allowMainThreadQueries().build()

    @Test fun manualCompletionPreservesOrderBackupsAndOtherDaysReviewTasks() = runBlocking {
        val db = database(); val restored = database()
        try {
            val dao = db.wordDao(); val repo = WordRepository(db)
            val today = LocalDate.now(); val yesterday = today.minusDays(1).toString()
            for ((word, time) in listOf("zebra" to 1L, "apple" to 3L, "middle" to 2L)) {
                dao.cacheWord(CachedWord(word, "", word, "", ""))
                dao.addWordDay(WordDay(word, yesterday, time))
            }
            // Same spelling on a different date must not change yesterday's ordering.
            dao.addWordDay(WordDay("apple", today.minusDays(3).toString(), 0L))
            val initial = repo.todayPlan()
            assertFalse(initial.memorizationComplete)
            assertEquals(listOf("zebra", "middle", "apple"), initial.memorize.map { it.word })
            dao.insertDailyTasks(listOf(DailyTaskEntity(today.plusDays(1).toString(), "memorize", "apple", yesterday)))
            repo.completeMemorization(initial.studyDate)
            repo.completeMemorization(initial.studyDate)
            val completed = WordRepository(db).todayPlan()
            assertTrue(completed.memorizationComplete)
            assertEquals(initial.memorize.map { it.word }, completed.memorize.map { it.word })
            assertEquals(initial.recent.tasks, completed.recent.tasks)
            assertFalse(dao.memorizeTasks(today.plusDays(1).toString()).single().known)
            WordbookBackup(restored).restore(WordbookBackup(db).export())
            assertTrue(WordRepository(restored).todayPlan().memorizationComplete)
            assertEquals(listOf("zebra", "middle", "apple"), WordRepository(restored).todayPlan().memorize.map { it.word })
        } finally { db.close(); restored.close() }
    }

    @Test fun emptyDayCannotBeMarkedAsCompleted() = runBlocking {
        val db = database()
        try {
            val repo = WordRepository(db); val plan = repo.todayPlan()
            repo.completeMemorization(plan.studyDate)
            assertFalse(repo.todayPlan().memorizationComplete)
        } finally { db.close() }
    }
}
