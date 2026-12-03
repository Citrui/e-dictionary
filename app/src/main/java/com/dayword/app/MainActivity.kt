package com.dayword.app

import android.os.Bundle
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dayword.app.data.DailyTaskRow
import com.dayword.app.data.TaskBucket
import com.dayword.app.data.TaskGroup
import com.dayword.app.data.TodayPlan
import com.dayword.app.data.WordbookRow
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.delay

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
    LOOKUP("查词"), BOOK("单词本"), REVIEW("今日任务"), PROGRESS("进度")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DaywordApp(vm: WordViewModel) {
    var selectedTab by remember { mutableStateOf(AppTab.LOOKUP) }
    val books by vm.wordbook.collectAsState()
    val search by vm.search.collectAsState()
    val saveMessage by vm.saveMessage.collectAsState()
    val plan by vm.todayPlan.collectAsState()
    val reviewCount by vm.reviewCount.collectAsState()

    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            vm.refreshTodayPlan()
        }
    }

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
            AppTab.BOOK -> WordbookScreen(
                modifier = Modifier.padding(padding),
                rows = books,
                onOpen = { selectedTab = AppTab.BOOK }
            )
            AppTab.REVIEW -> if (plan == null) {
                EmptyState(Modifier.padding(padding), "正在整理今日任务…", "")
            } else {
                ReviewScreen(
                    modifier = Modifier.padding(padding),
                    plan = plan!!,
                    onRemembered = vm::markRemembered,
                    onMissed = vm::markMissed,
                    onNextRound = vm::advanceRound
                )
            }
            AppTab.PROGRESS -> ProgressScreen(Modifier.padding(padding), books, plan, reviewCount)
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

        if (state.loading) Text("正在查词…", color = Muted, modifier = Modifier.padding(vertical = 12.dp))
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
private fun WordbookScreen(modifier: Modifier, rows: List<WordbookRow>, onOpen: (WordbookRow) -> Unit) {
    var selected by remember { mutableStateOf<WordbookRow?>(null) }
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
                WordRow(item.word, item.phonetic, item.meaning, item.dateKey) { selected = item; onOpen(item) }
            }
        }
    }
    selected?.let { row ->
        WordDefinitionDialog(row.word, row.phonetic, row.meaning, row.example, row.dateKey) { selected = null }
    }
}

@Composable
private fun WordRow(word: String, phonetic: String, meaning: String, date: String, onClick: () -> Unit) {
    Surface(
        color = Color.White,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(word, fontWeight = FontWeight.SemiBold, color = Ink, fontSize = 16.sp)
                    if (phonetic.isNotBlank()) Text(phonetic, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(start = 9.dp))
                }
                if (meaning.isNotBlank()) Text(meaning.lineSequence().first(), color = Muted, fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
            }
            Text(date.takeLast(5), color = Muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun ReviewScreen(
    modifier: Modifier,
    plan: TodayPlan,
    onRemembered: (TaskBucket, DailyTaskRow) -> Unit,
    onMissed: (TaskBucket, DailyTaskRow, Int) -> Unit,
    onNextRound: (TaskBucket) -> Unit
) {
    var activeBucket by remember { mutableStateOf<TaskBucket?>(null) }
    var detailTask by remember { mutableStateOf<DailyTaskRow?>(null) }

    if (activeBucket == null) {
        Column(modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 12.dp)) {
            Text("今日学习安排", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink)
            Text("任务按本地日期生成，轮训进度会自动保存", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 5.dp, bottom = 14.dp))
            TaskCard(
                title = TaskBucket.MEMORIZE.title,
                subtitle = "${dateLabel(LocalDate.parse(plan.studyDate).minusDays(1).toString())} · 点单词查看解释",
                count = plan.memorize.size,
                countLabel = "个新词",
                action = "开始背诵",
                enabled = plan.memorize.isNotEmpty()
            ) { activeBucket = TaskBucket.MEMORIZE }
            TaskCard(
                title = TaskBucket.RECENT.title,
                subtitle = "${shortDate(LocalDate.parse(plan.studyDate).minusDays(6))}–${shortDate(LocalDate.parse(plan.studyDate).minusDays(2))} · 第 ${plan.recent.round} 轮",
                count = if (plan.recent.tasks.isEmpty()) plan.recent.unremembered else plan.recent.tasks.size,
                countLabel = if (plan.recent.tasks.isEmpty() && plan.recent.unremembered > 0) "个待巩固" else "个待复习",
                action = if (plan.recent.tasks.isEmpty() && plan.recent.unremembered > 0) "继续巩固" else "开始复习",
                enabled = plan.recent.total > 0
            ) { activeBucket = TaskBucket.RECENT }
            TaskCard(
                title = TaskBucket.CYCLE.title,
                subtitle = if (plan.cycleStartDate != null && plan.cycleEndDate != null)
                    "${shortDate(LocalDate.parse(plan.cycleStartDate))}–${shortDate(LocalDate.parse(plan.cycleEndDate))} · 第 ${plan.cycle.round} 轮"
                else "暂时没有进入历史轮训的单词",
                count = if (plan.cycle.tasks.isEmpty()) plan.cycle.unremembered else plan.cycle.tasks.size,
                countLabel = if (plan.cycle.tasks.isEmpty() && plan.cycle.unremembered > 0) "个待巩固" else "个待复习",
                action = if (plan.cycle.tasks.isEmpty() && plan.cycle.unremembered > 0) "继续巩固" else "开始轮训",
                enabled = plan.cycle.total > 0
            ) { activeBucket = TaskBucket.CYCLE }
        }
    } else {
        val bucket = activeBucket!!
        val group = when (bucket) {
            TaskBucket.RECENT -> plan.recent
            TaskBucket.CYCLE -> plan.cycle
            TaskBucket.MEMORIZE -> null
        }
        val tasks = if (bucket == TaskBucket.MEMORIZE) plan.memorize else group?.tasks.orEmpty()
        TaskSessionScreen(
            modifier = modifier,
            bucket = bucket,
            tasks = tasks,
            group = group,
            cycleStartDate = plan.cycleStartDate,
            cycleEndDate = plan.cycleEndDate,
            onBack = { activeBucket = null },
            onRemembered = { onRemembered(bucket, it) },
            onOpen = { task ->
                if (bucket != TaskBucket.MEMORIZE) onMissed(bucket, task, group?.round ?: 1)
                detailTask = task
            },
            onNextRound = { onNextRound(bucket) }
        )
    }

    detailTask?.let { task ->
        WordDefinitionDialog(task.word, task.phonetic, task.meaning, task.example, task.sourceDate) { detailTask = null }
    }
}

@Composable
private fun TaskCard(
    title: String,
    subtitle: String,
    count: Int,
    countLabel: String,
    action: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, fontWeight = FontWeight.Bold, color = Ink, fontSize = 17.sp)
                    Text(subtitle, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp))
                }
                Text(count.toString(), fontWeight = FontWeight.Bold, fontSize = 24.sp, color = Green)
                Text(countLabel, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(start = 5.dp))
            }
            Button(
                onClick = onClick,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth().padding(top = 13.dp),
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(vertical = 10.dp)
            ) { Text(if (enabled) action else "暂无单词") }
        }
    }
}

@Composable
private fun TaskSessionScreen(
    modifier: Modifier,
    bucket: TaskBucket,
    tasks: List<DailyTaskRow>,
    group: TaskGroup?,
    cycleStartDate: String?,
    cycleEndDate: String?,
    onBack: () -> Unit,
    onRemembered: (DailyTaskRow) -> Unit,
    onOpen: (DailyTaskRow) -> Unit,
    onNextRound: () -> Unit
) {
    Column(modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 10.dp)) {
        TextButton(onClick = onBack, contentPadding = PaddingValues(horizontal = 0.dp)) {
            Icon(Icons.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
            Text("今日任务", modifier = Modifier.padding(start = 5.dp))
        }
        val heading = when (bucket) {
            TaskBucket.MEMORIZE -> "昨日背诵"
            TaskBucket.RECENT -> "前五天复习 · 第 ${group?.round ?: 1} 轮"
            TaskBucket.CYCLE -> "历史轮训 · 第 ${group?.round ?: 1} 轮"
        }
        Text(heading, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink)
        val hint = if (bucket == TaskBucket.MEMORIZE) "单词不显示释义，点开单词查看详细解释。"
        else "单词不显示释义；点开表示没记住，左右划走表示记得。"
        Text(hint, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 5.dp, bottom = 8.dp))
        if (bucket == TaskBucket.CYCLE && cycleStartDate != null && cycleEndDate != null) {
            Text("复习日期：$cycleStartDate 至 $cycleEndDate", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp))
        }

        if (tasks.isNotEmpty()) {
            Text("本轮剩余 ${tasks.size} 个", color = Green, fontSize = 13.sp, modifier = Modifier.padding(vertical = 5.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
                items(tasks, key = { "${bucket.id}-${it.word}-${it.sourceDate}" }) { task ->
                    SwipeWordRow(task, allowSwipe = bucket != TaskBucket.MEMORIZE, onRemembered = { onRemembered(task) }, onOpen = { onOpen(task) })
                }
            }
        } else if (bucket == TaskBucket.MEMORIZE) {
            EmptyState(Modifier.weight(1f), "昨天没有新词", "今天查到的词会在明天出现在这里")
        } else if (group?.total == 0) {
            EmptyState(Modifier.weight(1f), "这个日期段没有单词", "可以返回今日任务查看其他安排")
        } else if (group?.unremembered == 0) {
            EmptyState(Modifier.weight(1f), "这一组都记住了", "可以返回今日任务")
        } else {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Text("第 ${group?.round ?: 1} 轮结束", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink)
                Text("还有 ${group?.unremembered ?: 0} 个词没记住，进入下一轮巩固。", color = Muted, modifier = Modifier.padding(top = 8.dp))
                Button(onClick = onNextRound, modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
                    Text("开始第 ${(group?.round ?: 1) + 1} 轮巩固")
                }
            }
        }
    }
}

@Composable
private fun SwipeWordRow(task: DailyTaskRow, allowSwipe: Boolean, onRemembered: () -> Unit, onOpen: () -> Unit) {
    var dragOffset by remember(task.word, task.sourceDate) { mutableFloatStateOf(0f) }
    val gestureModifier = if (allowSwipe) {
        Modifier
            .graphicsLayer { translationX = dragOffset }
            .pointerInput(task.word, task.sourceDate) {
                detectHorizontalDragGestures(
                    onHorizontalDrag = { _, amount -> dragOffset += amount },
                    onDragEnd = {
                        if (abs(dragOffset) > 110f) onRemembered()
                        dragOffset = 0f
                    },
                    onDragCancel = { dragOffset = 0f }
                )
            }
    } else Modifier

    Surface(
        color = Color.White,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth().then(gestureModifier).clickable(onClick = onOpen)
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(task.word, fontWeight = FontWeight.SemiBold, color = Ink, fontSize = 17.sp)
                if (task.phonetic.isNotBlank()) Text(task.phonetic, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp))
            }
            Text(shortDate(LocalDate.parse(task.sourceDate)), color = Muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun WordDefinitionDialog(word: String, phonetic: String, meaning: String, example: String, date: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(word, fontWeight = FontWeight.Bold)
                if (phonetic.isNotBlank()) Text(phonetic, color = Muted, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
            }
        },
        text = {
            Column {
                Text("加入日期：${dateLabel(date)}", color = Muted, fontSize = 12.sp)
                Spacer(Modifier.height(12.dp))
                Text("释义", fontWeight = FontWeight.SemiBold)
                meaning.lines().filter(String::isNotBlank).forEachIndexed { index, line ->
                    Text("${index + 1}. $line", modifier = Modifier.padding(top = 6.dp), lineHeight = 22.sp)
                }
                if (example.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text("例句", fontWeight = FontWeight.SemiBold)
                    Text(example, color = Muted, modifier = Modifier.padding(top = 5.dp), lineHeight = 21.sp)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}

@Composable
private fun ProgressScreen(modifier: Modifier, rows: List<WordbookRow>, plan: TodayPlan?, reviewCount: Int) {
    val today = LocalDate.now().toString()
    val uniqueWords = rows.distinctBy { it.word }.size
    val todayCount = rows.count { it.dateKey == today }
    val upcomingReview = (plan?.recent?.unremembered ?: 0) + (plan?.cycle?.unremembered ?: 0)
    Column(modifier.fillMaxSize().padding(20.dp)) {
        Text("学习概况", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink)
        Spacer(Modifier.height(18.dp))
        MetricRow("累计单词", "$uniqueWords", "${rows.size} 次学习记录")
        MetricRow("今日新增", "$todayCount", "按本地日期归档")
        MetricRow("待复习", "$upcomingReview", "含近期复习和历史轮训")
        MetricRow("昨日待背诵", "${plan?.memorize?.size ?: 0}", "点开单词查看解释")
        MetricRow("累计复习动作", "$reviewCount", "包含记住和待巩固记录")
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
        if (detail.isNotBlank()) Text(detail, color = Muted, modifier = Modifier.padding(top = 8.dp))
    }
}

private fun todayLabel(): String = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy年M月d日 EEEE", Locale.CHINA))

private fun shortDate(date: LocalDate): String = date.format(DateTimeFormatter.ofPattern("M月d日", Locale.CHINA))

private fun dateLabel(dateKey: String): String {
    val date = runCatching { LocalDate.parse(dateKey) }.getOrNull() ?: return dateKey
    val prefix = when (date) {
        LocalDate.now() -> "今天 · "
        LocalDate.now().minusDays(1) -> "昨天 · "
        else -> ""
    }
    return prefix + date.format(DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.CHINA))
}
