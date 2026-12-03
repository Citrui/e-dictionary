package com.dayword.app.backup

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dayword.app.data.WordDatabase
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class BackupState(
    val folder: String? = null, val active: Boolean = false, val busy: Boolean = false,
    val existing: Boolean = false, val message: String = "尚未设置备份文件夹", val lastBackup: String? = null
)

@OptIn(FlowPreview::class)
class BackupViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("wordbook-backup", 0)
    private val resolver = app.contentResolver
    private val database = WordDatabase.get(app)
    private val codec = WordbookBackup(database)
    private val lock = Mutex()
    private val _state = MutableStateFlow(BackupState(folder = prefs.getString("folder", null), active = prefs.getBoolean("active", false), lastBackup = prefs.getString("lastBackup", null)))
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            database.invalidationTracker.createFlow(*WordbookBackup.TABLES).debounce(1000).collect {
                runWork(onlyWhenActive = true) { writeSnapshot(); "已自动备份单词本和复习进度" }
            }
        }
        if (_state.value.folder != null) launchWork {
            val files = snapshots(folder())
            _state.update { it.copy(existing = files.isNotEmpty()) }
            if (_state.value.active) "自动备份已启用" else "发现已有备份，请先恢复或选择保留当前数据"
        }
    }

    fun selectFolder(uri: Uri) = launchWork {
        resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        val root = DocumentFile.fromTreeUri(getApplication(), uri) ?: error("无法打开文件夹")
        require(root.canWrite()) { "该文件夹不可写，请选择手机本地 Documents 下的文件夹" }
        val target = if (root.name == "日词备份") root else root.findFile("日词备份") ?: root.createDirectory("日词备份") ?: error("无法创建日词备份文件夹")
        require(target.isDirectory) { "同名项目不是文件夹" }
        val existing = snapshots(target).isNotEmpty()
        prefs.edit().putString("folder", uri.toString()).putBoolean("active", false).remove("lastBackup").apply()
        _state.update { it.copy(folder = uri.toString(), active = false, existing = existing, lastBackup = null) }
        if (existing) "找到已有备份。自动备份暂未启动，请先恢复，或确认保留当前数据。"
        else { activate(); writeSnapshot(); "已创建日词备份文件夹并完成首次备份" }
    }

    fun backupNow() = launchWork { writeSnapshot(); activate(); "已备份，后续改动将自动保存" }
    fun restoreLatest(onRestored: () -> Unit) = launchWork {
        val target = folder()
        val files = snapshots(target)
        // A failed/interrupted write must not hide the previous complete snapshot.
        val valid = files.firstNotNullOfOrNull { file ->
            runCatching { read(file).also { WordbookBackup.decode(it) } }.getOrNull()
        } ?: error("没有完整可恢复的备份，当前单词本未改动")
        // Preserve current data before replacement; safety copies never become the 'latest' restore target.
        writeVerified(target, "before-restore-${System.currentTimeMillis()}-${UUID.randomUUID()}.json", codec.export())
        codec.restore(valid)
        withContext(Dispatchers.Main) { onRestored() }
        activate()
        writeSnapshot()
        "单词、加入日期和复习进度已恢复；恢复前的数据另存为 before-restore 文件"
    }
    fun restoreFile(uri: Uri, onRestored: () -> Unit) = launchWork {
        val text = resolver.openInputStream(uri)?.use { input ->
            val bytes = input.readBytesLimited(); bytes.toString(Charsets.UTF_8)
        } ?: error("无法读取备份")
        WordbookBackup.decode(text)
        // Local safety copy is available even before a shared directory has been selected.
        val safety = java.io.File(getApplication<Application>().filesDir, "before-restore-${System.currentTimeMillis()}.json")
        safety.writeText(codec.export())
        if (_state.value.folder != null) writeVerified(folder(), safety.name, safety.readText())
        codec.restore(text)
        withContext(Dispatchers.Main) { onRestored() }
        if (_state.value.folder != null) { activate(); writeSnapshot() }
        "已从文件恢复；请选择备份文件夹以持续保留数据"
    }

    private fun activate() {
        prefs.edit().putBoolean("active", true).apply()
        _state.update { it.copy(active = true) }
    }
    private fun folder(): DocumentFile {
        val uri = prefs.getString("folder", null) ?: error("请先选择备份文件夹")
        val root = DocumentFile.fromTreeUri(getApplication(), Uri.parse(uri)) ?: error("无法打开备份目录")
        return (if (root.name == "日词备份") root else root.findFile("日词备份"))
            ?.takeIf { it.isDirectory && it.exists() && it.canWrite() }
            ?: error("备份目录不可访问，请重新授权同一个文件夹")
    }

    private fun snapshots(dir: DocumentFile) = dir.listFiles().filter { it.isFile && it.name.orEmpty().startsWith("wordbook-") && it.name.orEmpty().endsWith(".json") }.sortedByDescending { it.name }
    private fun java.io.InputStream.readBytesLimited(): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = read(buffer); if (n < 0) break
            require(output.size() + n <= WordbookBackup.MAX_BYTES) { "备份文件过大" }
            output.write(buffer, 0, n)
        }
        return output.toByteArray()
    }
    private fun read(file: DocumentFile) = resolver.openInputStream(file.uri)?.use { it.readBytesLimited().toString(Charsets.UTF_8) } ?: error("无法读取备份")
    private fun writeVerified(dir: DocumentFile, name: String, text: String) {
        val file = dir.createFile("application/json", name) ?: error("无法创建备份文件")
        try {
            resolver.openOutputStream(file.uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) } ?: error("无法写入备份")
            require(read(file) == text) { "备份回读校验失败" }
            WordbookBackup.decode(text)
        } catch (e: Exception) { file.delete(); throw e }
    }
    private suspend fun writeSnapshot() {
        val target = folder()
        writeVerified(target, "wordbook-${System.currentTimeMillis()}-${UUID.randomUUID()}.json", codec.export())
        // Only prune after a new snapshot has been written and read back successfully.
        snapshots(target).drop(10).forEach { it.delete() }
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        prefs.edit().putString("lastBackup", time).apply()
        _state.update { it.copy(existing = true, lastBackup = time) }
    }
    private fun launchWork(action: suspend () -> String) { viewModelScope.launch(Dispatchers.IO) { runWork(action = action) } }
    private suspend fun runWork(onlyWhenActive: Boolean = false, action: suspend () -> String) = lock.withLock {
        // Recheck inside the lock: selecting an existing folder can pause a queued automatic backup.
        if (onlyWhenActive && !_state.value.active) return@withLock
        _state.update { it.copy(busy = true) }
        try { val message = action(); _state.update { it.copy(message = message, busy = false) } }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { _state.update { it.copy(message = "备份操作失败：${e.message}。手机内现有单词仍保留，请重试。", busy = false) } }
    }
}
