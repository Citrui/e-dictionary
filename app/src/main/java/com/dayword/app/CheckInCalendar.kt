package com.dayword.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dayword.app.data.CheckIn
import com.dayword.app.data.TodayPlan
import java.time.LocalDate
import java.time.YearMonth

internal fun checkInStreak(dates: Set<LocalDate>, today: LocalDate): Int {
    var day = if (today in dates) today else today.minusDays(1)
    var count = 0
    while (day in dates) { count++; day = day.minusDays(1) }
    return count
}

@Composable
internal fun CheckInCalendar(records: List<CheckIn>, plan: TodayPlan?) {
    val today = LocalDate.now()
    val dates = records.mapNotNull { runCatching { LocalDate.parse(it.studyDate) }.getOrNull() }.toSet()
    var monthText by rememberSaveable { mutableStateOf(YearMonth.from(today).toString()) }
    val month = YearMonth.parse(monthText)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("打卡统计", style = MaterialTheme.typography.titleMedium)
            Text("累计 ${dates.size} 天 · 连续 ${checkInStreak(dates, today)} 天 · 本月 ${dates.count { YearMonth.from(it) == month }} 天")
            Text(if (today in dates) "今日已打卡 ✓" else "今日未打卡", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            val study = when { plan == null -> "加载中"; plan.memorize.isEmpty() -> "无任务"; plan.memorizationComplete -> "已完成"; else -> "未完成" }
            val review = when { plan == null -> "加载中"; plan.recent.total == 0 -> "无任务"; plan.recent.unremembered == 0 -> "已完成"; else -> "未完成" }
            Text("背诵：$study · 复习：$review", style = MaterialTheme.typography.bodySmall)
            Text("无背诵任务时，复习完成即可打卡；有背诵任务时，两项都完成才打卡。", style = MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { monthText = month.minusMonths(1).toString() }) { Text("上月") }
                Text("${month.year}年${month.monthValue}月")
                TextButton(onClick = { monthText = month.plusMonths(1).toString() }, enabled = month < YearMonth.from(today)) { Text("下月") }
            }
            Row(Modifier.fillMaxWidth()) {
                listOf("一", "二", "三", "四", "五", "六", "日").forEach {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Text(it) }
                }
            }
            val start = month.atDay(1).dayOfWeek.value - 1
            val rows = (start + month.lengthOfMonth() + 6) / 7
            repeat(rows) { week ->
                Row(Modifier.fillMaxWidth()) {
                    repeat(7) { column ->
                        val day = week * 7 + column - start + 1
                        Box(Modifier.weight(1f).height(42.dp), contentAlignment = Alignment.Center) {
                            if (day in 1..month.lengthOfMonth()) {
                                val date = month.atDay(day)
                                val checked = date in dates
                                val color = when { checked -> MaterialTheme.colorScheme.primary; date == today -> MaterialTheme.colorScheme.secondaryContainer; else -> MaterialTheme.colorScheme.surface }
                                val textColor = if (checked) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                Box(Modifier.size(36.dp).background(color, CircleShape).semantics {
                                    contentDescription = "$date，${if (checked) "已打卡" else "未打卡"}"
                                }, contentAlignment = Alignment.Center) {
                                    Text(day.toString(), color = textColor)
                                }
                            }
                        }
                    }
                }
            }
            Text("实心绿色：已打卡", style = MaterialTheme.typography.bodySmall)
        }
    }
}
