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
