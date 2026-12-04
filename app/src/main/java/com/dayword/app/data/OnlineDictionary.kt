package com.dayword.app.data

import com.google.gson.JsonObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

// Keep the legacy English source ID so existing bookmarks/backups remain readable.
enum class NetworkLanguage(val sourceId: String, val title: String, val provider: String) {
    CHINESE("network_zh", "中文释义", "有道词典"),
    ENGLISH("network", "英文释义", "Free Dictionary API")
}

data class NetworkResult(
    val entry: CachedWord? = null,
    val loading: Boolean = false,
    val fromCache: Boolean = false,
    val error: String? = null
)

internal interface ChineseDictionaryService {
    // Public website endpoint; not the authenticated Youdao Open API.
    @GET("jsonapi")
    suspend fun lookup(@Query("q") word: String): JsonObject
}

internal object ChineseDictionary {
    private val service by lazy {
        Retrofit.Builder().baseUrl("https://dict.youdao.com/")
            .client(OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).callTimeout(15, TimeUnit.SECONDS).build())
            .addConverterFactory(GsonConverterFactory.create()).build()
            .create(ChineseDictionaryService::class.java)
    }

    suspend fun lookup(word: String): CachedWord? = parse(word, service.lookup(word))

    fun parse(word: String, json: JsonObject): CachedWord? {
        // Only accept dictionary entries; spelling suggestions and web snippets are not definitions.
        val entries = json.getAsJsonObject("ec")?.getAsJsonArray("word") ?: return null
        val definitions = mutableListOf<String>()
        var phonetic = ""
        for (element in entries) {
            val entry = element.asJsonObject
            if (phonetic.isBlank()) phonetic = listOf("usphone", "ukphone", "phone")
                .mapNotNull { entry.get(it)?.takeUnless { value -> value.isJsonNull }?.asString }
                .firstOrNull { it.isNotBlank() }.orEmpty()
            for (trs in entry.getAsJsonArray("trs") ?: continue) {
                for (tr in trs.asJsonObject.getAsJsonArray("tr") ?: continue) {
                    val items = tr.asJsonObject.getAsJsonObject("l")?.get("i") ?: continue
                    val texts = if (items.isJsonArray) items.asJsonArray.toList() else listOf(items)
                    definitions += texts.filter { it.isJsonPrimitive && it.asJsonPrimitive.isString }
                        .map { it.asString.trim() }.filter { it.isNotBlank() }
                }
            }
        }
        if (definitions.isEmpty()) return null
        return CachedWord(word, phonetic, definitions.distinct().joinToString("\n"), "", "")
    }
}

/** Each language publishes cache/results independently; a failed source cannot cancel its sibling. */
class OnlineDictionary(
    private val repository: WordRepository,
    private val remote: suspend (String, NetworkLanguage) -> CachedWord? = { word, language ->
        when (language) {
            NetworkLanguage.CHINESE -> ChineseDictionary.lookup(word)
            NetworkLanguage.ENGLISH -> DictionaryClient.service.lookup(word).firstOrNull()
                ?.takeIf { it.definitions().isNotEmpty() }?.let {
                    CachedWord(word, it.pronunciation(), it.definitions().joinToString("\n"), it.examples().joinToString("\n"), it.audioUrl())
                }
        }
    }
) {
    suspend fun load(word: String, onlyMissing: Boolean = false, onResult: (NetworkLanguage, NetworkResult) -> Unit) = coroutineScope {
        NetworkLanguage.entries.forEach { language ->
            launch {
                var state = NetworkResult(loading = true)
                onResult(language, state)
                try {
                    val cached = repository.cached(word, language)
                    state = state.copy(entry = cached, fromCache = cached != null)
                    if (cached != null && onlyMissing) {
                        onResult(language, state.copy(loading = false))
                    } else {
                        onResult(language, state)
                        val entry = remote(word, language)
                        state = if (entry == null || entry.meaning.isBlank()) state.copy(error = "${language.title}暂未收录")
                        else state.copy(entry = repository.cacheNetwork(entry.copy(word = word), language), fromCache = false)
                        onResult(language, state.copy(loading = false))
                    }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    onResult(language, state.copy(loading = false, error = if (state.entry != null) "联网查询失败，显示已保存释义" else "暂时无法获取${language.title}，请稍后重试"))
                }
            }
        }
    }
}
