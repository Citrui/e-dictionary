package com.dayword.app

import android.app.Application
import com.dayword.app.dictionary.DictionaryLibrary
import com.dayword.app.dictionary.LocalDefinition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dayword.app.data.CachedWord
import com.dayword.app.data.NetworkLanguage
import com.dayword.app.data.NetworkResult
import com.dayword.app.data.OnlineDictionary
import com.dayword.app.data.Grade
import com.dayword.app.data.WordDatabase
import com.dayword.app.data.WordRepository
import com.dayword.app.data.WordbookRow
import com.dayword.app.data.DailyTaskRow
import com.dayword.app.data.TaskBucket
import com.dayword.app.data.TodayPlan
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

data class SearchState(
    val result: CachedWord? = null,
    val network: Map<NetworkLanguage, NetworkResult> = emptyMap(),
    val loading: Boolean = false,
    val error: String? = null,
    val query: String = "",
    val localResults: List<LocalDefinition> = emptyList(),
    val localLoading: Boolean = false,
    val localError: String? = null
)

class WordViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = WordRepository(WordDatabase.get(application))

    val wordbook: StateFlow<List<WordbookRow>> = repository.wordbook.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList()
    )
    val reviewCount = repository.reviewCount.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), 0
    )

    val checkIns = repository.checkIns.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList()
    )

    private val _todayPlan = MutableStateFlow<TodayPlan?>(null)
    val todayPlan: StateFlow<TodayPlan?> = _todayPlan.asStateFlow()

    private val _search = MutableStateFlow(SearchState())
    val search: StateFlow<SearchState> = _search.asStateFlow()
    private val _saveMessage = MutableStateFlow<String?>(null)
    val saveMessage: StateFlow<String?> = _saveMessage.asStateFlow()
    private val library = DictionaryLibrary(application)
    private val _suggestions = MutableStateFlow<List<String>>(emptyList())
    val suggestions = _suggestions.asStateFlow()
    private var suggestionJob: Job? = null
    private var searchJob: Job? = null

    init { refreshTodayPlan() }

    fun refreshTodayPlan() {
        viewModelScope.launch {
            _todayPlan.value = withContext(Dispatchers.IO) { repository.todayPlan() }
        }
    }

    fun suggest(prefix: String) {
        suggestionJob?.cancel()
        _suggestions.value = emptyList()
        if (prefix.isBlank()) return
        suggestionJob = viewModelScope.launch {
            delay(150)
            try {
                val items = withContext(Dispatchers.IO) {
                    (library.suggest(prefix) + repository.suggest(prefix)).distinctBy { it.lowercase() }.take(12)
                }
                _suggestions.value = items
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { _suggestions.value = emptyList() }
        }
    }

    fun search(query: String) {
        searchJob?.cancel()
        suggestionJob?.cancel()
        _suggestions.value = emptyList()
        _saveMessage.value = null
        val term = query.trim()
        if (term.isEmpty() || term.length > 128) {
            _search.value = SearchState(error = "请输入 1–128 个字符的单词或短语")
            return
        }
        _search.value = SearchState(query = term, loading = true, localLoading = true)
        searchJob = viewModelScope.launch {
            coroutineScope {
                launch {
                    try {
                        val local = withContext(Dispatchers.IO) { library.lookup(term) }
                        _search.update { it.copy(localResults = local, localLoading = false) }
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { _search.update { it.copy(localLoading = false, localError = e.message ?: "本地词典读取失败") } }
                }
                launch {
                    OnlineDictionary(repository).load(term) { language, result ->
                        _search.update {
                            val network = it.network + (language to result)
                            it.copy(network = network,
                                result = network[NetworkLanguage.CHINESE]?.entry ?: network[NetworkLanguage.ENGLISH]?.entry,
                                loading = NetworkLanguage.entries.any { key -> network[key]?.loading != false })
                        }
                    }
                }
            }
        }
    }

    fun addWord(word: CachedWord) {
        val currentSearch = _search.value.takeIf { it.query.equals(word.word, true) }
        val existingDefinitions = currentSearch?.localResults.orEmpty()
        viewModelScope.launch {
            try {
                val date = withContext(Dispatchers.IO) {
                    val definitions = if (currentSearch?.localLoading == true) library.lookup(word.word) else existingDefinitions
                    val sources = definitions.map { com.dayword.app.data.SavedSource(word.word, it.dictionaryId, it.dictionaryName, it.html, it.text, "", "") }
                    val styles = definitions.map { com.dayword.app.data.SavedStyle(it.dictionaryId, library.snapshotCss(it.dictionaryId)) }
                    repository.save(word, sources, styles)
                }
                _saveMessage.value = "${word.word} 已加入 $date 的单词本"
                refreshTodayPlan()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { _saveMessage.value = "保存失败，请重试" }
        }
    }

    private val _bookMessage = MutableStateFlow<String?>(null)
    val bookMessage = _bookMessage.asStateFlow()
    private val _deleting = MutableStateFlow(false)
    val deleting = _deleting.asStateFlow()

    fun deleteWord(row: WordbookRow, allDates: Boolean) {
        if (_deleting.value) return
        _deleting.value = true
        viewModelScope.launch {
            try {
                val count = withContext(Dispatchers.IO) { repository.delete(row.word, row.dateKey, allDates) }
                _bookMessage.value = if (count > 0) "已删除 ${row.word} 的 $count 条收藏记录" else "这条记录已不存在"
                refreshTodayPlan()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { _bookMessage.value = "删除失败，原记录已保留，请重试" }
            finally { _deleting.value = false }
        }
    }

    fun clearBookMessage() { _bookMessage.value = null }

    private val _completingMemorization = MutableStateFlow(false)
    val completingMemorization = _completingMemorization.asStateFlow()
    private val _memorizationMessage = MutableStateFlow<String?>(null)
    val memorizationMessage = _memorizationMessage.asStateFlow()

    fun completeMemorization(studyDate: String) {
        if (_completingMemorization.value) return
        _completingMemorization.value = true
        _memorizationMessage.value = null
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { repository.completeMemorization(studyDate) }
                _todayPlan.value = withContext(Dispatchers.IO) { repository.todayPlan() }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { _memorizationMessage.value = "保存失败，请重试" }
            finally { _completingMemorization.value = false }
        }
    }

    fun markRemembered(bucket: TaskBucket, task: DailyTaskRow) {
        val studyDate = _todayPlan.value?.studyDate ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repository.markRemembered(studyDate, bucket, task) }
            refreshTodayPlan()
        }
    }

    fun markMissed(bucket: TaskBucket, task: DailyTaskRow, round: Int) {
        val studyDate = _todayPlan.value?.studyDate ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repository.markMissed(studyDate, bucket, task, round) }
            refreshTodayPlan()
        }
    }

    fun advanceRound(bucket: TaskBucket) {
        val studyDate = _todayPlan.value?.studyDate ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repository.advanceRound(studyDate, bucket) }
            refreshTodayPlan()
        }
    }

    fun clearSaveMessage() { _saveMessage.value = null }
}
