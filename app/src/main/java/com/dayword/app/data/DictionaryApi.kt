package com.dayword.app.data

import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Path

data class DictionaryEntry(
    val word: String = "",
    val phonetic: String = "",
    val phonetics: List<Phonetic> = emptyList(),
    val meanings: List<Meaning> = emptyList()
) {
    fun pronunciation(): String = phonetic.ifBlank {
        phonetics.firstOrNull { it.text.isNotBlank() }?.text.orEmpty()
    }

    fun audioUrl(): String = phonetics.firstOrNull { it.audio.isNotBlank() }?.audio.orEmpty()

    fun definitions(): List<String> = meanings.flatMap { meaning ->
        meaning.definitions.mapNotNull { definition ->
            definition.definition.takeIf(String::isNotBlank)?.let {
                if (meaning.partOfSpeech.isBlank()) it else "${meaning.partOfSpeech}: $it"
            }
        }
    }.distinct().take(5)

    fun examples(): List<String> = meanings.flatMap { meaning ->
        meaning.definitions.mapNotNull { it.example.takeIf(String::isNotBlank) }
    }.distinct().take(3)
}

data class Phonetic(val text: String = "", val audio: String = "")
data class Meaning(val partOfSpeech: String = "", val definitions: List<Definition> = emptyList())
data class Definition(val definition: String = "", val example: String = "")

interface DictionaryService {
    @GET("api/v2/entries/en/{word}")
    suspend fun lookup(@Path("word") word: String): List<DictionaryEntry>
}

object DictionaryClient {
    val service: DictionaryService by lazy {
        Retrofit.Builder()
            .baseUrl("https://api.dictionaryapi.dev/")
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(DictionaryService::class.java)
    }
}
