package com.dayword.app.data

import androidx.room.Room
import com.dayword.app.backup.WordbookBackup
import com.google.gson.JsonParser
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class OnlineDictionaryTest {
    private val zh = NetworkLanguage.CHINESE
    private val en = NetworkLanguage.ENGLISH
    private fun database() = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), WordDatabase::class.java).allowMainThreadQueries().build()
    private fun word(text: String) = CachedWord("apple", "/apple/", text, "", "")

    @Test fun parsesDictionaryMeaningsWithoutTreatingSuggestionsAsDefinitions() {
        val json = JsonParser.parseString("""{"ec":{"word":[{"usphone":"æpl","trs":[{"tr":[{"l":{"i":["n. 苹果","苹果树"]}}]},{"tr":[{"l":{"i":"苹果公司"}}]}]}]}}""").asJsonObject
        val entry = ChineseDictionary.parse("apple", json)!!
        assertEquals("n. 苹果\n苹果树\n苹果公司", entry.meaning)
        assertEquals("æpl", entry.phonetic)
        assertNull(ChineseDictionary.parse("missing", JsonParser.parseString("""{"suggest":{"entries":[{"explain":"另一个单词"}]}}""").asJsonObject))
        assertNull(ChineseDictionary.parse("empty", JsonParser.parseString("""{"ec":{"word":[]}}""").asJsonObject))
    }

    @Test fun eachLanguageCanSucceedWhenTheOtherFailsAndFailedRefreshRetainsCache() = runBlocking {
        val db = database()
        try {
            val repository = WordRepository(db)
            for (failed in NetworkLanguage.entries) {
                val results = mutableMapOf<NetworkLanguage, NetworkResult>()
                OnlineDictionary(repository) { _, language ->
                    if (language == failed) throw IOException("offline")
                    word(if (language == zh) "苹果" else "A fruit")
                }.load("apple") { language, result -> results[language] = result }
                assertNotNull(results.getValue(failed).error)
                assertNotNull(results.getValue(NetworkLanguage.entries.first { it != failed }).entry)
                assertTrue(results.values.none { it.loading })
            }
            val offline = mutableMapOf<NetworkLanguage, NetworkResult>()
            OnlineDictionary(repository) { _, _ -> throw IOException("offline") }
                .load("apple") { language, result -> offline[language] = result }
            assertEquals("苹果", offline.getValue(zh).entry!!.meaning)
            assertEquals("A fruit", offline.getValue(en).entry!!.meaning)
            assertTrue(offline.values.all { it.fromCache && it.error != null })
        } finally { db.close() }
    }

    @Test fun savesBothLanguagesBeforeOrAfterBookmarkAndRestoresThemOffline() = runBlocking {
        val db = database(); val restored = database()
        try {
            val repository = WordRepository(db)
            repository.cacheNetwork(word("A fruit"), en)
            val date = repository.save(word("本地苹果"), listOf(SavedSource("apple", "local", "词典", "<b>苹果</b>", "苹果", "", "")))
            // The Chinese request completes after saving; its snapshot must join the same bookmark.
            repository.cacheNetwork(word("苹果"), zh)
            assertEquals(setOf("local", "network", "network_zh"), db.wordDao().savedSources("apple").map { it.sourceId }.toSet())
            assertEquals("本地苹果", db.wordDao().cachedWord("apple")!!.meaning)
            WordbookBackup(restored).restore(WordbookBackup(db).export())
            val restoredRepo = WordRepository(restored)
            val results = mutableMapOf<NetworkLanguage, NetworkResult>()
            OnlineDictionary(restoredRepo) { _, _ -> error("Saved languages should not request network") }
                .load("apple", onlyMissing = true) { language, result -> results[language] = result }
            assertEquals("苹果", results.getValue(zh).entry!!.meaning)
            assertEquals("A fruit", results.getValue(en).entry!!.meaning)
            assertTrue(results.values.all { it.error == null && !it.loading })
            assertEquals(date, restored.wordDao().observeWordbook().first().single().dateKey)
            repository.delete("apple", date, allDates = true)
            repository.cacheNetwork(word("更新苹果"), zh)
            assertTrue(db.wordDao().savedSources("apple").isEmpty())
            assertFalse(db.wordDao().isSaved("apple"))
            repository.save(word("苹果"))
            assertEquals(2, db.wordDao().savedSources("apple").size)
        } finally { db.close(); restored.close() }
    }

    @Test fun oldEnglishBookmarkFetchesOnlyChineseAndKeepsItsDate() = runBlocking {
        val db = database()
        try {
            val repo = WordRepository(db)
            repo.save(word("A fruit"))
            db.wordDao().saveSources(listOf(SavedSource("apple", "network", "网络释义", "", "A fruit", "", "")))
            val originalDate = db.wordDao().observeWordbook().first().single().dateKey
            val calls = mutableListOf<NetworkLanguage>()
            OnlineDictionary(repo) { _, language -> calls += language; word("苹果") }
                .load("apple", onlyMissing = true) { _, _ -> }
            assertEquals(listOf(zh), calls)
            assertEquals("A fruit", repo.cached("apple", en)!!.meaning)
            assertEquals("苹果", repo.cached("apple", zh)!!.meaning)
            assertEquals(originalDate, db.wordDao().observeWordbook().first().single().dateKey)
        } finally { db.close() }
    }

    @Test fun cancelledQueryDoesNotPublishLateResultsOrReplaceNewerWord() = runBlocking {
        val db = database()
        try {
            val repo = WordRepository(db)
            val started = CompletableDeferred<Unit>()
            val events = mutableListOf<NetworkResult>()
            val lookup = OnlineDictionary(repo) { _, _ -> started.complete(Unit); awaitCancellation() }
            val job = launch { lookup.load("old") { _, result -> events += result } }
            started.await(); job.cancelAndJoin()
            assertTrue(events.none { it.entry != null || it.error != null })
            assertNull(repo.cached("old", en)); assertNull(repo.cached("old", zh))
            OnlineDictionary(repo) { query, _ -> word("new definition").copy(word = query) }
                .load("new") { _, _ -> }
            assertEquals("new", repo.cached("new", zh)!!.word)
        } finally { db.close() }
    }

    @Test fun migratesVersionFiveToCurrentWithoutLosingBookmarksOrTasks() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val name = "bilingual-migration.db"
        context.deleteDatabase(name)
        val original = Room.databaseBuilder(context, WordDatabase::class.java, name).allowMainThreadQueries().build()
        val repo = WordRepository(original)
        repo.cacheNetwork(word("A fruit"), en)
        val date = repo.save(word("A fruit"))
        original.close()
        context.openOrCreateDatabase(name, 0, null).use { sql ->
            sql.execSQL("DROP TABLE chinese_network_cache")
            sql.execSQL("DROP TABLE check_ins")
            sql.execSQL("CREATE TABLE daily_tasks_legacy (studyDate TEXT NOT NULL, bucket TEXT NOT NULL, word TEXT NOT NULL, sourceDate TEXT NOT NULL, known INTEGER NOT NULL, lastMissedRound INTEGER NOT NULL, PRIMARY KEY(studyDate,bucket,word,sourceDate))")
            sql.execSQL("INSERT INTO daily_tasks_legacy SELECT studyDate,bucket,word,sourceDate,known,lastMissedRound FROM daily_tasks")
            sql.execSQL("DROP TABLE daily_tasks"); sql.execSQL("ALTER TABLE daily_tasks_legacy RENAME TO daily_tasks")
            sql.version = 5
        }
        val upgraded = Room.databaseBuilder(context, WordDatabase::class.java, name)
            .addMigrations(WordDatabase.MIGRATION_5_6, WordDatabase.MIGRATION_6_7, WordDatabase.MIGRATION_7_8).allowMainThreadQueries().build()
        try {
            val migrated = WordRepository(upgraded)
            assertEquals("A fruit", migrated.cached("apple", en)!!.meaning)
            assertEquals(date, upgraded.wordDao().observeWordbook().first().single().dateKey)
            migrated.cacheNetwork(word("苹果"), zh)
            assertEquals("苹果", migrated.cached("apple", zh)!!.meaning)
        } finally { upgraded.close(); context.deleteDatabase(name) }
    }
}
