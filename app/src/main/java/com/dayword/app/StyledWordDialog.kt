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
import com.dayword.app.dictionary.DictionaryLibrary
import com.dayword.app.dictionary.LocalDefinition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Same offline HTML/CSS renderer as lookup, including for words saved by earlier versions. */
@Composable
internal fun StyledWordDialog(word: String, phonetic: String, meaning: String, example: String, date: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val library = remember { DictionaryLibrary(context) }
    var query by remember(word) { mutableStateOf(word) }
    var results by remember { mutableStateOf<List<LocalDefinition>>(emptyList()) }
    var selected by remember(query) { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(query) {
        loading = true; results = emptyList(); error = null
        try { results = withContext(Dispatchers.IO) { library.lookup(query) } }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { error = "本地词典读取失败" }
        finally { loading = false }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.86f), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(16.dp)) {
                Text(query, style = MaterialTheme.typography.headlineMedium)
                Text("加入日期：$date", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 6.dp))
                if (query != word) TextButton(onClick = { query = word }) { Text("返回 $word") }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    results.forEachIndexed { i, item -> FilterChip(selected == i, { selected = i }, label = { Text(item.dictionaryName) }) }
                    if (query == word) FilterChip(selected == -1 || results.isEmpty(), { selected = -1 }, label = { Text("已保存文字") })
                }
                val definition = results.getOrNull(selected)
                if (definition != null) key(definition.dictionaryId, definition.html) {
                    DictionaryHtml(definition, library, { query = it }, Modifier.weight(1f).fillMaxWidth())
                } else Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                    if (!loading && results.isEmpty()) Text(error ?: "本地词典未命中；导入对应词典后可查看原版排版。", style = MaterialTheme.typography.bodySmall)
                    if (query == word) {
                        if (phonetic.isNotBlank()) Text(phonetic)
                        Text(meaning, lineHeight = 25.sp, modifier = Modifier.padding(top = 12.dp))
                        if (example.isNotBlank()) { Text("例句", modifier = Modifier.padding(top = 16.dp)); Text(example, lineHeight = 25.sp) }
                    }
                }
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("关闭") }
            }
        }
    }
}
