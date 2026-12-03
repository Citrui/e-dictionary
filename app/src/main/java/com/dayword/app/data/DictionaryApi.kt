package com.dayword.app.data

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Path

data class DictionaryEntry(
    val word: String = "",
    val phonetic: String? = null,
    val phonetics: List<Phonetic>? = null,
    val meanings: List<Meaning>? = null
) {
    fun pronunciation(): String = phonetic.orEmpty().ifBlank {
        phonetics.orEmpty().firstOrNull { !it.text.isNullOrBlank() }?.text.orEmpty()
    }

    fun audioUrl(): String = phonetics.orEmpty().firstOrNull { !it.audio.isNullOrBlank() }?.audio.orEmpty()

    fun definitions(): List<String> = meanings.orEmpty().flatMap { meaning ->
        meaning.definitions.orEmpty().mapNotNull { definition ->
            definition.definition?.takeIf(String::isNotBlank)?.let {
                if (meaning.partOfSpeech.isNullOrBlank()) it else "${meaning.partOfSpeech}: $it"
            }
        }
    }.distinct().take(5)

    fun examples(): List<String> = meanings.orEmpty().flatMap { meaning ->
        meaning.definitions.orEmpty().mapNotNull { it.example?.takeIf(String::isNotBlank) }
    }.distinct().take(3)
}

data class Phonetic(val text: String? = null, val audio: String? = null)
data class Meaning(val partOfSpeech: String? = null, val definitions: List<Definition>? = null)
data class Definition(val definition: String? = null, val example: String? = null)

interface DictionaryService {
    @GET("api/v2/entries/en/{word}")
    suspend fun lookup(@Path("word") word: String): List<DictionaryEntry>
}

object DictionaryClient {
    val service: DictionaryService by lazy {
        Retrofit.Builder()
            .baseUrl("https://api.dictionaryapi.dev/")
            .client(OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).callTimeout(15, TimeUnit.SECONDS).build())
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(DictionaryService::class.java)
    }
}
