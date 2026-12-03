package com.dayword.dictionary

import org.junit.Assert.*
import org.junit.Test
import org.junit.Assume.assumeTrue
import java.io.File
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.zip.Adler32
import java.util.zip.DeflaterOutputStream

class MdxReaderTest {
    @Test fun suppliedDictionaryIntegration() {
        val path = System.getenv("DAYWORD_MDX_FIXTURE").orEmpty()
        assumeTrue(path.isNotBlank())
        MdxReader(File(path)).use { reader ->
            val keys = reader.readIndex()
            assertTrue(keys.size > 100_000)
            println("Imported ${keys.size} keys; ${reader.recordBlocks().size} blocks; title=${reader.title}")
            for (word in listOf("apple", "encounter", "hello", "run", "dictionary")) {
                var i = keys.indexOfFirst { it.word == word }
                assertTrue("Missing $word", i >= 0)
                var html = ""
                repeat(12) {
                    val end = keys.drop(i + 1).firstOrNull { it.offset > keys[i].offset }?.offset ?: reader.recordSize
                    html = reader.readRecord(keys[i].offset, end - keys[i].offset)
                    if (html.startsWith("@@@LINK=")) {
                        val target = html.removePrefix("@@@LINK=").trim()
                        i = keys.indexOfFirst { it.word == target }
                        assertTrue("Missing alias target $target", i >= 0)
                    }
                }
                assertTrue("Empty $word", html.isNotBlank())
                assertTrue("No HTML for $word", '<' in html)
                println("$word: ${html.length} characters; Chinese=${html.any { it in '\u4e00'..'\u9fff' }}")
            }
            assertTrue(keys.filter { it.word.startsWith("enc") }.size > 5)
            // Exercise every record block, including cross-block entries and encoding.
            keys.forEachIndexed { index, key ->
                val end = keys.getOrNull(index + 1)?.offset ?: reader.recordSize
                if (end > key.offset) reader.readRecord(key.offset, end - key.offset)
            }
            println("All record blocks decoded and checksum-verified")
        }
    }

    @Test fun readsCompressedAndRawBlocksIncludingCrossBlockEntry() {
        for (compressed in listOf(false, true)) {
            val file = fixture(compressed)
            try {
                MdxReader(file).use { reader ->
                    val keys = reader.readIndex()
                    assertEquals(listOf("apple", "apply"), keys.map { it.word })
                    assertEquals("<b>苹果</b>", reader.readRecord(0, keys[1].offset))
                    assertEquals("@@@LINK=apple", reader.readRecord(keys[1].offset, reader.recordSize - keys[1].offset))
                    MdxReader(file).use { reopened ->
                        reopened.restoreRecords(reader.charsetName(), reader.recordBlocks())
                        assertEquals("<b>苹果</b>", reopened.readRecord(0, keys[1].offset))
                    }
                }
            } finally { file.delete() }
        }
    }

    @Test fun rejectsTruncatedFile() {
        val file = fixture(true)
        try {
            java.io.RandomAccessFile(file, "rw").use { it.setLength(it.length() - 4) }
            assertThrows(Exception::class.java) { MdxReader(file).use { it.readIndex() } }
        } finally { file.delete() }
    }

    @Test fun rejectsCorruptedHeader() {
        val file = fixture(true)
        try {
            java.io.RandomAccessFile(file, "rw").use { it.seek(5); it.writeByte(7) }
            assertThrows(IllegalArgumentException::class.java) { MdxReader(file).use { it.readIndex() } }
        } finally { file.delete() }
    }

    private fun fixture(compressed: Boolean): File {
        fun binary(write: DataOutputStream.() -> Unit): ByteArray = ByteArrayOutputStream().also { out -> DataOutputStream(out).use(write) }.toByteArray()
        fun checksum(bytes: ByteArray) = Adler32().apply { update(bytes) }.value.toInt()
        fun packed(bytes: ByteArray): ByteArray = binary {
            writeInt(if (compressed) 0x02000000 else 0)
            writeInt(checksum(bytes))
            write(if (compressed) ByteArrayOutputStream().also { out -> DeflaterOutputStream(out).use { it.write(bytes) } }.toByteArray() else bytes)
        }
        val definition = "<b>苹果</b>".toByteArray()
        val allRecords = definition + "@@@LINK=apple".toByteArray()
        val keys = binary { writeLong(0); write("apple\u0000".toByteArray()); writeLong(definition.size.toLong()); write("apply\u0000".toByteArray()) }
        val keyBlock = packed(keys)
        val info = binary {
            writeLong(2)
            writeShort(5); write("apple\u0000".toByteArray())
            writeShort(5); write("apply\u0000".toByteArray())
            writeLong(keyBlock.size.toLong()); writeLong(keys.size.toLong())
        }
        val packedInfo = packed(info)
        val header = "<Dictionary GeneratedByEngineVersion=\"2.0\" Encoding=\"UTF-8\" Encrypted=\"No\" Title=\"Test\"/>\u0000".toByteArray(Charsets.UTF_16LE)
        val records = listOf(allRecords.copyOfRange(0, 7), allRecords.copyOfRange(7, allRecords.size))
        val packedRecords = records.map(::packed)
        val bytes = binary {
            writeInt(header.size); write(header); writeInt(Integer.reverseBytes(checksum(header)))
            val meta = binary { writeLong(1); writeLong(2); writeLong(info.size.toLong()); writeLong(packedInfo.size.toLong()); writeLong(keyBlock.size.toLong()) }
            write(meta); writeInt(checksum(meta)); write(packedInfo); write(keyBlock)
            writeLong(2); writeLong(2); writeLong(32); writeLong(packedRecords.sumOf { it.size.toLong() })
            records.forEachIndexed { i, record -> writeLong(packedRecords[i].size.toLong()); writeLong(record.size.toLong()) }
            packedRecords.forEach { write(it) }
        }
        return File.createTempFile("dayword-test", ".mdx").apply { writeBytes(bytes) }
    }
}
