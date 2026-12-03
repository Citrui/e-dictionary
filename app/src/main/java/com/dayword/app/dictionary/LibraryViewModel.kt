package com.dayword.app.dictionary

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LibraryState(val dictionaries: List<InstalledDictionary> = emptyList(), val busy: Boolean = false, val message: String? = null)

class LibraryViewModel(app: Application) : AndroidViewModel(app) {
    val library = DictionaryLibrary(app)
    private val _state = MutableStateFlow(LibraryState())
    val state = _state.asStateFlow()
    init { refresh() }
    fun refresh() { viewModelScope.launch { _state.value = _state.value.copy(dictionaries = withContext(Dispatchers.IO) { library.installed() }) } }
    fun importFiles(uris: List<Uri>) = work {
        val added = library.importDictionary(uris) { progress -> _state.value = _state.value.copy(message = progress) }
        "已导入 ${added.name}，${added.entries} 个词头"
    }
    fun addAssets(id: String, uris: List<Uri>) = work { library.addAssets(id, uris); "配套资源已保存" }
    fun remove(id: String) = work { library.remove(id); "已移除词典，单词本收藏仍保留" }
    private fun work(action: () -> String) {
        if (_state.value.busy) return
        _state.value = _state.value.copy(busy = true, message = "正在处理…")
        viewModelScope.launch {
            try {
                val message = withContext(Dispatchers.IO) { action() }
                _state.value = LibraryState(withContext(Dispatchers.IO) { library.installed() }, message = message)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { _state.value = _state.value.copy(busy = false, message = e.message ?: "词典操作失败") }
        }
    }
}
