package com.dayword.app

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.room.withTransaction
import com.dayword.app.data.*
import com.dayword.app.dictionary.DictionaryLibrary
import com.dayword.app.dictionary.LocalDefinition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup

/** Saved dictionary layout and network definitions are independent, offline sources. */
@Composable
internal fun StyledWordDialog(word: String, phonetic: String, meaning: String, example: String, date: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val library = remember { DictionaryLibrary(context) }
    val database = remember { WordDatabase.get(context) }
    val repository = remember { WordRepository(database) }
    var query by remember(word) { mutableStateOf(word) }
    var results by remember { mutableStateOf<List<LocalDefinition>>(emptyList()) }
    var network by remember { mutableStateOf<CachedWord?>(null) }
    var selected by remember(query) { mutableStateOf<String?>(null) }
    var requestNetwork by remember(query) { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var networkMessage by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(query, requestNetwork) {
        loading = true; networkMessage = null
        try {
            val pair = withContext(Dispatchers.IO) {
                val key = query.trim().lowercase(java.util.Locale.ROOT)
                val dao = database.wordDao()
                val saved = dao.savedSources(key)
                val stored = saved.filter { it.sourceId != "network" }.map {
                    LocalDefinition(it.sourceId, it.sourceName, query, it.html, it.meaning, dao.savedStyle(it.sourceId)?.css.orEmpty())
                }
                val live = runCatching { library.lookup(query) }.getOrDefault(emptyList()).filter { item -> stored.none { it.dictionaryId == item.dictionaryId } }
                val cachedNetwork = saved.firstOrNull { it.sourceId == "network" }?.let {
                    CachedWord(key, it.phonetic, it.meaning, it.example, "")
                } ?: dao.cachedNetwork(key)
                // Upgrade old bookmarks without changing their original collection dates.
                database.withTransaction {
                    if (dao.isSaved(key)) {
                        dao.saveStyles(live.map { SavedStyle(it.dictionaryId, library.snapshotCss(it.dictionaryId)) })
                        dao.saveSources(live.map { SavedSource(key, it.dictionaryId, it.dictionaryName, it.html, it.text, "", "") })
                        if (cachedNetwork != null) dao.saveSources(listOf(SavedSource(key, "network", "网络释义", "", cachedNetwork.meaning, cachedNetwork.phonetic, cachedNetwork.example)))
                    }
                }
                (stored + live) to cachedNetwork
            }
            results = pair.first; network = pair.second
            if (selected == null) selected = results.firstOrNull()?.dictionaryId ?: "network"
            if (requestNetwork && network == null) {
                networkMessage = "正在获取网络释义…"
                try {
                    val entry = DictionaryClient.service.lookup(query).firstOrNull()
                    if (entry == null || entry.definitions().isEmpty()) networkMessage = "网络词典未收录这个词"
                    else {
                        network = withContext(Dispatchers.IO) { repository.cache(entry.copy(word = query)) }
                        networkMessage = "网络释义已保存，可离线查看"
                    }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { networkMessage = "暂无已保存的网络释义，当前网络查询不可用" }
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { networkMessage = "读取释义失败，请关闭后重试" }
        finally { loading = false }
    }
    // Old backups only contained plain text. Present those records as a formatted card until
    // the corresponding dictionary is imported; never discard their only saved explanation.
    val legacy = remember(query, results, meaning) {
        if (query == word && results.isEmpty() && meaning.isNotBlank()) {
            val doc = Jsoup.parse("<html><head></head><body></body></html>")
            doc.body().appendElement("h2").text(word)
            if (phonetic.isNotBlank()) doc.body().appendElement("p").text(phonetic)
            doc.body().appendElement("div").attr("style", "white-space:pre-wrap;line-height:1.7").text(meaning)
            if (example.isNotBlank()) { doc.body().appendElement("h3").text("例句"); doc.body().appendElement("p").text(example) }
            LocalDefinition("00000000-0000-0000-0000-000000000000", "释义", word, doc.outerHtml(), meaning, "")
        } else null
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.86f), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(16.dp)) {
                Text(query, style = MaterialTheme.typography.headlineMedium)
                Text("加入日期：$date", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 6.dp))
                if (query != word) TextButton(onClick = { query = word; results = emptyList(); network = null }) { Text("返回 $word") }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    results.forEach { item -> FilterChip(selected == item.dictionaryId, { selected = item.dictionaryId }, label = { Text(item.dictionaryName) }) }
                    if (!loading && legacy != null) FilterChip(selected == "legacy", { selected = "legacy" }, label = { Text("释义") })
                    FilterChip(selected == "network", { selected = "network"; requestNetwork = true }, label = { Text("网络释义") })
                }
                LaunchedEffect(loading, legacy) {
                    if (!loading && legacy != null && network == null && !requestNetwork && selected == "network") selected = "legacy"
                }
                val definition = if (selected == "legacy") legacy else results.firstOrNull { it.dictionaryId == selected }
                if (definition != null) key(definition.dictionaryId, definition.html) {
                    DictionaryHtml(definition, library, { query = it; results = emptyList(); network = null }, Modifier.weight(1f).fillMaxWidth())
                } else Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                    if (selected == "network") {
                        network?.let { entry ->
                            Text("网络释义 · 已保存", style = MaterialTheme.typography.labelMedium)
                            if (entry.phonetic.isNotBlank()) Text(entry.phonetic, modifier = Modifier.padding(top = 8.dp))
                            Text(entry.meaning, lineHeight = 25.sp, modifier = Modifier.padding(top = 12.dp))
                            if (entry.example.isNotBlank()) { Text("例句", modifier = Modifier.padding(top = 16.dp)); Text(entry.example, lineHeight = 25.sp) }
                        } ?: Text(networkMessage ?: if (loading) "正在读取释义…" else "暂无网络释义，点击“网络释义”联网查询。", style = MaterialTheme.typography.bodyMedium)
                    } else if (!loading) Text("暂无词典排版，请导入对应词典。")
                }
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("关闭") }
            }
        }
    }
}
