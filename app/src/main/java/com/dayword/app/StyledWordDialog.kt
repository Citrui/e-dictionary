package com.dayword.app

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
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
    var results by remember(query) { mutableStateOf<List<LocalDefinition>>(emptyList()) }
    var network by remember(query) { mutableStateOf<Map<NetworkLanguage, NetworkResult>>(emptyMap()) }
    var selected by remember(query) { mutableStateOf<String?>(null) }
    var requestNetwork by remember(query) { mutableStateOf(0) }
    var loading by remember(query) { mutableStateOf(true) }
    var networkMessage by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(query) {
        loading = true; networkMessage = null
        try {
            val pair = withContext(Dispatchers.IO) {
                val key = query.trim().lowercase(java.util.Locale.ROOT)
                val dao = database.wordDao()
                val saved = dao.savedSources(key)
                val stored = saved.filter { source -> NetworkLanguage.entries.none { it.sourceId == source.sourceId } }.map {
                    LocalDefinition(it.sourceId, it.sourceName, query, it.html, it.meaning, dao.savedStyle(it.sourceId)?.css.orEmpty())
                }
                val live = runCatching { library.lookup(query) }.getOrDefault(emptyList()).filter { item -> stored.none { it.dictionaryId == item.dictionaryId } }
                val cachedNetwork = NetworkLanguage.entries.associateWith { language ->
                    NetworkResult(entry = repository.cached(key, language), fromCache = true)
                }
                // Upgrade old bookmarks without changing their original collection dates.
                database.withTransaction {
                    if (dao.isSaved(key)) {
                        dao.saveStyles(live.map { SavedStyle(it.dictionaryId, library.snapshotCss(it.dictionaryId)) })
                        dao.saveSources(live.map { SavedSource(key, it.dictionaryId, it.dictionaryName, it.html, it.text, "", "") })
                        cachedNetwork.forEach { (language, result) -> result.entry?.let { entry ->
                            dao.saveSources(listOf(SavedSource(key, language.sourceId, language.title, "", entry.meaning, entry.phonetic, entry.example)))
                        } }
                    }
                }
                (stored + live) to cachedNetwork
            }
            results = pair.first; network = pair.second
            if (selected == null) selected = results.firstOrNull()?.dictionaryId ?: "network"

        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { networkMessage = "读取释义失败，请关闭后重试" }
        finally { loading = false }
    }
    // Load only missing languages: old English-only bookmarks can gain Chinese definitions.
    LaunchedEffect(query, requestNetwork, loading) {
        if (!loading && requestNetwork > 0) {
            OnlineDictionary(repository).load(query, onlyMissing = true) { language, result ->
                network = network + (language to result)
            }
        }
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
    val sourceIds = results.map { it.dictionaryId } +
        (if (!loading && legacy != null) listOf("legacy") else emptyList()) + "network"
    val switchSource: (Int) -> Unit = { direction ->
        val index = sourceIds.indexOf(selected)
        val target = index + direction
        if (!loading && index >= 0 && target in sourceIds.indices) {
            selected = sourceIds[target]
            if (selected == "network") requestNetwork += 1
        }
    }
    val currentSwitch by rememberUpdatedState(switchSource)
    val swipeThreshold = with(LocalDensity.current) { 56.dp.toPx() }
    val networkSwipe = Modifier.pointerInput(query, selected, swipeThreshold) {
        var distance = 0f
        detectHorizontalDragGestures(
            onDragStart = { distance = 0f },
            onDragCancel = { distance = 0f },
            onDragEnd = {
                if (kotlin.math.abs(distance) >= swipeThreshold) currentSwitch(if (distance < 0) 1 else -1)
                distance = 0f
            },
            onHorizontalDrag = { change, amount -> change.consume(); distance += amount }
        )
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.86f), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(16.dp)) {
                Text(query, style = MaterialTheme.typography.headlineMedium)
                Text("加入日期：$date", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 6.dp))
                if (query != word) TextButton(onClick = { query = word; results = emptyList(); network = emptyMap() }) { Text("返回 $word") }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    results.forEach { item -> FilterChip(selected == item.dictionaryId, { selected = item.dictionaryId }, label = { Text(item.dictionaryName) }) }
                    if (!loading && legacy != null) FilterChip(selected == "legacy", { selected = "legacy" }, label = { Text("释义") })
                    FilterChip(selected == "network", { selected = "network"; requestNetwork += 1 }, label = { Text("网络释义") })
                }
                LaunchedEffect(loading, legacy) {
                    if (!loading && legacy != null && network.values.none { it.entry != null } && requestNetwork == 0 && selected == "network") selected = "legacy"
                }
                if (!loading && sourceIds.size > 1) Text(
                    "左右滑动切换词典 · ${(sourceIds.indexOf(selected) + 1).coerceAtLeast(1)}/${sourceIds.size}",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                val definition = if (selected == "legacy") legacy else results.firstOrNull { it.dictionaryId == selected }
                if (definition != null) key(definition.dictionaryId, definition.html) {
                    DictionaryHtml(definition, library, { query = it; results = emptyList(); network = emptyMap() }, Modifier.weight(1f).fillMaxWidth(), onSourceSwipe = switchSource)
                } else Column(Modifier.weight(1f).fillMaxWidth().then(networkSwipe).verticalScroll(rememberScrollState())) {
                    if (selected == "network") {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            networkMessage?.let { Text(it) }
                            NetworkLanguage.entries.forEach { language ->
                                NetworkDefinitionCard(language, network[language] ?: NetworkResult(loading = loading))
                            }
                            if (NetworkLanguage.entries.any { network[it]?.entry == null }) {
                                TextButton(onClick = { requestNetwork += 1 }, enabled = !loading && network.values.none { it.loading }) {
                                    Text("获取缺少的释义")
                                }
                            }
                        }
                    } else if (!loading) Text("暂无词典排版，请导入对应词典。")
                }
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("关闭") }
            }
        }
    }
}
