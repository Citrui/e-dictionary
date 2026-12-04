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
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.Checkbox
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import com.dayword.app.dictionary.LibraryViewModel
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.saveable.rememberSaveable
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
    LOOKUP("查词"), BOOK("单词本"), REVIEW("今日任务"), PROGRESS("进度"), SETTINGS("设置")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DaywordApp(vm: WordViewModel) {
    var selectedTab by remember { mutableStateOf(AppTab.LOOKUP) }
    val libraryVm: LibraryViewModel = viewModel()
    val backupVm: com.dayword.app.backup.BackupViewModel = viewModel()
    val suggestions by vm.suggestions.collectAsState()
    val books by vm.wordbook.collectAsState()
    val deleting by vm.deleting.collectAsState()
    val bookMessage by vm.bookMessage.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(bookMessage) {
        bookMessage?.let { snackbar.showSnackbar(it); vm.clearBookMessage() }
    }
    val search by vm.search.collectAsState()
    val saveMessage by vm.saveMessage.collectAsState()
    val plan by vm.todayPlan.collectAsState()
    val reviewCount by vm.reviewCount.collectAsState()
    val checkIns by vm.checkIns.collectAsState()

    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            vm.refreshTodayPlan()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = Pale,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("E-Dit", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Ink)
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
                        AppTab.SETTINGS -> Icons.Filled.Settings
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
                suggestions = suggestions,
                onSuggest = vm::suggest,
                library = libraryVm.library,
                onAdd = vm::addWord,
                onClearMessage = vm::clearSaveMessage
            )
            AppTab.BOOK -> WordbookScreen(
                modifier = Modifier.padding(padding),
                rows = books,
                deleting = deleting,
                onDelete = vm::deleteWord,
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
                    onNextRound = vm::advanceRound,
                    onCompleteMemorization = vm::completeMemorization,
                    completingMemorization = vm.completingMemorization.collectAsState().value,
                    memorizationMessage = vm.memorizationMessage.collectAsState().value
                )
            }
            AppTab.SETTINGS -> DictionarySettingsScreen(Modifier.padding(padding), libraryVm, backupVm, vm::refreshTodayPlan)
            AppTab.PROGRESS -> ProgressScreen(Modifier.padding(padding), books, plan, reviewCount, checkIns)
        }
    }
}

@Composable
private fun WordbookScreen(modifier: Modifier, rows: List<WordbookRow>, deleting: Boolean, onDelete: (WordbookRow, Boolean) -> Unit, onOpen: (WordbookRow) -> Unit) {
    var selected by remember { mutableStateOf<WordbookRow?>(null) }
    var deleteTarget by remember { mutableStateOf<WordbookRow?>(null) }
    var allDates by remember { mutableStateOf(false) }
    var deletionDate by remember { mutableStateOf<String?>(null) }
    var expandedDates by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    LaunchedEffect(rows.map { it.dateKey }.toSet()) {
        if (rows.none { it.dateKey == deletionDate }) deletionDate = null
    }
    if (rows.isEmpty()) {
        EmptyState(modifier, "还没有单词", "查到单词后，点“加入今天的单词本”")
        return
    }
    val grouped = rows.groupBy { it.dateKey }.toSortedMap(reverseOrder())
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
                    val expanded = date in expandedDates
                    Row(
                        Modifier.weight(1f).clickable(onClickLabel = if (expanded) "收起当天单词" else "展开当天单词") {
                            expandedDates = ArrayList(if (expanded) expandedDates - date else expandedDates + date)
                            if (expanded && deletionDate == date) deletionDate = null
                        }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.CalendarMonth, contentDescription = null, tint = Green, modifier = Modifier.size(18.dp))
                        Text(dateLabel(date), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).padding(start = 8.dp))
                        Text("${entries.size} 词", color = Muted, fontSize = 13.sp)
                        Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = if (expanded) "已展开" else "已收起", tint = Muted)
                    }
                    TextButton(
                        onClick = {
                            deletionDate = if (deletionDate == date) null else date
                            if (deletionDate == date && date !in expandedDates) expandedDates = ArrayList(expandedDates + date)
                        },
                        enabled = !deleting,
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) { Text(if (deletionDate == date) "完成" else "删除") }
                }
            }
            if (date in expandedDates) items(entries, key = { "${it.word}-${it.dateKey}" }) { item ->
                WordRow(item.word, item.dateKey,
                    showDelete = deletionDate == date,
                    deleteEnabled = !deleting,
                    onDelete = { allDates = false; deleteTarget = item }
                ) { selected = item; onOpen(item) }
            }
        }
    }
    deleteTarget?.let { row ->
        val occurrences = rows.count { it.word == row.word }
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除 ${row.word}？") },
            text = {
                Column {
                    Text(if (allDates) "删除这个词在所有日期下的 $occurrences 条收藏及对应复习记录。"
                        else if (occurrences == 1) "删除 ${row.dateKey} 的这条收藏、已保存释义及该词的复习记录。"
                        else "删除 ${row.dateKey} 的这条收藏及对应复习任务。其他日期的同名单词保留。")
                    if (occurrences > 1) Row(verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { allDates = !allDates }) {
                        Checkbox(checked = allDates, onCheckedChange = { allDates = it })
                        Text("同时删除所有日期的这个词")
                    }
                }
            },
            confirmButton = { TextButton(enabled = !deleting, onClick = {
                deleteTarget = null
                selected = null
                onDelete(row, allDates)
            }) { Text("删除", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("取消") } }
        )
    }
    selected?.let { row ->
        WordDefinitionDialog(row.word, row.phonetic, row.meaning, row.example, row.dateKey) { selected = null }
    }
}

@Composable
private fun WordRow(word: String, date: String, showDelete: Boolean, deleteEnabled: Boolean, onDelete: () -> Unit, onClick: () -> Unit) {
    Surface(
        color = Color.White,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(word, fontWeight = FontWeight.SemiBold, color = Ink, fontSize = 16.sp, modifier = Modifier.weight(1f))
            if (showDelete) IconButton(onClick = onDelete, enabled = deleteEnabled) {
                Icon(Icons.Filled.DeleteOutline, contentDescription = "删除 $word 在 $date 的记录", tint = Muted)
            }
        }
    }
}

@Composable
private fun ReviewScreen(
    modifier: Modifier,
    plan: TodayPlan,
    onRemembered: (TaskBucket, DailyTaskRow) -> Unit,
    onMissed: (TaskBucket, DailyTaskRow, Int) -> Unit,
    onNextRound: (TaskBucket) -> Unit,
    onCompleteMemorization: (String) -> Unit,
    completingMemorization: Boolean,
    memorizationMessage: String?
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
                action = if (plan.memorizationComplete) "背诵已完成 · 查看单词" else "开始背诵",
                enabled = plan.memorize.isNotEmpty()
            ) { activeBucket = TaskBucket.MEMORIZE }
            val today = LocalDate.parse(plan.studyDate)
            val recentRange = "${shortDate(today.minusDays(6))}–${shortDate(today.minusDays(2))}"
            val reviewSubtitle = buildList {
                add("近期：$recentRange")
                if (plan.cycleStartDate != null && plan.cycleEndDate != null) {
                    add("轮训：${shortDate(LocalDate.parse(plan.cycleStartDate))}–${shortDate(LocalDate.parse(plan.cycleEndDate))}")
                }
                add("第 ${plan.recent.round} 轮")
            }.joinToString(" · ")
            TaskCard(
                title = "单词复习",
                subtitle = reviewSubtitle,
                count = if (plan.recent.tasks.isEmpty()) plan.recent.unremembered else plan.recent.tasks.size,
                countLabel = if (plan.recent.tasks.isEmpty() && plan.recent.unremembered > 0) "个待巩固" else "个待复习",
                action = when {
                    plan.recent.tasks.isEmpty() && plan.recent.unremembered > 0 -> "继续巩固"
                    plan.recent.unremembered == 0 && plan.recent.total > 0 -> "本日已完成"
                    else -> "开始复习"
                },
                enabled = plan.recent.tasks.isNotEmpty() || plan.recent.unremembered > 0
            ) { activeBucket = TaskBucket.RECENT }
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
            onNextRound = { onNextRound(bucket) },
            memorizationComplete = plan.memorizationComplete,
            completingMemorization = completingMemorization,
            memorizationMessage = memorizationMessage,
            onCompleteMemorization = { onCompleteMemorization(plan.studyDate) }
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
    onNextRound: () -> Unit,
    memorizationComplete: Boolean,
    completingMemorization: Boolean,
    memorizationMessage: String?,
    onCompleteMemorization: () -> Unit
) {
    Column(modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 10.dp)) {
        TextButton(onClick = onBack, contentPadding = PaddingValues(horizontal = 0.dp)) {
            Icon(Icons.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
            Text("今日任务", modifier = Modifier.padding(start = 5.dp))
        }
        val heading = when (bucket) {
            TaskBucket.MEMORIZE -> "昨日背诵"
            TaskBucket.RECENT -> "单词复习 · 第 ${group?.round ?: 1} 轮"
            TaskBucket.CYCLE -> "单词复习 · 第 ${group?.round ?: 1} 轮"
        }
        Text(heading, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink)
        val hint = if (bucket == TaskBucket.MEMORIZE) "按添加时间排列；点词查看解释，背完后点击“完成背诵”。"
        else "单词不显示释义；点开表示没记住，左右划走表示记得。"
        Text(hint, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 5.dp, bottom = 8.dp))
        if (bucket == TaskBucket.CYCLE && cycleStartDate != null && cycleEndDate != null) {
            Text("复习日期：$cycleStartDate 至 $cycleEndDate", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp))
        }

        if (tasks.isNotEmpty()) {
            if (bucket == TaskBucket.MEMORIZE) {
                Button(onClick = onCompleteMemorization,
                    enabled = !memorizationComplete && !completingMemorization,
                    modifier = Modifier.fillMaxWidth()) {
                    Text(if (memorizationComplete) "背诵已完成" else if (completingMemorization) "正在保存…" else "完成背诵")
                }
                memorizationMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
            Text(if (bucket == TaskBucket.MEMORIZE) "共 ${tasks.size} 个单词" else "本轮剩余 ${tasks.size} 个", color = Green, fontSize = 13.sp, modifier = Modifier.padding(vertical = 5.dp))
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
    StyledWordDialog(word, phonetic, meaning, example, date, onDismiss)

}

@Composable
private fun ProgressScreen(modifier: Modifier, rows: List<WordbookRow>, plan: TodayPlan?, reviewCount: Int, checkIns: List<com.dayword.app.data.CheckIn>) {
    val today = LocalDate.now().toString()
    val uniqueWords = rows.distinctBy { it.word }.size
    val todayCount = rows.count { it.dateKey == today }
    val upcomingReview = (plan?.recent?.unremembered ?: 0) + (plan?.cycle?.unremembered ?: 0)
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
        Text("学习概况", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink)
        Spacer(Modifier.height(18.dp))
        CheckInCalendar(checkIns, plan)
        Spacer(Modifier.height(18.dp))
        MetricRow("累计单词", "$uniqueWords", "${rows.size} 次学习记录")
        MetricRow("今日新增", "$todayCount", "按本地日期归档")
        MetricRow("待复习", "$upcomingReview", "含近期复习和历史轮训")
        MetricRow("昨日待背诵", "${if (plan?.memorizationComplete == true) 0 else plan?.memorize?.size ?: 0}", if (plan?.memorizationComplete == true) "已手动确认完成背诵" else "按添加时间排列，背完手动确认")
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
