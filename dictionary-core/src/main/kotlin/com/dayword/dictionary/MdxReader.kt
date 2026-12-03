package com.dayword.dictionary

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.util.Locale
import java.util.zip.Adler32
import java.util.zip.Inflater
import org.bouncycastle.crypto.digests.RIPEMD128Digest

/** MDX 2.x reader. Only index and required record blocks are held in memory.
 * Password-protected and LZO-compressed dictionaries fail explicitly instead of importing partially.
 */
class MdxReader(file: File) : Closeable {
    private val input = RandomAccessFile(file, "r")
    data class Key(val word: String, val offset: Long)
    data class RecordBlock(val fileOffset: Long, val compressedSize: Int, val start: Long, val size: Int)
    private data class KeyBlock(val count: Int, val compressedSize: Int, val size: Int)
    private var encoding: Charset = Charsets.UTF_8
    private var width = 1
    private val blocks = mutableListOf<RecordBlock>()
    private var cachedBlock = -1
    private var cachedBytes = ByteArray(0)
    var title: String = file.nameWithoutExtension
        private set
    var recordSize: Long = 0
        private set

    fun readIndex(onProgress: (Int, Int) -> Unit = { _, _ -> }): List<Key> {
        try {
            input.seek(0)
            val header = bytes(input.readInt().checkedSize(2 * 1024 * 1024))
            val headerChecksum = Integer.reverseBytes(input.readInt()).toLong() and 0xffffffffL
            checkChecksum(header, headerChecksum)
            val headerText = header.toString(Charsets.UTF_16LE).trimEnd('\u0000')
            fun attribute(name: String): String? = Regex("$name=\"([^\"]*)\"").find(headerText)?.groupValues?.get(1)
            val version = attribute("GeneratedByEngineVersion")?.toDoubleOrNull() ?: 0.0
            require(version >= 2.0 && version < 3.0) { "目前支持 MDX 2.x；这本词典的版本为 $version" }
            val encrypted = when (val flag = attribute("Encrypted")) {
                null, "No" -> 0
                "Yes" -> 1
                else -> flag.toIntOrNull() ?: error("无效的 MDX 加密标记")
            }
            require(encrypted == 0 || encrypted == 2) { "不支持需要密码或注册授权的词典" }
            val charset = attribute("Encoding")?.ifBlank { "UTF-8" } ?: "UTF-8"
            encoding = Charset.forName(if (charset.equals("UTF-16", true)) "UTF-16LE" else charset)
            width = if (encoding.name().startsWith("UTF-16", true)) 2 else 1
            title = attribute("Title")?.takeIf { it.isNotBlank() } ?: title
            val metadata = bytes(40)
            checkChecksum(metadata, input.readInt().toLong() and 0xffffffffL)
            val numbers = ByteBuffer.wrap(metadata)
            val keyBlockCount = numbers.long.checkedSize(MAX_KEYS)
            val entryCount = numbers.long.checkedSize(MAX_KEYS)
            val infoSize = numbers.long.checkedSize(MAX_BLOCK)
            val infoCompressedSize = numbers.long.checkedSize(MAX_BLOCK)
            val keyBytes = numbers.long
            require(keyBytes >= 0 && keyBytes <= input.length() - input.filePointer) { "MDX 索引长度不正确" }
            var info = bytes(infoCompressedSize)
            if (encrypted == 2) info = decryptKeyInfo(info)
            val data = ByteBuffer.wrap(unpack(info, infoSize))
            val keyBlocks = ArrayList<KeyBlock>(keyBlockCount)
            repeat(keyBlockCount) {
                val count = data.long.checkedSize(MAX_KEYS)
                repeat(2) {
                    val length = data.short.toInt() and 0xffff
                    val skip = (length + 1) * width
                    require(skip <= data.remaining()) { "MDX 索引文本损坏" }
                    data.position(data.position() + skip)
                }
                keyBlocks += KeyBlock(count, data.long.checkedSize(MAX_BLOCK), data.long.checkedSize(MAX_BLOCK))
            }
            require(!data.hasRemaining() && keyBlocks.sumOf { it.compressedSize.toLong() } == keyBytes) { "MDX 索引长度不匹配" }
            val keys = ArrayList<Key>(entryCount)
            keyBlocks.forEachIndexed { index, block ->
                val decoded = unpack(bytes(block.compressedSize), block.size)
                val keyData = ByteBuffer.wrap(decoded)
                repeat(block.count) {
                    val offset = keyData.long
                    require(offset >= 0 && (keys.isEmpty() || offset >= keys.last().offset)) { "MDX 词条位置顺序不正确" }
                    val start = keyData.position()
                    var end = start
                    while (end + width <= decoded.size && (decoded[end] != 0.toByte() || (width == 2 && decoded[end + 1] != 0.toByte()))) end += width
                    require(end + width <= decoded.size) { "MDX 词头没有结束标记" }
                    keys += Key(String(decoded, start, end - start, encoding), offset)
                    keyData.position(end + width)
                }
                require(!keyData.hasRemaining()) { "MDX 词头块长度不匹配" }
                onProgress(index + 1, keyBlockCount)
            }
            require(keys.size == entryCount) { "MDX 词条数量不匹配" }
            val recordBlockCount = input.readLong().checkedSize(MAX_KEYS)
            require(input.readLong() == entryCount.toLong()) { "MDX 正文词条数量不匹配" }
            val recordInfoSize = input.readLong()
            val recordBytes = input.readLong()
            require(recordInfoSize == recordBlockCount * 16L) { "MDX 正文索引损坏" }
            val blockInfo = ByteBuffer.wrap(bytes(recordInfoSize.checkedSize(MAX_BLOCK)))
            var fileOffset = input.filePointer
            val recordStart = fileOffset
            var offset = 0L
            blocks.clear()
            repeat(recordBlockCount) {
                val compressed = blockInfo.long.checkedSize(MAX_BLOCK)
                val size = blockInfo.long.checkedSize(MAX_BLOCK)
                require(fileOffset + compressed <= input.length()) { "MDX 文件不完整" }
                blocks += RecordBlock(fileOffset, compressed, offset, size)
                fileOffset += compressed
                offset += size
            }
            require(fileOffset - recordStart == recordBytes) { "MDX 正文长度不匹配" }
            recordSize = offset
            require(keys.lastOrNull()?.offset?.let { it < recordSize } != false) { "MDX 词条超出正文范围" }
            cachedBlock = -1
            return keys
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    // Persist this small block table with the word index, so subsequent opens need no full key parsing.
    fun recordBlocks(): List<RecordBlock> = blocks.toList()
    fun charsetName(): String = encoding.name()
    fun restoreRecords(charset: String, records: List<RecordBlock>) {
        encoding = Charset.forName(charset)
        blocks.clear()
        blocks.addAll(records)
        recordSize = records.lastOrNull()?.let { it.start + it.size } ?: 0
    }

    fun readRecord(offset: Long, length: Long): String {
        require(offset >= 0 && length in 0..MAX_RECORD.toLong() && offset + length <= recordSize) { "词条正文长度异常" }
        val result = ByteArray(length.toInt())
        var copied = 0
        var position = offset
        var left = 0
        var right = blocks.lastIndex
        while (left <= right) {
            val mid = (left + right) ushr 1
            if (blocks[mid].start + blocks[mid].size <= offset) left = mid + 1 else right = mid - 1
        }
        var index = left
        while (copied < result.size) {
            val block = blocks[index]
            if (cachedBlock != index) {
                input.seek(block.fileOffset)
                cachedBytes = unpack(bytes(block.compressedSize), block.size)
                cachedBlock = index
            }
            val from = (position - block.start).toInt()
            val count = minOf(block.size - from, result.size - copied)
            require(count > 0) { "MDX 正文区间损坏" }
            cachedBytes.copyInto(result, copied, from, from + count)
            copied += count
            position += count
            index++
        }
        return result.toString(encoding).trimEnd('\u0000')
    }

    override fun close() = input.close()
    private fun bytes(size: Int) = ByteArray(size).also { input.readFully(it) }

    companion object {
        private const val MAX_KEYS = 2_000_000
        private const val MAX_BLOCK = 64 * 1024 * 1024
        private const val MAX_RECORD = 16 * 1024 * 1024
        fun normalize(word: String) = word.trim().lowercase(Locale.ROOT)
        private fun Long.checkedSize(max: Int): Int {
            require(this in 0..max.toLong()) { "词典数据块过大或文件损坏" }
            return toInt()
        }
        private fun Int.checkedSize(max: Int) = toLong().checkedSize(max)
        private fun checkChecksum(data: ByteArray, expected: Long) {
            require(Adler32().apply { update(data) }.value == expected) { "词典校验失败，文件可能不完整" }
        }
        private fun unpack(data: ByteArray, size: Int): ByteArray {
            require(data.size >= 8) { "压缩块不完整" }
            val compression = ByteBuffer.wrap(data, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int
            val expected = ByteBuffer.wrap(data, 4, 4).int.toLong() and 0xffffffffL
            val result = when (compression) {
                0 -> data.copyOfRange(8, data.size)
                2 -> {
                    val inflater = Inflater()
                    try {
                        inflater.setInput(data, 8, data.size - 8)
                        val out = ByteArray(size)
                        var count = 0
                        while (!inflater.finished() && count < size) {
                            val read = inflater.inflate(out, count, size - count)
                            require(read > 0) { "无法解压词典数据块" }
                            count += read
                        }
                        require(count == size && inflater.finished()) { "词典解压长度不匹配" }
                        out
                    } finally { inflater.end() }
                }
                1 -> error("这本词典采用 LZO 压缩，当前版本暂不支持")
                else -> error("不支持的词典压缩方式：$compression")
            }
            require(result.size == size) { "词典数据块长度不匹配" }
            checkChecksum(result, expected)
            return result
        }
        private fun decryptKeyInfo(data: ByteArray): ByteArray {
            require(data.size >= 8)
            val seed = data.copyOfRange(4, 8) + byteArrayOf(0x95.toByte(), 0x36, 0, 0)
            val digest = RIPEMD128Digest()
            digest.update(seed, 0, seed.size)
            val key = ByteArray(16)
            digest.doFinal(key, 0)
            val result = data.copyOf()
            var previous = 0x36
            for (i in 8 until data.size) {
                val value = data[i].toInt() and 0xff
                result[i] = (((value ushr 4) or (value shl 4)) xor previous xor ((i - 8) and 0xff) xor (key[(i - 8) % 16].toInt() and 0xff)).toByte()
                previous = value
            }
            return result
        }
    }
}
