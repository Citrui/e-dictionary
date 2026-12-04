package com.dayword.app.backup

import androidx.room.Room
import com.dayword.app.data.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class WordbookBackupTest {
    private fun database() = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), WordDatabase::class.java).allowMainThreadQueries().build()

    @Test fun portableSnapshotRetainsDatesFullMeaningsAndEveryReviewTable() = runBlocking {
        val source = database(); val target = database()
        try {
            val dao = source.wordDao()
            val longMeaning = "牛津例句：完整释义，不截断。\n".repeat(10000) + "END-OF-DEFINITION"
            dao.cacheWord(CachedWord("aback", "əˈbæk", longMeaning, "taken aback", ""))
            dao.addWordDay(WordDay("aback", "2026-12-01", 100))
            dao.addWordDay(WordDay("aback", "2026-12-03", 200))
            dao.initializeReview(ReviewState("aback", 1000, 4, 5, 900))
            dao.addReviewLog(ReviewLog(word = "aback", reviewedAt = 900, grade = "MISSED"))
            dao.insertDailyPlan(DailyPlanEntity("2026-12-04", 3, 2, "2026-11-01", "2026-11-05"))
            dao.insertDailyTasks(listOf(DailyTaskEntity("2026-12-04", "recent", "aback", "2026-12-01", false, 2)))
            dao.saveArchiveCursor(ArchiveCursorEntity(nextDate = "2026-11-06"))
            dao.saveSources(listOf(
                SavedSource("aback", "dictionary", "牛津", "<b>完整排版</b>", longMeaning, "", ""),
                SavedSource("aback", "network", "网络释义", "", "surprised", "əˈbæk", "taken aback")
            ))
            dao.saveStyles(listOf(SavedStyle("dictionary", "b{color:blue}")))
            val serialized = WordbookBackup(source).export()
            WordbookBackup(target).restore(serialized)
            val before = WordbookBackup.decode(serialized).getJSONObject("tables")
            val after = WordbookBackup.decode(WordbookBackup(target).export()).getJSONObject("tables")
            WordbookBackup.TABLES.forEach { assertEquals(it, before.getJSONArray(it).toString(), after.getJSONArray(it).toString()) }
            assertEquals(longMeaning, target.wordDao().cachedWord("aback")!!.meaning)
            assertEquals("2026-11-06", target.wordDao().archiveCursor()!!.nextDate)
            assertEquals(3, target.wordDao().dailyPlan("2026-12-04")!!.recentRound)
        } finally { source.close(); target.close() }
    }

    @Test fun oldVersionBackupStillRestoresWithoutNewSourceTables() = runBlocking {
        val source = database(); val target = database()
        try {
            source.wordDao().cacheWord(CachedWord("old", "", "preserved", "", ""))
            source.wordDao().addWordDay(WordDay("old", "2026-12-01", 1))
            val envelope = JSONObject(WordbookBackup(source).export())
            val payload = JSONObject(envelope.getString("payload")).put("schema", 3)
            payload.getJSONObject("tables").remove("saved_sources")
            payload.getJSONObject("tables").remove("saved_styles")
            payload.getJSONObject("tables").remove("check_ins")
            val text = payload.toString()
            envelope.put("payload", text).put("sha256", MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) })
            WordbookBackup(target).restore(envelope.toString())
            assertEquals("preserved", target.wordDao().cachedWord("old")!!.meaning)
            assertEquals("old", target.wordDao().wordsForDate("2026-12-01").single().word)
            assertTrue(target.wordDao().savedSources("old").isEmpty())
        } finally { source.close(); target.close() }
    }

    @Test fun corruptedOrUnsupportedBackupLeavesCurrentDataIntact() = runBlocking {
        val db = database()
        try {
            db.wordDao().cacheWord(CachedWord("keep", "", "do not lose", "", ""))
            val codec = WordbookBackup(db)
            val snapshot = codec.export()
            for (text in listOf(snapshot.take(100), snapshot.replace("do not lose", "corrupted"), JSONObject(snapshot).put("version", 99).toString())) {
                var failed = false
                try { codec.restore(text) } catch (_: Exception) { failed = true }
                assertTrue(failed)
                assertEquals("do not lose", db.wordDao().cachedWord("keep")!!.meaning)
            }
        } finally { db.close() }
    }

    @Test fun invalidRowsRollbackEarlierTableReplacement() = runBlocking {
        val db = database()
        try {
            db.wordDao().cacheWord(CachedWord("keep", "", "original", "", ""))
            val codec = WordbookBackup(db)
            val envelope = JSONObject(codec.export())
            val payload = JSONObject(envelope.getString("payload"))
            val tables = payload.getJSONObject("tables")
            tables.getJSONArray("dictionary_cache").getJSONObject(0).put("meaning", "would replace")
            tables.getJSONArray("word_days").put(JSONObject().put("word", "keep"))
            val text = payload.toString()
            envelope.put("payload", text).put("sha256", MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) })
            var failed = false
            try { codec.restore(envelope.toString()) } catch (_: Exception) { failed = true }
            assertTrue(failed)
            assertEquals("original", db.wordDao().cachedWord("keep")!!.meaning)
        } finally { db.close() }
    }
}
