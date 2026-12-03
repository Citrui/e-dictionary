package com.dayword.app

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dayword.app.backup.BackupViewModel

@Composable
internal fun BackupSettings(vm: BackupViewModel, onRestored: () -> Unit) {
    val state by vm.state.collectAsState()
    var confirm by remember { mutableStateOf<String?>(null) }
    var file by remember { mutableStateOf<Uri?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(vm::selectFolder) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { file = uri; confirm = "file" }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("单词本备份", style = MaterialTheme.typography.titleLarge)
            Text("选择手机 Documents 下的文件夹，应用会在其中创建“日词备份”。卸载后文件仍保留；重装后选择同一个文件夹恢复。", style = MaterialTheme.typography.bodyMedium)
            Text("保存单词、词典正文与排版、已有网络释义、加入日期及复习进度。词典 MDX、图片和音频请另行保留。", style = MaterialTheme.typography.bodySmall)
            Text(if (state.active) "自动备份已开启（改动后约 1 秒）" else "自动备份未开启")
            state.folder?.let { Text("所选目录：${Uri.decode(it).substringAfterLast("/tree/").trimEnd('/').let { path -> if (path.endsWith("日词备份")) path else "$path/日词备份" }}", style = MaterialTheme.typography.bodySmall) }
            state.lastBackup?.let { Text("最近成功备份：$it", style = MaterialTheme.typography.bodySmall) }
            Text(state.message, style = MaterialTheme.typography.bodySmall)
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Button(onClick = { picker.launch(null) }, enabled = !state.busy) { Text(if (state.folder == null) "选择备份文件夹" else "更换或重新授权文件夹") }
            Row {
                TextButton(enabled = !state.busy && state.folder != null, onClick = {
                    if (!state.active && state.existing) confirm = "keep" else vm.backupNow()
                }) { Text("立即备份") }
                TextButton(enabled = !state.busy && state.existing, onClick = { confirm = "latest" }) { Text("恢复最近备份") }
            }
            TextButton(enabled = !state.busy, onClick = { importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) { Text("选择备份文件恢复") }
            Text("保留最近 10 份自动备份。恢复前会另存当前数据。文件包含个人单词及学习记录，请存放在自己的目录。", style = MaterialTheme.typography.bodySmall)
        }
    }
    confirm?.let { action ->
        AlertDialog(onDismissRequest = { confirm = null }, title = { Text(if (action == "keep") "保留当前单词本？" else "恢复单词本？") },
            text = { Text(if (action == "keep") "文件夹中已有备份。此操作会把手机当前数据作为新的最近备份，并开启自动备份；较早的自动备份只保留最近 10 份。" else "将用备份替换当前单词本和复习进度。恢复前会保存当前数据副本，词典不会被删除。") },
            confirmButton = { TextButton(onClick = {
                confirm = null
                when (action) { "keep" -> vm.backupNow(); "file" -> file?.let { vm.restoreFile(it, onRestored) }; else -> vm.restoreLatest(onRestored) }
            }) { Text("确认") } }, dismissButton = { TextButton(onClick = { confirm = null }) { Text("取消") } })
    }
}
