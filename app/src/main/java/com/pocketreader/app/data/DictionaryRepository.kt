package com.pocketreader.app.data

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.pocketreader.app.data.db.AppDatabase
import com.pocketreader.app.data.db.DictEntry
import com.pocketreader.app.data.db.DictMeta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

data class LookupHit(val meta: DictMeta, val entry: DictEntry)

/** 词典仓库：查词（精确→词形还原）+ 导入（TSV / StarDict） */
class DictionaryRepository(private val db: AppDatabase, private val context: Context) {

    fun observeMetas(): Flow<List<DictMeta>> = db.dictDao().observeMetas()

    suspend fun metas(): List<DictMeta> = db.dictDao().metas()

    suspend fun delete(meta: DictMeta) = withContext(Dispatchers.IO) {
        db.dictDao().deleteMeta(meta.id)
        db.dictDao().deleteEntries(meta.id)
    }

    /**
     * 查词：依次尝试 原文小写 / 首字母大写 / 常用词形还原，
     * 按词典导入顺序返回第一命中。
     */
    suspend fun lookup(word: String): LookupHit? {
        val clean = word.trim().trimEnd('.', ',', ';', ':', '!', '?', '…', '，', '。', '！', '？')
        if (clean.isEmpty()) return null
        val lower = clean.lowercase()
        val keys = buildList {
            add(lower)
            add(lower.replaceFirstChar { it.uppercase() })
            addAll(WordStemmer.candidates(lower))
        }.distinct()
        val ordered = db.dictDao().metas()
        if (ordered.isEmpty()) return null
        for (key in keys) {
            for (meta in ordered) {
                db.dictDao().lookup(meta.id, key)?.let { return LookupHit(meta, it) }
            }
        }
        return null
    }

    /**
     * 导入 TSV 文本词典：每行 “单词<Tab>释义”，# 开头为注释行。
     * onProgress 回调导入条数（在 IO 线程）。
     */
    suspend fun importTsv(uri: Uri, name: String, onProgress: (Int) -> Unit) =
        withContext(Dispatchers.IO) {
            val metaId = db.dictDao().insertMeta(DictMeta(name = name, format = "tsv"))
            var count = 0
            val batch = ArrayList<DictEntry>(1000)
            val reader = BufferedReader(
                InputStreamReader(context.contentResolver.openInputStream(uri)!!, StandardCharsets.UTF_8)
            )
            try {
                for (line in reader.lineSequence()) {
                    if (line.isBlank() || line.startsWith("#")) continue
                    val tab = line.indexOf('\t')
                    if (tab <= 0) continue
                    val word = line.substring(0, tab).trim()
                    val def = line.substring(tab + 1).trim()
                    if (word.isEmpty() || def.isEmpty()) continue
                    batch.add(DictEntry(metaId, word.lowercase(), def, word))
                    if (batch.size >= 1000) {
                        db.dictDao().insertEntries(batch.toList())
                        count += batch.size
                        batch.clear()
                        onProgress(count)
                    }
                }
                if (batch.isNotEmpty()) {
                    db.dictDao().insertEntries(batch)
                    count += batch.size
                }
                db.dictDao().setEntryCount(metaId, count)
                onProgress(count)
            } finally {
                reader.close()
            }
        }

    /**
     * 导入 StarDict 词典目录（须含 .ifo + .idx + .dict/.dict.dz）。
     * onProgress(done, total)。
     */
    suspend fun importStarDict(uri: Uri, name: String, onProgress: (Int, Int) -> Unit) =
        withContext(Dispatchers.IO) {
            val tree = DocumentFile.fromTreeUri(context, uri)
                ?: throw IllegalArgumentException("无法访问所选目录")
            val files = mutableListOf<Pair<String, Uri>>()
            tree.listFiles()?.forEach { f ->
                if (f.isFile && f.name != null) files.add(f.name!! to f.uri)
            }
            val ifo = files.firstOrNull { it.first.endsWith(".ifo", ignoreCase = true) }
                ?: throw IllegalArgumentException("目录中未找到 .ifo 文件")
            val idx = files.firstOrNull { it.first.endsWith(".idx", ignoreCase = true) || it.first.endsWith(".idx.dz", ignoreCase = true) }
                ?: throw IllegalArgumentException("目录中未找到 .idx 文件")
            val dict = files.firstOrNull { it.first.endsWith(".dict", ignoreCase = true) || it.first.endsWith(".dict.dz", ignoreCase = true) }
                ?: throw IllegalArgumentException("目录中未找到 .dict 文件")

            val info = open(ifo.second).use { StarDictParser.parseInfo(it) }
            val entries = open(idx.second).use { StarDictParser.parseIdx(it) }
            val dictBytes = open(dict.second).use { it.readBytes() }
            val dictData = StarDictParser.openDict(dictBytes, dict.first.endsWith(".dz", ignoreCase = true))

            val total = if (info.wordCount > 0) info.wordCount else entries.size
            val metaId = db.dictDao().insertMeta(DictMeta(name = name, format = "stardict"))
            try {
                var count = 0
                val batch = ArrayList<DictEntry>(1000)
                for (e in entries) {
                    val def = StarDictParser.readDefinition(dictData, e.offset, e.size, info.sameTypeSequence)
                        ?: continue
                    batch.add(DictEntry(metaId, e.word.lowercase(), def, e.word))
                    if (batch.size >= 1000) {
                        db.dictDao().insertEntries(batch.toList())
                        count += batch.size
                        batch.clear()
                        onProgress(count, total)
                    }
                }
                if (batch.isNotEmpty()) {
                    db.dictDao().insertEntries(batch)
                    count += batch.size
                }
                db.dictDao().setEntryCount(metaId, count)
                onProgress(count, total)
            } finally {
                dictData.close()
            }
        }

    private fun open(uri: Uri) =
        context.contentResolver.openInputStream(uri) ?: throw IllegalArgumentException("无法读取文件")

    /** 常用词形还原：尝试去掉常见后缀并补回可能的 e */
    object WordStemmer {
        private val RULES = listOf(
            "ies" to "y",
            "es" to "",
            "s" to "",
            "ing" to "",
            "ed" to "",
            "d" to "",
            "er" to "",
            "est" to "",
        )

        fun candidates(word: String): List<String> {
            val out = ArrayList<String>()
            for ((suffix, repl) in RULES) {
                if (word.endsWith(suffix) && word.length > suffix.length + 1) {
                    val stem = word.dropLast(suffix.length)
                    val base = stem + repl
                    if (base != word) out.add(base)
                    // taking→take、hoped→hope、larger→large
                    if (repl.isEmpty() && suffix in listOf("ing", "ed", "er", "est") && stem.isNotEmpty()) {
                        out.add(stem + "e")
                    }
                }
            }
            return out.distinct()
        }
    }
}