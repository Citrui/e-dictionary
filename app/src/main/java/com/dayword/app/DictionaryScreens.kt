package com.dayword.app

import android.graphics.BitmapFactory
import android.net.Uri
import android.speech.tts.TextToSpeech
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.dayword.app.data.NetworkLanguage
import com.dayword.app.data.NetworkResult
import com.dayword.app.data.CachedWord
import com.dayword.app.dictionary.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.util.Locale

@Composable
internal fun DictionarySettingsScreen(modifier: Modifier, vm: LibraryViewModel, backupVm: com.dayword.app.backup.BackupViewModel, onRestored: () -> Unit) {
    val state by vm.state.collectAsState()
    var assetTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<InstalledDictionary?>(null) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.importFiles(uris)
    }
    val assets = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val target = assetTarget
        if (target != null && uris.isNotEmpty()) vm.addAssets(target, uris)
    }
    LaunchedEffect(Unit) { vm.refresh() }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { BackupSettings(backupVm, onRestored) }
        item {
            Text("词典管理", style = MaterialTheme.typography.headlineSmall)
            Text("添加 MDX 词典后，即可离线查词和输入联想。", modifier = Modifier.padding(top = 8.dp))
            Text("请选择一本 .mdx，可同时多选 CSS、封面、字体；也可以稍后添加配套文件。", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
            Button(onClick = { importer.launch(arrayOf("*/*")) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) { Text("添加词典") }
            Text("支持 MDX 2.x（Zlib 或未压缩）。暂不支持 MDD、LZO 和需要密码的词典。", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
        }
        if (state.busy) item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()); Text("导入期间请保持 App 打开", style = MaterialTheme.typography.bodySmall) }
        state.message?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.primary) } }
        if (state.dictionaries.isEmpty() && !state.busy) item { Text("尚未导入本地词典。网络查词仍可使用。") }
        items(state.dictionaries, key = { it.id }) { dictionary ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val cover by produceState<android.graphics.Bitmap?>(null, dictionary.cover, dictionary.assets) {
                            value = withContext(Dispatchers.IO) { dictionary.cover?.let { BitmapFactory.decodeFile(it, BitmapFactory.Options().apply { inSampleSize = 4 }) } }
                        }
                        cover?.let { Image(it.asImageBitmap(), null, Modifier.size(54.dp).padding(end = 10.dp)) }
                        Column(Modifier.weight(1f)) {
                            Text(dictionary.name, fontWeight = FontWeight.Bold)
                            Text("${dictionary.entries} 个词头 · ${dictionary.assets} 个配套文件", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Row {
                        TextButton(onClick = { assetTarget = dictionary.id; assets.launch(arrayOf("*/*")) }, enabled = !state.busy) { Text("添加配套文件") }
                        TextButton(onClick = { deleteTarget = dictionary }, enabled = !state.busy) { Text("移除") }
                    }
                }
            }
        }
    }
    deleteTarget?.let { dictionary ->
        AlertDialog(onDismissRequest = { deleteTarget = null }, title = { Text("移除 ${dictionary.name}？") },
            text = { Text("会删除手机里导入的副本和索引；原始文件和已收藏的单词会保留。") },
            confirmButton = { TextButton(onClick = { vm.remove(dictionary.id); deleteTarget = null }) { Text("移除") } },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("取消") } })
    }
}

@Composable
internal fun LookupScreen(
    modifier: Modifier,
    state: SearchState,
    saveMessage: String?,
    onSearch: (String) -> Unit,
    suggestions: List<String>,
    onSuggest: (String) -> Unit,
    library: DictionaryLibrary,
    onAdd: (CachedWord) -> Unit,
    onClearMessage: () -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    val inputFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var selectedId by remember(state.query, state.localResults.map { it.dictionaryId }) { mutableStateOf(state.localResults.firstOrNull()?.dictionaryId) }
    LaunchedEffect(state.query) { if (state.query.isNotBlank()) query = state.query }
    val context = LocalContext.current
    var ttsReady by remember { mutableStateOf(false) }
    val tts = remember { TextToSpeech(context) { ttsReady = it == TextToSpeech.SUCCESS } }
    DisposableEffect(tts) { onDispose { tts.shutdown() } }
    val local = state.localResults.firstOrNull { it.dictionaryId == selectedId }
    val selectedWord = if (local != null) CachedWord(state.query, "", local.text, "", "") else state.result
    BoxWithConstraints(modifier.fillMaxSize()) {
    val controlsHeight = minOf(250.dp, maxHeight * 0.48f)
    Column(Modifier.fillMaxSize()) {
    LazyColumn(if (local != null) Modifier.fillMaxWidth().heightIn(max = controlsHeight) else Modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            OutlinedTextField(query, onValueChange = { query = it; onSuggest(it) }, singleLine = true,
                modifier = Modifier.fillMaxWidth().focusRequester(inputFocus), placeholder = { Text("输入单词或短语") },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (query.isNotEmpty()) IconButton(onClick = {
                            query = ""
                            onSuggest("")
                            inputFocus.requestFocus()
                            keyboard?.show()
                        }) { Icon(Icons.Default.Close, "清空输入") }
                        IconButton(onClick = { onSearch(query) }) { Icon(Icons.Default.Search, "查词") }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch(query) }))
        }
        if (suggestions.isNotEmpty()) item {
            Card(Modifier.fillMaxWidth()) {
                Column {
                    suggestions.forEach { word ->
                        Text(word, modifier = Modifier.fillMaxWidth().clickable { query = word; onSearch(word) }.padding(horizontal = 16.dp, vertical = 9.dp))
                    }
                }
            }
        }
        saveMessage?.let { message -> item { Row(verticalAlignment = Alignment.CenterVertically) {
            Text(message, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
            TextButton(onClick = onClearMessage) { Text("知道了") }
        } } }
        if (state.query.isBlank()) {
            item { Text("先在“设置”添加本地词典。输入时可联想词典和已收藏的单词，断网也能查本地解释。") }
            state.error?.let { item { Text(it) } }
        } else {
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.localResults.forEach { definition ->
                        FilterChip(selected = selectedId == definition.dictionaryId,
                            onClick = { selectedId = definition.dictionaryId }, label = { Text(definition.dictionaryName) })
                    }
                    FilterChip(selected = selectedId == null, onClick = { selectedId = null }, label = { Text("网络释义") })
                }
                if (state.localLoading) Text("正在查询本地词典…", style = MaterialTheme.typography.bodySmall)
                else if (state.localResults.isEmpty()) Text("本地词典未命中；可在设置中添加词典。", style = MaterialTheme.typography.bodySmall)
                state.localError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(state.query, fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    IconButton(enabled = ttsReady, onClick = { tts.language = Locale.US; tts.speak(state.query, TextToSpeech.QUEUE_FLUSH, null, state.query) }) {
                        Icon(Icons.Default.VolumeUp, "系统发音")
                    }
                }
                selectedWord?.let { word -> Button(onClick = { onAdd(word) }, modifier = Modifier.fillMaxWidth()) { Text("加入今天的单词本") } }
            }
            if (local == null) {
                NetworkLanguage.entries.forEach { language ->
                    item { NetworkDefinitionCard(language, state.network[language] ?: NetworkResult(loading = true)) }
                }
            }
        }
    }
    if (local != null) {
        key(local.dictionaryId, local.html) {
            DictionaryHtml(local, library, onSearch, Modifier.weight(1f).fillMaxWidth())
        }
    }
    }
    }
}

@Composable
internal fun DictionaryHtml(definition: LocalDefinition, library: DictionaryLibrary, onLookup: (String) -> Unit, modifier: Modifier, onSourceSwipe: ((Int) -> Unit)? = null, pageDrag: PageDrag? = null) {
    val lookup by rememberUpdatedState(onLookup)
    val sourceSwipe by rememberUpdatedState(onSourceSwipe)
    val currentDrag by rememberUpdatedState(pageDrag)
    var html by remember(definition) { mutableStateOf<String?>(null) }
    var failure by remember(definition) { mutableStateOf<String?>(null) }
    LaunchedEffect(definition) {
        try { html = withContext(Dispatchers.IO) { library.displayHtml(definition) } }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { failure = "无法载入词典排版，请重新查询" }
    }
    failure?.let { Text(it) }
    val body = html ?: return
    AndroidView(modifier = modifier, factory = { ctx ->
        SwipeDictionaryWebView(ctx).apply {
            this.onSourceSwipe = if (sourceSwipe == null) null else { direction: Int -> sourceSwipe?.invoke(direction); Unit }
            this.pageDrag = currentDrag?.let {
                PageDrag({ currentDrag?.start?.invoke() }, { currentDrag?.move?.invoke(it) },
                    { currentDrag?.end?.invoke() }, { currentDrag?.cancel?.invoke() })
            }
            isVerticalScrollBarEnabled = true
            setOnTouchListener { view, event ->
                view.parent?.requestDisallowInterceptTouchEvent(event.actionMasked != android.view.MotionEvent.ACTION_UP && event.actionMasked != android.view.MotionEvent.ACTION_CANCEL)
                false
            }
            settings.javaScriptEnabled = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.blockNetworkLoads = true
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                    val uri = request.url
                    if (uri.scheme == "https" && uri.host == "dictionary.local") {
                        val file = runCatching { library.resource(definition.dictionaryId, uri.path.orEmpty()) }.getOrNull()
                        if (file != null) return runCatching {
                            if (file.extension.equals("css", true)) {
                                val css = file.readText().replace("xhtml\\:", "")
                                WebResourceResponse("text/css", "UTF-8", ByteArrayInputStream(css.toByteArray()))
                            } else WebResourceResponse(library.mime(file), null, file.inputStream())
                        }.getOrElse { emptyResponse() }
                    }
                    return emptyResponse()
                }
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val uri = request.url
                    if (uri.scheme in setOf("entry", "d", "bword")) {
                        val word = Uri.decode(uri.encodedSchemeSpecificPart.orEmpty().removePrefix("//").substringBefore('#')).trim()
                        if (word.isNotEmpty()) lookup(word)
                    } else if (uri.host == "dictionary.local" && uri.fragment != null) return false
                    return true
                }
                private fun emptyResponse() = WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
            }
            loadDataWithBaseURL("https://dictionary.local/${definition.dictionaryId}/", body, "text/html", "UTF-8", null)
        }
    }, onRelease = { it.stopLoading(); it.destroy() }, update = {})
}
