package com.dayword.app.backup

import android.content.ContentValues
import android.database.Cursor
import androidx.room.withTransaction
import com.dayword.app.data.WordDatabase
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** Portable snapshot of the wordbook and every review cursor, independent of application ID. */
class WordbookBackup(private val database: WordDatabase) {
    companion object {
        val TABLES = arrayOf("dictionary_cache", "word_days", "review_state", "review_log", "daily_plans", "daily_tasks", "archive_cursor", "saved_sources", "saved_styles", "check_ins")
        const val MAX_BYTES = 64 * 1024 * 1024
        private fun checksum(text: String) = MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
        fun decode(text: String): JSONObject {
            require(text.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { "备份文件过大" }
            val envelope = JSONObject(text)
            require(envelope.getString("format") == "dayword-backup" && envelope.getInt("version") == 1) { "不支持的备份格式" }
            val payload = envelope.getString("payload")
            require(checksum(payload) == envelope.getString("sha256")) { "备份校验失败，文件可能不完整" }
            return JSONObject(payload).also { data ->
                require(data.getInt("schema") in 3..6) { "不支持的备份数据版本" }
                val tables = data.getJSONObject("tables")
                val schema = data.getInt("schema")
                val expected = TABLES.toSet() - (if (schema < 5) setOf("check_ins") else emptySet()) -
                    (if (schema == 3) setOf("saved_sources", "saved_styles") else emptySet())
                require(tables.keys().asSequence().toSet() == expected) { "备份缺少数据表" }
                if (data.getInt("schema") == 3) {
                    tables.put("saved_sources", JSONArray()).put("saved_styles", JSONArray())
                }
                if (schema < 5) tables.put("check_ins", JSONArray())
                val dailyTasks = tables.getJSONArray("daily_tasks")
                for (i in 0 until dailyTasks.length()) {
                    val row = dailyTasks.getJSONObject(i)
                    if (!row.has("reviewOrder")) row.put("reviewOrder", i)
                }
                TABLES.forEach { tables.getJSONArray(it) }
            }
        }
    }

    suspend fun export(): String = database.withTransaction {
        val tables = JSONObject()
        val sql = database.openHelper.writableDatabase
        TABLES.forEach { table ->
            val rows = JSONArray()
            sql.query("SELECT * FROM `$table`").use { c ->
                while (c.moveToNext()) {
                    val row = JSONObject()
                    c.columnNames.forEachIndexed { i, name ->
                        row.put(name, when (c.getType(i)) {
                            Cursor.FIELD_TYPE_NULL -> JSONObject.NULL
                            Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                            Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                            else -> c.getString(i)
                        })
                    }
                    rows.put(row)
                }
            }
            tables.put(table, rows)
        }
        val payload = JSONObject().put("schema", 6).put("createdAt", System.currentTimeMillis()).put("tables", tables).toString()
        JSONObject().put("format", "dayword-backup").put("version", 1).put("sha256", checksum(payload)).put("payload", payload).toString()
            .also { require(it.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { "单词本超过备份大小限制" } }
    }

    /** All validation and inserts happen in one transaction; malformed snapshots cannot erase data. */
    suspend fun restore(text: String) {
        val data = decode(text)
        database.withTransaction {
            val sql = database.openHelper.writableDatabase
            val tables = data.getJSONObject("tables")
            TABLES.forEach { table ->
                val columns = mutableMapOf<String, String>()
                sql.query("PRAGMA table_info(`$table`)").use { c ->
                    while (c.moveToNext()) columns[c.getString(1)] = c.getString(2)
                }
                sql.execSQL("DELETE FROM `$table`")
                val rows = tables.getJSONArray(table)
                for (i in 0 until rows.length()) {
                    val row = rows.getJSONObject(i)
                    require(row.keys().asSequence().toSet() == columns.keys) { "备份字段不完整：$table" }
                    val values = ContentValues()
                    columns.forEach { (name, type) ->
                        val value = row.get(name)
                        when {
                            value == JSONObject.NULL -> values.putNull(name)
                            type == "INTEGER" -> {
                                require(value is Number && value.toDouble() == value.toLong().toDouble()) { "备份数值无效" }
                                values.put(name, value.toLong())
                            }
                            else -> { require(value is String) { "备份文字无效" }; values.put(name, value) }
                        }
                    }
                    sql.insert(table, android.database.sqlite.SQLiteDatabase.CONFLICT_ABORT, values)
                }
            }
            sql.query("SELECT COUNT(*) FROM word_days d LEFT JOIN dictionary_cache c ON c.word=d.word WHERE c.word IS NULL").use {
                it.moveToFirst(); require(it.getLong(0) == 0L) { "备份中的单词缺少释义" }
            }
        }
        database.invalidationTracker.refreshAsync()
    }
}
