package com.dayword.app.dictionary

import android.net.Uri
import android.content.Context
import androidx.room.Room
import com.dayword.app.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.After
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class DictionaryLibraryTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    @After fun cleanup() { File(context.filesDir, "dictionaries").deleteRecursively() }
    private fun fixture(name: String = "test.mdx"): Uri {
        val file = File(context.cacheDir, name)
        file.writeBytes(javaClass.getResourceAsStream("/test.mdx")!!.readBytes())
        return Uri.fromFile(file)
    }

    @Test fun importOfflineLookupSuggestionsAliasesResourcesAndReopen() {
        val library = DictionaryLibrary(context)
        val css = File(context.cacheDir, "test.css").apply { writeText("b{color:red}") }
        val dictionary = library.importDictionary(listOf(fixture(), Uri.fromFile(css))) {}
        assertEquals(3, dictionary.entries)
        val reopened = DictionaryLibrary(context)
        assertEquals(listOf("apple", "apples", "application"), reopened.suggest("APP"))
        val apple = reopened.lookup("APPLE").single()
        assertEquals("苹果", apple.text)
        assertTrue(reopened.lookup("apples").single().html.contains("苹果"))
        assertTrue(reopened.lookup("missing").isEmpty())
        val html = reopened.displayHtml(apple)
        assertFalse(html.contains("<script"))
        assertTrue(html.contains("test.css"))
        assertTrue(html.contains("body{padding:12px;margin:0;overflow-wrap:anywhere;background:#fff}"))
        assertTrue(html.contains("def,def a:link,def a:visited{color:#000!important}"))
        assertTrue(html.contains("def chn,def chn a:link,def chn a:visited{color:#1171b2!important}"))
        assertTrue(html.contains("x-wr,x-wr a:link,x-wr a:visited,x-g-blk x,x-g-blk x a:link,x-g-blk x a:visited,x-g-blk x chn{color:#000!important}"))
        assertTrue(html.contains("pos,xpos,wfp,boxtag{color:#fff!important;background:#08d!important}"))
        assertTrue(html.contains("pos a:link,pos a:visited,xpos a:link,xpos a:visited,wfp a:link,wfp a:visited,boxtag a:link,boxtag a:visited{color:#fff!important}"))
        assertFalse(html.contains("body,body *{"))
        assertTrue(html.contains("ol[start]>li{list-style:none!important}"))
        assertEquals("b{color:red}", reopened.resource(dictionary.id, "/${dictionary.id}/test.css")!!.readText())
        assertNull(reopened.resource(dictionary.id, "/${dictionary.id}/../../metadata.json"))
        reopened.remove(dictionary.id)
        assertTrue(reopened.installed().isEmpty())
    }

    @Test fun corruptImportDoesNotReplaceExistingDictionary() {
        val library = DictionaryLibrary(context)
        library.importDictionary(listOf(fixture())) {}
        val bad = File(context.cacheDir, "bad.mdx").apply { writeText("broken") }
        assertThrows(Exception::class.java) { library.importDictionary(listOf(Uri.fromFile(bad))) {} }
        assertEquals(1, library.installed().size)
        assertEquals("苹果", library.lookup("apple").single().text)
    }

    @Test fun existingWordbookSurvivesSchemaUpgrade() = runBlocking {
        context.deleteDatabase("dayword.db")
        context.openOrCreateDatabase("dayword.db", 0, null).use { db ->
            db.execSQL("CREATE TABLE dictionary_cache (word TEXT NOT NULL PRIMARY KEY, phonetic TEXT NOT NULL, meaning TEXT NOT NULL, example TEXT NOT NULL, audioUrl TEXT NOT NULL)")
            db.execSQL("CREATE TABLE word_days (word TEXT NOT NULL, dateKey TEXT NOT NULL, addedAt INTEGER NOT NULL, PRIMARY KEY(word,dateKey))")
            db.execSQL("CREATE TABLE review_state (word TEXT NOT NULL PRIMARY KEY, nextReviewAt INTEGER NOT NULL, reviewCount INTEGER NOT NULL, intervalDays INTEGER NOT NULL, lastReviewedAt INTEGER)")
            db.execSQL("CREATE TABLE review_log (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, word TEXT NOT NULL, reviewedAt INTEGER NOT NULL, grade TEXT NOT NULL)")
            db.execSQL("INSERT INTO dictionary_cache VALUES ('apple','','A fruit','example','')")
            db.execSQL("INSERT INTO word_days VALUES ('apple','2026-12-01',1)")
            db.version = 1
        }
        val db = WordDatabase.get(context)
        try {
            assertEquals("A fruit", db.wordDao().cachedWord("apple")!!.meaning)
            assertEquals("A fruit", db.wordDao().cachedNetwork("apple")!!.meaning)
            assertEquals("apple", db.wordDao().wordsForDate("2026-12-01").single().word)
        } finally { db.close(); context.deleteDatabase("dayword.db") }
    }

    @Test fun savesBothSourcesAndRetainsLayoutAfterDictionaryRemoval() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, WordDatabase::class.java).allowMainThreadQueries().build()
        try {
            val library = DictionaryLibrary(context)
            val css = File(context.cacheDir, "test.css").apply { writeText("b{color:red}") }
            val dictionary = library.importDictionary(listOf(fixture(), Uri.fromFile(css))) {}
            val local = library.lookup("apple").single()
            val repository = WordRepository(db)
            val source = SavedSource("apple", local.dictionaryId, local.dictionaryName, local.html, local.text, "", "")
            val style = SavedStyle(dictionary.id, library.snapshotCss(dictionary.id))
            repository.save(CachedWord("apple", "", local.text, "", ""), listOf(source), listOf(style))
            // Simulate the network response arriving after saving the local definition.
            repository.cache(DictionaryEntry(word = "apple", meanings = listOf(Meaning(definitions = listOf(Definition("A fruit"))))))
            assertEquals(2, db.wordDao().savedSources("apple").size)
            library.remove(dictionary.id)
            val restored = db.wordDao().savedSources("apple").first { it.sourceId != "network" }
            val html = library.displayHtml(LocalDefinition(restored.sourceId, restored.sourceName, "apple", restored.html, restored.meaning, db.wordDao().savedStyle(restored.sourceId)!!.css))
            assertTrue(html.contains("b{color:red}"))
            assertTrue(html.contains("苹果"))
            assertEquals("A fruit", db.wordDao().savedSources("apple").first { it.sourceId == "network" }.meaning)
            // A later save with no live local dictionary must not erase the stored layout.
            repository.save(CachedWord("apple", "", "A fruit", "", ""))
            assertEquals(2, db.wordDao().savedSources("apple").size)
        } finally { db.close() }
    }

    @Test fun networkCacheAndSavedLocalDefinitionRemainIndependent() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(context, WordDatabase::class.java).allowMainThreadQueries().build()
        try {
            val repository = WordRepository(database)
            repository.cache(DictionaryEntry(word = "apple", meanings = listOf(Meaning(definitions = listOf(Definition("A fruit"))))))
            repository.save(CachedWord("apple", "", "苹果", "", ""))
            assertEquals("A fruit", repository.cached("apple")!!.meaning)
            assertEquals("苹果", database.wordDao().cachedWord("apple")!!.meaning)
            // Re-saving a cached word must retain the selected explanation and examples.
            repository.save(CachedWord("apple", "", "苹果", "An apple", ""))
            assertEquals("An apple", database.wordDao().cachedWord("apple")!!.example)
        } finally { database.close() }
    }
}
