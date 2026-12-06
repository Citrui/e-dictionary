package com.dayword.app.data

import androidx.room.Room
import com.dayword.app.backup.WordbookBackup
import com.dayword.app.checkInStreak
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class CheckInTest {
    private fun database() = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), WordDatabase::class.java).allowMainThreadQueries().build()
    private suspend fun seed(db: WordDatabase, date: String, study: Boolean = true, review: Boolean = true) {
        val dao = db.wordDao()
        dao.insertDailyPlan(DailyPlanEntity(date))
        for (bucket in listOfNotNull(if (study) "memorize" else null, if (review) "recent" else null)) {
            dao.cacheWord(CachedWord(bucket, "", bucket, "", ""))
            dao.addWordDay(WordDay(bucket, date, 1))
            dao.insertDailyTasks(listOf(DailyTaskEntity(date, bucket, bucket, date)))
        }
    }

    @Test fun bothCompletionOrdersEarnOnePersistentCheckInAndMissedRoundDoesNot() = runBlocking {
        for (studyFirst in listOf(true, false)) {
            val db = database(); val restored = database()
            try {
                val today = LocalDate.now().toString(); seed(db, today)
                val repo = WordRepository(db)
                val task = db.wordDao().dailyTasks(today, "recent").single()
                repo.markMissed(today, TaskBucket.RECENT, task, 1)
                if (studyFirst) repo.completeMemorization(today) else repo.markRemembered(today, TaskBucket.RECENT, task)
                assertTrue(repo.checkIns.first().isEmpty())
                if (studyFirst) repo.markRemembered(today, TaskBucket.RECENT, task) else repo.completeMemorization(today)
                val earned = repo.checkIns.first().single()
                repo.completeMemorization(today)
                assertEquals(earned, repo.checkIns.first().single())
                WordbookBackup(restored).restore(WordbookBackup(db).export())
                assertEquals(earned, WordRepository(restored).checkIns.first().single())
                repo.delete("memorize", today, true)
                assertEquals(earned, repo.checkIns.first().single())
            } finally { db.close(); restored.close() }
        }
    }

    @Test fun reviewAloneQualifiesButStudyAloneOrNoTasksDoNot() = runBlocking {
        val noStudy = database()
        try {
            val today = LocalDate.now().toString(); seed(noStudy, today, study = false, review = true)
            val repo = WordRepository(noStudy)
            repo.markRemembered(today, TaskBucket.RECENT, noStudy.wordDao().dailyTasks(today, "recent").single())
            assertEquals(today, repo.checkIns.first().single().studyDate)
        } finally { noStudy.close() }
        for ((study, review) in listOf(true to false, false to false)) {
            val db = database()
            try {
                val today = LocalDate.now().toString(); seed(db, today, study, review)
                val repo = WordRepository(db)
                repo.completeMemorization(today)
                assertTrue(repo.checkIns.first().isEmpty())
            } finally { db.close() }
        }
        val db = database()
        try {
            val yesterday = LocalDate.now().minusDays(1).toString(); seed(db, yesterday)
            val repo = WordRepository(db)
            repo.completeMemorization(yesterday)
            repo.markRemembered(yesterday, TaskBucket.RECENT, db.wordDao().dailyTasks(yesterday, "recent").single())
            assertTrue(repo.checkIns.first().isEmpty())
        } finally { db.close() }
    }

    @Test fun versionFourBackupUpgradesWithoutInventingHistoricalCheckIns() = runBlocking {
        val db = database(); val restored = database()
        try {
            seed(db, LocalDate.now().toString())
            val envelope = JSONObject(WordbookBackup(db).export())
            val payload = JSONObject(envelope.getString("payload")).put("schema", 4)
            payload.getJSONObject("tables").remove("check_ins")
            val text = payload.toString()
            envelope.put("payload", text).put("sha256", MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) })
            WordbookBackup(restored).restore(envelope.toString())
            assertEquals(2, restored.wordDao().observeWordbook().first().size)
            assertTrue(restored.wordDao().observeCheckIns().first().isEmpty())
        } finally { db.close(); restored.close() }
    }

    @Test fun versionFiveBackupAddsPersistedReviewOrderOnRestore() = runBlocking {
        val source = database(); val restored = database()
        try {
            val today = LocalDate.now().toString(); seed(source, today)
            val dao = source.wordDao()
            dao.cacheWord(CachedWord("zebra", "", "zebra", "", ""))
            dao.cacheWord(CachedWord("apple", "", "apple", "", ""))
            dao.insertDailyTasks(listOf(
                DailyTaskEntity(today, "recent", "zebra", today, reviewOrder = 0),
                DailyTaskEntity(today, "recent", "apple", today, reviewOrder = 1)
            ))
            val envelope = JSONObject(WordbookBackup(source).export())
            val payload = JSONObject(envelope.getString("payload")).put("schema", 5)
            val tasks = payload.getJSONObject("tables").getJSONArray("daily_tasks")
            for (i in 0 until tasks.length()) tasks.getJSONObject(i).remove("reviewOrder")
            val text = payload.toString()
            envelope.put("payload", text).put("sha256", MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) })
            WordbookBackup(restored).restore(envelope.toString())
            val reviewRows = restored.wordDao().dailyTasks(today, "recent")
            assertEquals(3, reviewRows.size)
            assertEquals(listOf(1, 2, 3), reviewRows.map { it.reviewOrder })
            assertEquals(listOf("recent", "zebra", "apple"), reviewRows.map { it.word })
        } finally { source.close(); restored.close() }
    }

    @Test fun databaseSixUpgradesWithoutLosingDailyTasks() = runBlocking {
        val context = RuntimeEnvironment.getApplication(); val name = "checkin-upgrade.db"
        context.deleteDatabase(name)
        val original = Room.databaseBuilder(context, WordDatabase::class.java, name).allowMainThreadQueries().build()
        val today = LocalDate.now().toString(); seed(original, today)
        original.close()
        context.openOrCreateDatabase(name, 0, null).use { sql -> sql.execSQL("DROP TABLE check_ins")
            sql.execSQL("CREATE TABLE daily_tasks_legacy (studyDate TEXT NOT NULL, bucket TEXT NOT NULL, word TEXT NOT NULL, sourceDate TEXT NOT NULL, known INTEGER NOT NULL, lastMissedRound INTEGER NOT NULL, PRIMARY KEY(studyDate,bucket,word,sourceDate))")
            sql.execSQL("INSERT INTO daily_tasks_legacy SELECT studyDate,bucket,word,sourceDate,known,lastMissedRound FROM daily_tasks")
            sql.execSQL("DROP TABLE daily_tasks"); sql.execSQL("ALTER TABLE daily_tasks_legacy RENAME TO daily_tasks"); sql.version = 6 }
        val upgraded = Room.databaseBuilder(context, WordDatabase::class.java, name).addMigrations(WordDatabase.MIGRATION_6_7, WordDatabase.MIGRATION_7_8).allowMainThreadQueries().build()
        try {
            val repo = WordRepository(upgraded)
            assertEquals(1, upgraded.wordDao().memorizeTasks(today).size)
            repo.completeMemorization(today)
            repo.markRemembered(today, TaskBucket.RECENT, upgraded.wordDao().dailyTasks(today, "recent").single())
            assertEquals(today, repo.checkIns.first().single().studyDate)
        } finally { upgraded.close(); context.deleteDatabase(name) }
    }

    @Test fun openingTodayPlanBackfillsWorkCompletedBeforeCheckInRuleUpgrade() = runBlocking {
        for (withMemorization in listOf(false, true)) {
            val db = database()
            try {
                val today = LocalDate.now().toString()
                seed(db, today, study = withMemorization, review = true)
                val dao = db.wordDao()
                // Simulate the prior app version: work was completed, but no check-in was written.
                if (withMemorization) dao.completeMemorization(today)
                dao.markTaskKnown(today, "recent", "recent", today)
                assertTrue(dao.observeCheckIns().first().isEmpty())
                val repo = WordRepository(db)
                assertEquals(today, repo.todayPlan().studyDate)
                assertEquals(today, repo.checkIns.first().single().studyDate)
                repo.todayPlan()
                assertEquals(1, repo.checkIns.first().size)
            } finally { db.close() }
        }
    }

    @Test fun reviewRowsFollowStoredShuffleOrderInsteadOfAlphabeticalOrder() = runBlocking {
        val db = database()
        try {
            val dao = db.wordDao(); val date = LocalDate.now().toString(); dao.insertDailyPlan(DailyPlanEntity(date))
            for ((word, order) in listOf("zebra" to 0, "apple" to 1, "middle" to 2)) {
                dao.cacheWord(CachedWord(word, "", word, "", ""))
                dao.addWordDay(WordDay(word, date, order.toLong()))
                dao.insertDailyTasks(listOf(DailyTaskEntity(date, "recent", word, date, reviewOrder = order)))
            }
            assertEquals(listOf("zebra", "apple", "middle"), dao.dailyTasks(date, "recent").map { it.word })
            assertEquals(listOf("zebra", "apple", "middle"), dao.dailyTasks(date, "recent").map { it.word })
        } finally { db.close() }
    }

    @Test fun consecutiveDaysCrossMonthsAndAllowTodayToRemainPending() {
        val today = LocalDate.of(2027, 1, 1)
        val days = setOf(today.minusDays(1), today.minusDays(2), today.minusDays(4))
        assertEquals(2, checkInStreak(days, today))
        assertEquals(3, checkInStreak(days + today, today))
        assertEquals(0, checkInStreak(days, today.plusDays(1)))
    }
}
