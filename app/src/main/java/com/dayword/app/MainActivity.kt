package com.dayword.app

import android.os.Bundle
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dayword.app.data.DueWordRow
import com.dayword.app.data.Grade
import com.dayword.app.data.WordbookRow
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val Ink = Color(0xFF182622)
private val Green = Color(0xFF237665)
private val Pale = Color(0xFFF5F7F4)
private val Muted = Color(0xFF6B7772)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Green,
                    onPrimary = Color.White,
                    background = Pale,
                    surface = Color.White,
                    onSurface = Ink,
                    secondary = Color(0xFFD5A84B),
                    error = Color(0xFFB64B3F)
                )
            ) {
                val vm: WordViewModel = viewModel()
                DaywordApp(vm)
            }
        }
    }
}

private enum class AppTab(val title: String) {
    LOOKUP("查词"), BOOK("单词本"), REVIEW("复习"), PROGRESS("进度")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DaywordApp(vm: WordViewModel) {
    var selectedTab by remember { mutableStateOf(AppTab.LOOKUP) }
    val books by vm.wordbook.collectAsState()
    val due by vm.dueWords.collectAsState()
    val search by vm.search.collectAsState()
    val saveMessage by vm.saveMessage.collectAsState()

    Scaffold(
        containerColor = Pale,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("日词", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Ink)
                        Text(todayLabel(), fontSize = 12.sp, color = Muted)
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = Color.White) {
                AppTab.entries.forEach { tab ->
                    val icon = when (tab) {
                        AppTab.LOOKUP -> Icons.Filled.Search
                        AppTab.BOOK -> Icons.Filled.LibraryBooks
                        AppTab.REVIEW -> Icons.Filled.Refresh
                        AppTab.PROGRESS -> Icons.Filled.BarChart
                    }
                    NavigationBarItem(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        icon = { Icon(icon, contentDescription = tab.title) },
                        label = { Text(tab.title) }
                    )
                }
            }
        }
    ) { padding ->
        when (selectedTab) {
            AppTab.LOOKUP -> LookupScreen(
                modifier = Modifier.padding(padding),
                state = search,
                saveMessage = saveMessage,
                onSearch = vm::search,
                onAdd = vm::addCurrentWord,
                onClearMessage = vm::clearSaveMessage
            )
            AppTab.BOOK -> WordbookScreen(Modifier.padding(padding), books)
            AppTab.REVIEW -> ReviewScreen(Modifier.padding(padding), due, vm::markReviewed)
            AppTab.PROGRESS -> ProgressScreen(Modifier.padding(padding), books, due.size, vm.reviewCount.collectAsState().value)
        }
    }
}

@Composable
private fun LookupScreen(
    modifier: Modifier,
    state: SearchState,
    saveMessage: String?,
    onSearch: (String) -> Unit,
    onAdd: () -> Unit,
    onClearMessage: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val context = LocalContext.current
    val tts = remember { TextToSpeech(context) { } }
    DisposableEffect(tts) { onDispose { tts.shutdown() } }

    Column(modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Text("查一查，收进今天", color = Muted, fontSize = 14.sp)
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            placeholder = { Text("输入英文单词") },
            trailingIcon = {
                IconButton(onClick = { onSearch(query) }, enabled = !state.loading) {
                    Icon(Icons.Filled.Search, contentDescription = "查词")
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch(query) })
        )
        Spacer(Modifier.height(16.dp))

        if (state.loading) {
            Text("正在查词…", color = Muted, modifier = Modifier.padding(vertical = 12.dp))
        }
        state.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 8.dp))
        }
        saveMessage?.let {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.CheckCircle, null, tint = Green, modifier = Modifier.size(18.dp))
                Text(it, color = Green, modifier = Modifier.weight(1f).padding(start = 8.dp))
                TextButton(onClick = onClearMessage) { Text("知道了") }
            }
        }
        state.result?.let { word ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White)
            ) {
                Column(Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(word.word, fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Ink)
                            if (word.phonetic.isNotBlank()) Text(word.phonetic, color = Muted, modifier = Modifier.padding(top = 3.dp))
                        }
                        IconButton(onClick = {
                            tts.language = Locale.US
                            tts.speak(word.word, TextToSpeech.QUEUE_FLUSH, null, "dayword-${word.word}")
                        }) { Icon(Icons.Filled.VolumeUp, contentDescription = "播放发音", tint = Green) }
                    }
                    Spacer(Modifier.height(16.dp))
                    Text("释义", fontWeight = FontWeight.SemiBold, color = Ink)
                    word.meaning.lines().filter(String::isNotBlank).forEachIndexed { index, meaning ->
                        Text("${index + 1}. $meaning", modifier = Modifier.padding(top = 8.dp), color = Ink, lineHeight = 23.sp)
                    }
                    if (word.example.isNotBlank()) {
                        Spacer(Modifier.height(14.dp))
                        Text("例句", fontWeight = FontWeight.SemiBold, color = Ink)
                        Text(word.example, color = Muted, modifier = Modifier.padding(top = 6.dp), lineHeight = 22.sp)
                    }
                    Spacer(Modifier.height(18.dp))
                    Button(
                        onClick = onAdd,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(vertical = 13.dp)
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("加入今天的单词本", modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun WordbookScreen(modifier: Modifier, rows: List<WordbookRow>) {
    if (rows.isEmpty()) {
        EmptyState(modifier, "还没有单词", "查到单词后，点“加入今天的单词本”")
        return
    }
    val grouped = rows.groupBy { it.dateKey }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        grouped.forEach { (date, entries) ->
            item(key = "header-$date") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.CalendarMonth, contentDescription = null, tint = Green, modifier = Modifier.size(18.dp))
                    Text(dateLabel(date), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).padding(start = 8.dp))
                    Text("${entries.size} 词", color = Muted, fontSize = 13.sp)
                }
            }
            items(entries, key = { "${it.word}-${it.dateKey}" }) { item ->
                WordRow(item.word, item.phonetic, item.meaning)
            }
        }
    }
}

@Composable
private fun WordRow(word: String, phonetic: String, meaning: String) {
    Surface(color = Color.White, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(word, fontWeight = FontWeight.SemiBold, color = Ink, fontSize = 16.sp)
                    if (phonetic.isNotBlank()) Text(phonetic, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(start = 9.dp))
                }
                if (meaning.isNotBlank()) Text(meaning.lineSequence().first(), color = Muted, fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Composable
private fun ReviewScreen(modifier: Modifier, due: List<DueWordRow>, onGrade: (String, Grade) -> Unit) {
    val current = due.firstOrNull()
    if (current == null) {
        EmptyState(modifier, "今天复习完成", "目前没有到期的单词")
        return
    }
    ReviewCard(modifier, current, due.size, onGrade)
}

@Composable
private fun ReviewCard(modifier: Modifier, word: DueWordRow, remaining: Int, onGrade: (String, Grade) -> Unit) {
    var revealed by remember(word.word) { mutableStateOf(false) }
    Column(modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("今日复习", fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("剩余 $remaining 词", color = Muted, fontSize = 13.sp)
        }
        Card(
            modifier = Modifier.fillMaxWidth().weight(1f),
            shape = RoundedCornerShape(8.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            onClick = { revealed = true }
        ) {
            Column(
                Modifier.fillMaxSize().padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(word.word, fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Ink)
                if (word.phonetic.isNotBlank()) Text(word.phonetic, color = Muted, modifier = Modifier.padding(top = 5.dp))
                Spacer(Modifier.height(22.dp))
                if (revealed) {
                    Text(word.meaning.lines().take(3).joinToString("\n"), color = Ink, lineHeight = 25.sp)
                    if (word.example.isNotBlank()) Text(word.example.lines().first(), color = Muted, modifier = Modifier.padding(top = 18.dp), lineHeight = 22.sp)
                } else {
                    Text("想好释义后，点这里揭晓", color = Muted)
                }
            }
        }
        Text("你对这个词的掌握程度？", color = Muted, fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Grade.entries.forEach { grade ->
                val title = when (grade) {
                    Grade.AGAIN -> "没记住"
                    Grade.HARD -> "模糊"
                    Grade.GOOD -> "记得"
                    Grade.EASY -> "熟练"
                }
                Button(
                    onClick = { onGrade(word.word, grade) },
                    enabled = revealed,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(vertical = 11.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (grade == Grade.AGAIN) Color(0xFFB95A4C) else Green,
                        disabledContainerColor = Color(0xFFD8DEDA)
                    )
                ) { Text(title, fontSize = 12.sp, maxLines = 1) }
            }
        }
    }
}

@Composable
private fun ProgressScreen(modifier: Modifier, rows: List<WordbookRow>, dueCount: Int, reviewCount: Int) {
    val today = LocalDate.now().toString()
    val uniqueWords = rows.distinctBy { it.word }.size
    val todayCount = rows.count { it.dateKey == today }
    Column(modifier.fillMaxSize().padding(20.dp)) {
        Text("学习概况", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink)
        Spacer(Modifier.height(18.dp))
        MetricRow("累计单词", "$uniqueWords", "${rows.size} 次学习记录")
        MetricRow("今日新增", "$todayCount", "按本地日期归档")
        MetricRow("待复习", "$dueCount", "到期后自动进入复习")
        MetricRow("累计复习", "$reviewCount", "包含每次掌握度记录")
    }
}

@Composable
private fun MetricRow(title: String, value: String, detail: String) {
    Surface(color = Color.White, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, color = Ink)
                Text(detail, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
            }
            Text(value, fontSize = 25.sp, fontWeight = FontWeight.Bold, color = Green)
        }
    }
}

@Composable
private fun EmptyState(modifier: Modifier, title: String, detail: String) {
    Column(
        modifier.fillMaxSize().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(title, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = Ink)
        Text(detail, color = Muted, modifier = Modifier.padding(top = 8.dp))
    }
}

private fun todayLabel(): String = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy年M月d日 EEEE", Locale.CHINA))

private fun dateLabel(dateKey: String): String {
    val date = runCatching { LocalDate.parse(dateKey) }.getOrNull() ?: return dateKey
    val prefix = when (date) {
        LocalDate.now() -> "今天 · "
        LocalDate.now().minusDays(1) -> "昨天 · "
        else -> ""
    }
    return prefix + date.format(DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.CHINA))
}
