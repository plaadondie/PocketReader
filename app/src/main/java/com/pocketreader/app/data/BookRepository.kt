package com.pocketreader.app.data

import android.content.Context
import android.net.Uri
import com.pocketreader.app.data.db.AppDatabase
import com.pocketreader.app.data.db.BookEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class BookRepository(private val db: AppDatabase, private val context: Context) {

    private val parser = EpubParser(context)

    fun observeAll(): Flow<List<BookEntity>> = db.bookDao().observeAll()

    suspend fun byId(id: Long): BookEntity? = db.bookDao().byId(id)

    /** 导入 EPUB：解析 → 落库（含章节 JSON 与封面相对路径） */
    suspend fun importEpub(uri: Uri): BookEntity = withContext(Dispatchers.IO) {
        val b = parser.import(uri)
        val spine = JSONArray()
        b.chapters.forEach { ch ->
            spine.put(JSONObject().put("file", ch.file).put("title", ch.title))
        }
        val coverRel = b.cover?.let { it.absolutePath.removePrefix(b.dir.absolutePath).trimStart('/') }
        val entity = BookEntity(
            title = b.title,
            author = b.author,
            dirPath = b.dir.absolutePath,
            coverPath = coverRel,
            spineJson = spine.toString(),
        )
        db.bookDao().insert(entity)
        entity
    }

    fun chapters(book: BookEntity): List<ChapterRef> {
        val arr = JSONArray(book.spineJson)
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            ChapterRef(o.getString("file"), o.optString("title").ifBlank { "第 ${i + 1} 章" })
        }
    }

    fun chapterFile(book: BookEntity, ref: ChapterRef): File = File(book.dirPath, ref.file)

    fun coverFile(book: BookEntity): File? =
        book.coverPath?.let { File(book.dirPath, it) }?.takeIf { it.exists() }

    suspend fun saveProgress(bookId: Long, chapter: Int, percent: Int, scrollY: Int) {
        db.bookDao().saveProgress(bookId, chapter, percent.coerceIn(0, 100), scrollY.coerceAtLeast(0))
    }

    suspend fun delete(book: BookEntity) = withContext(Dispatchers.IO) {
        db.bookDao().delete(book.id)
        runCatching { File(book.dirPath).deleteRecursively() }
    }
}