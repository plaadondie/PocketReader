package com.pocketreader.app.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.util.Arrays
import java.util.zip.InflaterInputStream

/**
 * 极简 StarDict 词典解析器（.ifo + .idx + .dict 或 .dict.dz）。
 *
 * 参考 http://code.google.com/p/babiloo/wiki/StarDict_format ：
 * - .ifo：key=value 元信息
 * - .idx：word\0 + offset(4B大端) + size(4B大端) 循环
 * - .dict：按 offset/size 取数据；sametypesequence 指示字段类型，
 *   定长/变长文本字段间以 \0 分隔；.dict.dz 为整体 zlib 压缩
 */
object StarDictParser {

    data class Info(val version: String = "", val wordCount: Int = 0, val sameTypeSequence: String = "")

    data class IdxEntry(val word: String, val offset: Int, val size: Int)

    fun parseInfo(input: InputStream): Info {
        val text = input.readBytes().toString(Charsets.UTF_8)
        var version = ""
        var wordCount = 0
        var sts = ""
        text.lineSequence().forEach { line ->
            val eq = line.indexOf('=')
            if (eq > 0) {
                val key = line.substring(0, eq).trim()
                val value = line.substring(eq + 1).trim()
                when (key) {
                    "version" -> version = value
                    "wordcount" -> wordCount = value.toIntOrNull() ?: 0
                    "sametypesequence" -> sts = value
                }
            }
        }
        return Info(version, wordCount, sts)
    }

    fun parseIdx(input: InputStream): List<IdxEntry> {
        val data = input.readBytes()
        val out = ArrayList<IdxEntry>()
        var i = 0
        while (i < data.size) {
            val start = i
            while (i < data.size && data[i] != 0.toByte()) i++
            if (i >= data.size) break
            val word = String(data, start, i - start, Charsets.UTF_8)
            if (i + 8 >= data.size) break // 尾部不足 8 字节视为 padding
            val offset = readIntBE(data, i + 1)
            val size = readIntBE(data, i + 5)
            if (word.isNotBlank()) out.add(IdxEntry(word, offset, size))
            i += 9
        }
        return out
    }

    private fun readIntBE(data: ByteArray, at: Int): Int =
        ((data[at].toInt() and 0xFF) shl 24) or
            ((data[at + 1].toInt() and 0xFF) shl 16) or
            ((data[at + 2].toInt() and 0xFF) shl 8) or
            (data[at + 3].toInt() and 0xFF)

    // ---------------------------------------------------------------- dict 数据源

    interface DictData {
        fun read(offset: Int, size: Int): ByteArray
        fun close() {}
    }

    /** dz（zlib 整体压缩）→ 解压进内存（词典一般 <150MB，可接受） */
    private class MemoryDict(private val data: ByteArray) : DictData {
        override fun read(offset: Int, size: Int): ByteArray =
            if (offset >= 0 && size > 0 && offset + size <= data.size)
                Arrays.copyOfRange(data, offset, offset + size)
            else ByteArray(0)
    }

    /** 明文 .dict → 缓存文件 + RandomAccessFile 随机读取（省内存） */
    private class FileDict(private val file: File) : DictData {
        private val raf = RandomAccessFile(file, "r")
        override fun read(offset: Int, size: Int): ByteArray = try {
            raf.seek(offset.toLong())
            val b = ByteArray(size)
            raf.readFully(b)
            b
        } catch (_: Exception) {
            ByteArray(0)
        }

        override fun close() {
            runCatching { raf.close() }
            runCatching { file.delete() }
        }
    }

    fun openDict(bytes: ByteArray, compressed: Boolean): DictData =
        if (compressed) {
            MemoryDict(inflate(bytes))
        } else {
            val f = File.createTempFile("dict", ".tmp")
            f.writeBytes(bytes)
            FileDict(f)
        }

    private fun inflate(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(bytes.size * 2)
        InflaterInputStream(ByteArrayInputStream(bytes)).use { it.copyTo(out) }
        return out.toByteArray()
    }

    // ---------------------------------------------------------------- 释义

    /**
     * 按 sametypesequence 拆分一条释义；音标类字段（t/y/k）单独呈现，
     * 图片/音频类（i/p/w/W/r）丢弃，其余文本字段拼接为释义。
     */
    fun readDefinition(data: DictData, offset: Int, size: Int, sameTypeSequence: String): String? {
        val slice = data.read(offset, size)
        if (slice.isEmpty()) return null

        if (sameTypeSequence.isBlank()) {
            return String(slice, Charsets.UTF_8).trim().takeIf { it.isNotEmpty() }
        }

        var pos = 0
        val parts = ArrayList<String>()
        var phonetic = ""
        for (ch in sameTypeSequence) {
            if (pos >= slice.size) break
            val start = pos
            while (pos < slice.size && slice[pos] != 0.toByte()) pos++
            val field = String(slice, start, pos - start, Charsets.UTF_8).trim()
            if (pos < slice.size) pos++ // 跳过 NUL
            when (ch) {
                't', 'y', 'k' -> phonetic = field
                'i', 'p', 'w', 'W', 'r' -> Unit // 图片 / 音频 / 资源
                else -> if (field.isNotEmpty()) parts.add(field)
            }
        }
        val meaning = parts.joinToString("\n")
        return buildString {
            if (phonetic.isNotEmpty()) append('/').append(phonetic).append('/').append('\n')
            append(meaning)
        }.trim().takeIf { it.isNotEmpty() }
    }
}