package com.dayword.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dayword.app.data.CachedWord
import com.dayword.app.data.DictionaryClient
import com.dayword.app.data.DictionaryEntry
import com.dayword.app.data.Grade
import com.dayword.app.data.WordDatabase
import com.dayword.app.data.WordRepository
import com.dayword.app.data.WordbookRow
import com.dayword.app.data.DueWordRow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import retrofit2.HttpException

data class SearchState(
    val result: CachedWord? = null,
    val loading: Boolean = false,
    val error: String? = null
)

class WordViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = WordRepository(WordDatabase.get(application).wordDao())

    val wordbook: StateFlow<List<WordbookRow>> = repository.wordbook.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList()
    )
    val dueWords: StateFlow<List<DueWordRow>> = repository.dueWords.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList()
    )
    val reviewCount = repository.reviewCount.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), 0
    )

    private val _search = MutableStateFlow(SearchState())
    val search: StateFlow<SearchState> = _search.asStateFlow()
    private val _saveMessage = MutableStateFlow<String?>(null)
    val saveMessage: StateFlow<String?> = _saveMessage.asStateFlow()
    private var currentEntry: DictionaryEntry? = null
    private var searchJob: Job? = null

    fun search(query: String) {
        val term = query.trim()
        if (term.isEmpty()) {
            _search.value = SearchState(error = "请输入要查的英文单词")
            return
        }
        if (!term.matches(Regex("[\\p{L}][\\p{L}'-]*"))) {
            _search.value = SearchState(error = "请输入一个英文单词")
            return
        }

        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _search.value = SearchState(loading = true)
            currentEntry = null
            try {
                val local = withContext(Dispatchers.IO) { repository.cached(term) }
                if (local != null) {
                    _search.value = SearchState(result = local)
                    return@launch
                }
                val entry = withContext(Dispatchers.IO) {
                    DictionaryClient.service.lookup(term).firstOrNull()
                }
                if (entry == null || entry.definitions().isEmpty()) {
                    _search.value = SearchState(error = "没有找到这个单词的释义")
                } else {
                    currentEntry = entry
                    val cached = withContext(Dispatchers.IO) { repository.cache(entry) }
                    _search.value = SearchState(result = cached)
                }
            } catch (error: HttpException) {
                _search.value = SearchState(
                    error = if (error.code() == 404) "没有找到这个单词" else "词典服务暂时不可用"
                )
            } catch (_: Exception) {
                _search.value = SearchState(error = "查询失败，请检查网络后重试")
            }
        }
    }

    fun addCurrentWord() {
        val result = _search.value.result ?: return
        viewModelScope.launch {
            val entry = currentEntry ?: DictionaryEntry(
                word = result.word,
                phonetic = result.phonetic,
                meanings = result.meaning.lines().map { line ->
                    com.dayword.app.data.Meaning(definitions = listOf(com.dayword.app.data.Definition(line)))
                }
            )
            val date = withContext(Dispatchers.IO) { repository.save(entry) }
            _saveMessage.value = "已加入 $date 的单词本"
        }
    }

    fun markReviewed(word: String, grade: Grade) {
        viewModelScope.launch { withContext(Dispatchers.IO) { repository.grade(word, grade) } }
    }

    fun clearSaveMessage() { _saveMessage.value = null }
}
