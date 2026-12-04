package com.dayword.app.dictionary

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.dayword.dictionary.MdxReader
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.File
import java.util.UUID

data class InstalledDictionary(val id: String, val name: String, val entries: Int, val cover: String?, val assets: Int)
data class LocalDefinition(val dictionaryId: String, val dictionaryName: String, val word: String, val html: String, val text: String, val savedCss: String? = null)

/** Each completed import is an independent read-only index; an interrupted import is never published. */
class DictionaryLibrary(private val context: Context) {
    private val root = File(context.filesDir, "dictionaries").apply { mkdirs() }
    private val allowedAssets = setOf("css", "png", "jpg", "jpeg", "gif", "webp", "svg", "ttf", "otf", "woff", "woff2", "mp3", "wav", "ogg")

    @Synchronized fun installed(): List<InstalledDictionary> = root.listFiles().orEmpty()
        .filter { it.isDirectory && !it.name.startsWith(".") }
        .mapNotNull { folder -> runCatching {
            val meta = JSONObject(File(folder, "metadata.json").readText())
            val assets = File(folder, "assets").listFiles().orEmpty()
            InstalledDictionary(folder.name, meta.getString("title"), meta.getInt("count"),
                assets.firstOrNull { it.extension.lowercase() in setOf("png", "jpg", "jpeg", "webp") }?.absolutePath,
                assets.size)
        }.getOrNull() }.sortedBy { it.name }

    fun documentName(uri: Uri): String = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    } ?: uri.lastPathSegment.orEmpty().substringAfterLast('/')

    @Synchronized fun importDictionary(uris: List<Uri>, progress: (String) -> Unit): InstalledDictionary {
        val named = uris.map { it to documentName(it) }
        val mdx = named.filter { it.second.endsWith(".mdx", true) }
        require(mdx.size == 1) { "每次请选择一本 .mdx 词典，可同时选中配套 CSS、封面和字体" }
        require(named.all { it == mdx.single() || it.second.substringAfterLast('.', "").lowercase() in allowedAssets }) {
            "当前支持 MDX、CSS、封面和字体等独立资源；暂不支持 MDD 或压缩包"
        }
        val id = UUID.randomUUID().toString()
        val staging = File(root, ".$id").apply { mkdirs() }
        try {
            progress("正在复制词典…")
            copyDocument(mdx.single().first, File(staging, "dictionary.mdx"), 2L * 1024 * 1024 * 1024)
            File(staging, "assets").mkdirs()
            named.filter { it != mdx.single() }.forEach { (uri, name) -> copyAsset(uri, name, staging) }
            MdxReader(File(staging, "dictionary.mdx")).use { reader ->
                val keys = reader.readIndex { done, total -> progress("正在读取词头 $done / $total") }
                SQLiteDatabase.openOrCreateDatabase(File(staging, "index.db"), null).use { db ->
                    db.execSQL("CREATE TABLE entries (word TEXT NOT NULL, normalized TEXT NOT NULL, record_offset INTEGER NOT NULL, record_length INTEGER NOT NULL)")
                    db.execSQL("CREATE TABLE blocks (file_offset INTEGER NOT NULL, compressed INTEGER NOT NULL, start INTEGER NOT NULL, size INTEGER NOT NULL)")
                    db.beginTransaction()
                    try {
                        db.compileStatement("INSERT INTO entries VALUES (?, ?, ?, ?)").use { insert ->
                            var nextOffset = reader.recordSize
                            // Backwards handles multiple keys that share a record without losing the definition.
                            for (i in keys.indices.reversed()) {
                                if (i < keys.lastIndex && keys[i + 1].offset > keys[i].offset) nextOffset = keys[i + 1].offset
                                val key = keys[i]
                                insert.bindString(1, key.word)
                                insert.bindString(2, MdxReader.normalize(key.word))
                                insert.bindLong(3, key.offset)
                                insert.bindLong(4, nextOffset - key.offset)
                                insert.executeInsert()
                                if (i % 5000 == 0) progress("正在建立索引 ${keys.size - i} / ${keys.size}")
                            }
                        }
                        db.compileStatement("INSERT INTO blocks VALUES (?, ?, ?, ?)").use { insert ->
                            reader.recordBlocks().forEach { block ->
                                insert.bindLong(1, block.fileOffset); insert.bindLong(2, block.compressedSize.toLong())
                                insert.bindLong(3, block.start); insert.bindLong(4, block.size.toLong()); insert.executeInsert()
                            }
                        }
                        db.execSQL("CREATE INDEX entry_lookup ON entries(normalized)")
                        db.setTransactionSuccessful()
                    } finally { db.endTransaction() }
                    // Validate the first non-empty record before declaring the import complete.
                    val first = keys.firstOrNull() ?: error("词典没有词条")
                    val end = keys.firstOrNull { it.offset > first.offset }?.offset ?: reader.recordSize
                    reader.readRecord(first.offset, end - first.offset)
                }
                val meta = JSONObject().put("title", Jsoup.parse(reader.title).text().ifBlank { mdx.single().second.removeSuffix(".mdx") })
                    .put("count", keys.size).put("charset", reader.charsetName())
                File(staging, "metadata.json").writeText(meta.toString())
            }
            check(staging.renameTo(File(root, id))) { "词典导入完成，但无法保存" }
            return installed().first { it.id == id }
        } finally { if (staging.exists()) staging.deleteRecursively() }
    }

    @Synchronized fun addAssets(id: String, uris: List<Uri>) {
        val dir = dictionaryDir(id)
        val named = uris.map { it to documentName(it) }
        require(named.all { it.second.substringAfterLast('.', "").lowercase() in allowedAssets }) { "请选择 CSS、封面、字体或独立音频文件；暂不支持 MDD" }
        named.forEach { (uri, name) -> copyAsset(uri, name, dir) }
    }

    @Synchronized fun remove(id: String) {
        check(dictionaryDir(id).deleteRecursively()) { "无法移除词典" }
    }

    @Synchronized fun suggest(prefix: String, limit: Int = 12): List<String> {
        val normalized = MdxReader.normalize(prefix)
        if (normalized.isEmpty()) return emptyList()
        return installed().flatMap { dictionary ->
            index(dictionary.id).use { db ->
                db.rawQuery("SELECT DISTINCT word FROM entries WHERE normalized >= ? AND normalized < ? ORDER BY normalized LIMIT ?", arrayOf(normalized, normalized + '\uffff', limit.toString())).use { cursor ->
                    buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
                }
            }
        }.distinctBy(MdxReader::normalize).sortedWith(compareBy<String> { !it.equals(prefix, true) }.thenBy { it.lowercase() }).take(limit)
    }

    @Synchronized fun lookup(word: String): List<LocalDefinition> = installed().mapNotNull { dictionary ->
        index(dictionary.id).use { db ->
            val folder = dictionaryDir(dictionary.id)
            val meta = JSONObject(File(folder, "metadata.json").readText())
            MdxReader(File(folder, "dictionary.mdx")).use { reader ->
                val blocks = db.rawQuery("SELECT * FROM blocks ORDER BY start", null).use { c ->
                    buildList { while (c.moveToNext()) add(MdxReader.RecordBlock(c.getLong(0), c.getInt(1), c.getLong(2), c.getInt(3))) }
                }
                reader.restoreRecords(meta.getString("charset"), blocks)
                fun resolve(term: String, visited: Set<String>): List<String> {
                    val normalized = MdxReader.normalize(term)
                    if (normalized in visited || visited.size >= 12) return emptyList()
                    val records = db.rawQuery("SELECT record_offset, record_length FROM entries WHERE normalized = ? LIMIT 12", arrayOf(normalized)).use { c ->
                        buildList { while (c.moveToNext()) add(c.getLong(0) to c.getLong(1)) }
                    }
                    return records.distinct().flatMap { (offset, length) ->
                        val raw = reader.readRecord(offset, length).trim()
                        if (raw.startsWith("@@@LINK=")) resolve(raw.removePrefix("@@@LINK=").trim(), visited + normalized) else listOf(raw)
                    }
                }
                val html = resolve(word, emptySet()).distinct().joinToString("\n<hr>\n")
                if (html.isBlank()) null else {
                    val doc = Jsoup.parse(html)
                    doc.select("script,style,link,iframe,object,embed").remove()
                    LocalDefinition(dictionary.id, dictionary.name, word, html, doc.text())
                }
            }
        }
    }

    fun displayHtml(definition: LocalDefinition): String {
        val document = Jsoup.parse(definition.html)
        document.allElements.filter { it.tagName().startsWith("xhtml:") }.forEach { it.tagName(it.tagName().removePrefix("xhtml:")) }
        document.select("script,iframe,object,embed,form,base,meta[http-equiv]").remove()
        document.allElements.forEach { element ->
            element.attributes().asList().filter { it.key.startsWith("on", true) }.forEach { element.removeAttr(it.key) }
        }
        document.head().appendElement("meta").attr("name", "viewport").attr("content", "width=device-width, initial-scale=1")
        val assets = File(dictionaryDir(definition.dictionaryId), "assets").listFiles().orEmpty()
        if (definition.savedCss != null) document.head().appendElement("style").text(definition.savedCss)
        else assets.filter { it.extension.equals("css", true) }.forEach {
            document.head().appendElement("link").attr("rel", "stylesheet").attr("href", Uri.encode(it.name))
        }
        document.head().appendElement("style").text("body{padding:12px;margin:0;overflow-wrap:anywhere;background:#fff}img{max-width:100%;height:auto}def,def a:link,def a:visited{color:#000!important}def chn,def chn a:link,def chn a:visited{color:#1171b2!important}x-wr,x-wr a:link,x-wr a:visited,x-g-blk x,x-g-blk x a:link,x-g-blk x a:visited,x-g-blk x chn{color:#000!important}pos,xpos,wfp,boxtag{color:#fff!important;background:#08d!important}pos a:link,pos a:visited,xpos a:link,xpos a:visited,wfp a:link,wfp a:visited,boxtag a:link,boxtag a:visited{color:#fff!important}ol[start]>li{list-style:none!important}")
        return document.outerHtml()
    }

    fun snapshotCss(id: String): String = File(dictionaryDir(id), "assets").listFiles().orEmpty()
        .filter { it.extension.equals("css", true) }.sortedBy { it.name }
        .joinToString("\n") { it.readText().replace("xhtml\\:", "") }

    /** Browser requests may only read resources from this dictionary's assets directory. */
    fun resource(id: String, path: String): File? {
        val assets = File(dictionaryDir(id), "assets").canonicalFile
        val relative = path.removePrefix("/$id/").trimStart('/')
        val file = File(assets, relative).canonicalFile
        if (!file.path.startsWith(assets.path + File.separator)) return null
        if (file.isFile) return file
        // Some MDX CSS uses /font/name.ttf for sidecar files stored beside the MDX.
        return File(assets, File(relative).name).takeIf { it.isFile }
    }
    fun mime(file: File): String = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "application/octet-stream"
    private fun dictionaryDir(id: String): File {
        require(Regex("[a-f0-9-]{36}").matches(id))
        return File(root, id)
    }
    private fun index(id: String) = SQLiteDatabase.openDatabase(File(dictionaryDir(id), "index.db").path, null, SQLiteDatabase.OPEN_READONLY)
    private fun copyAsset(uri: Uri, name: String, folder: File) {
        require(name == File(name).name && name != "." && name != "..") { "无效的资源文件名" }
        require(name.substringAfterLast('.', "").lowercase() in allowedAssets) { "不支持的资源文件：$name" }
        val assets = File(folder, "assets").apply { mkdirs() }
        val temp = File(assets, ".${UUID.randomUUID()}.tmp")
        try {
            copyDocument(uri, temp, 64L * 1024 * 1024)
            check(temp.renameTo(File(assets, name))) { "资源文件无法保存" }
        } finally { temp.delete() }
    }
    private fun copyDocument(uri: Uri, dest: File, limit: Long) {
        context.contentResolver.openInputStream(uri)?.use { source ->
            dest.outputStream().use { out ->
                val buffer = ByteArray(128 * 1024)
                var total = 0L
                while (true) {
                    val n = source.read(buffer)
                    if (n < 0) break
                    total += n
                    require(total <= limit) { "文件过大，无法导入" }
                    out.write(buffer, 0, n)
                }
            }
        } ?: error("无法读取选中的文件")
    }
}
