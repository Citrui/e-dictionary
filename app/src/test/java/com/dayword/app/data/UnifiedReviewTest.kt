package com.dayword.app.data

import androidx.room.Room
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class UnifiedReviewTest {
    private fun database() = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), WordDatabase::class.java).allowMainThreadQueries().build()

    @Test fun partialArchiveWindowIsReviewedWithoutWaitingForFiveMatureDays() = runBlocking {
        val db = database()
        try {
            val dao = db.wordDao()
            val today = LocalDate.now(ZoneId.systemDefault())
            val archiveDate = today.minusDays(7)
            val recentDate = today.minusDays(3)
            for ((word, date) in listOf("archive" to archiveDate, "recent" to recentDate)) {
                dao.cacheWord(CachedWord(word, "", word, "", ""))
                dao.initializeReview(ReviewState(word, 1))
                dao.addWordDay(WordDay(word, date.toString(), date.toEpochDay()))
            }

            val plan = WordRepository(db).todayPlan()

            assertEquals(archiveDate.toString(), plan.cycleStartDate)
            assertEquals(archiveDate.toString(), plan.cycleEndDate)
            assertEquals(1, plan.cycleDateCount)
            assertEquals(setOf("archive", "recent"), plan.recent.tasks.map { it.word }.toSet())
            assertEquals(archiveDate.toString(), dao.archiveCursor()!!.nextDate)
        } finally { db.close() }
    }

    @Test fun archiveBatchSkipsEmptyDatesAndWrapsTailToReachFiveWordDates() = runBlocking {
        val db = database()
        try {
            val dao = db.wordDao()
            val today = LocalDate.now(ZoneId.systemDefault())
            val dates = (0..6).map { today.minusDays(8L + 2L * it) }.sorted()
            dates.forEachIndexed { index, date ->
                val word = "archive$index"
                dao.cacheWord(CachedWord(word, "", word, "", ""))
                dao.initializeReview(ReviewState(word, 1))
                dao.addWordDay(WordDay(word, date.toString(), date.toEpochDay()))
            }
            dao.saveArchiveCursor(ArchiveCursorEntity(nextDate = dates[5].toString()))

            val plan = WordRepository(db).todayPlan()
            val historicalTasks = plan.recent.tasks.filter { LocalDate.parse(it.sourceDate).isBefore(today.minusDays(6)) }

            assertEquals(5, plan.cycleDateCount)
            assertEquals(setOf(dates[5], dates[6], dates[0], dates[1], dates[2]).map { it.toString() }.toSet(), historicalTasks.map { it.sourceDate }.toSet())
            assertEquals(dates[3].toString(), dao.archiveCursor()!!.nextDate)
        } finally { db.close() }
    }

    @Test fun existingTodayPlanGetsNewPartialArchiveTasksWithoutResettingRecentTasks() = runBlocking {
        val db = database()
        try {
            val dao = db.wordDao()
            val today = LocalDate.now(ZoneId.systemDefault())
            val archiveDate = today.minusDays(7)
            val recentDate = today.minusDays(3)
            for ((word, date) in listOf("archive" to archiveDate, "recent" to recentDate)) {
                dao.cacheWord(CachedWord(word, "", word, "", ""))
                dao.initializeReview(ReviewState(word, 1))
                dao.addWordDay(WordDay(word, date.toString(), date.toEpochDay()))
            }
            dao.insertDailyPlan(DailyPlanEntity(today.toString()))
            dao.insertDailyTasks(listOf(DailyTaskEntity(today.toString(), "recent", "recent", recentDate.toString())))

            val plan = WordRepository(db).todayPlan()

            assertEquals(setOf("archive", "recent"), plan.recent.tasks.map { it.word }.toSet())
            assertEquals(archiveDate.toString(), dao.dailyPlan(today.toString())!!.cycleStartDate)
        } finally { db.close() }
    }

    @Test fun recentAndArchiveWordsShareOneReviewQueueAndRound() = runBlocking {
        val db = database()
        try {
            val dao = db.wordDao()
            val today = LocalDate.now(ZoneId.systemDefault())
            val oldDate = today.minusDays(30)
            val recentDate = today.minusDays(3)
            for ((word, date) in listOf("archive" to oldDate, "recent" to recentDate)) {
                dao.cacheWord(CachedWord(word, "", word, "", ""))
                dao.initializeReview(ReviewState(word, 1))
                dao.addWordDay(WordDay(word, date.toString(), date.toEpochDay()))
            }
            dao.saveArchiveCursor(ArchiveCursorEntity(nextDate = oldDate.toString()))
            val repo = WordRepository(db)
            val first = repo.todayPlan()
            assertEquals(2, first.recent.total)
            assertEquals(setOf("archive", "recent"), first.recent.tasks.map { it.word }.toSet())
            assertTrue(first.cycle.tasks.isEmpty())
            assertEquals(0, first.cycle.total)
            val archive = first.recent.tasks.first { it.word == "archive" }
            repo.markMissed(first.studyDate, TaskBucket.RECENT, archive, first.recent.round)
            first.recent.tasks.filter { it.word != "archive" }.forEach { repo.markRemembered(first.studyDate, TaskBucket.RECENT, it) }
            assertTrue(repo.todayPlan().recent.tasks.isEmpty())
            repo.advanceRound(first.studyDate, TaskBucket.RECENT)
            val next = repo.todayPlan()
            assertEquals(2, next.recent.round)
            assertEquals(listOf("archive"), next.recent.tasks.map { it.word })
        } finally { db.close() }
    }

    @Test fun oldCycleBucketMigratesToUnifiedReviewAndRound() = runBlocking {
        val db = database()
        try {
            val dao = db.wordDao()
            dao.cacheWord(CachedWord("recent", "", "", "", ""))
            dao.cacheWord(CachedWord("archive", "", "", "", ""))
            dao.insertDailyPlan(DailyPlanEntity("2026-12-04", recentRound = 2, cycleRound = 4))
            dao.insertDailyTasks(listOf(
                DailyTaskEntity("2026-12-04", "recent", "recent", "2026-11-28", false, 1),
                DailyTaskEntity("2026-12-04", "cycle", "archive", "2026-10-01", false, 3)
            ))
            val sql = db.openHelper.writableDatabase
            sql.execSQL("CREATE TABLE daily_tasks_legacy (studyDate TEXT NOT NULL, bucket TEXT NOT NULL, word TEXT NOT NULL, sourceDate TEXT NOT NULL, known INTEGER NOT NULL, lastMissedRound INTEGER NOT NULL, PRIMARY KEY(studyDate,bucket,word,sourceDate))")
            sql.execSQL("INSERT INTO daily_tasks_legacy SELECT studyDate,bucket,word,sourceDate,known,lastMissedRound FROM daily_tasks")
            sql.execSQL("DROP TABLE daily_tasks"); sql.execSQL("ALTER TABLE daily_tasks_legacy RENAME TO daily_tasks")
            WordDatabase.MIGRATION_4_5.migrate(sql)
            WordDatabase.MIGRATION_7_8.migrate(sql)
            assertEquals(4, dao.dailyPlan("2026-12-04")!!.recentRound)
            assertEquals(setOf("recent", "archive"), dao.dailyTasks("2026-12-04", "recent").map { it.word }.toSet())
            assertTrue(dao.dailyTasks("2026-12-04", "cycle").isEmpty())
        } finally { db.close() }
    }
}
