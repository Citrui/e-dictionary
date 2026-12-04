package com.dayword.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dayword.app.data.NetworkLanguage
import com.dayword.app.data.NetworkResult

@Composable
internal fun NetworkDefinitionCard(language: NetworkLanguage, result: NetworkResult) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(language.title, fontWeight = FontWeight.Bold)
            Text(language.provider + if (result.fromCache) " · 已保存" else "", style = MaterialTheme.typography.labelMedium)
            if (result.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            result.entry?.let { word ->
                if (word.phonetic.isNotBlank()) Text(word.phonetic)
                Text(word.meaning, lineHeight = 25.sp)
                if (word.example.isNotBlank()) {
                    Text("例句", fontWeight = FontWeight.Bold)
                    Text(word.example, lineHeight = 25.sp)
                }
            }
            result.error?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            if (result.entry == null && result.error == null) Text(if (result.loading) "正在查询…" else "暂无已保存释义，联网后点击“获取缺少的释义”。")
        }
    }
}
