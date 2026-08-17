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

    /** 第一步：解析 EPUB 到本地（不落库）。返回结果含自动识别的书名，供导入确认对话框预填 */
    suspend fun prepareImport(uri: Uri): ImportedBook = withContext(Dispatchers.IO) {
        parser.import(uri)
    }

    /** 第二步：以（可编辑后的）书名落库为书架书籍 */
    suspend fun commitImport(book: ImportedBook, title: String): BookEntity = withContext(Dispatchers.IO) {
        val spine = JSONArray()
        book.chapters.forEach { ch ->
            spine.put(JSONObject().put("file", ch.file).put("title", ch.title))
        }
        val coverRel = book.cover?.let { it.absolutePath.removePrefix(book.dir.absolutePath).trimStart('/') }
        val entity = BookEntity(
            title = title.trim().ifBlank { book.title },
            author = book.author,
            dirPath = book.dir.absolutePath,
            coverPath = coverRel,
            spineJson = spine.toString(),
        )
        db.bookDao().insert(entity)
        entity
    }

    /** 取消导入：清理已解压但未落库的临时书籍目录 */
    suspend fun cancelImport(book: ImportedBook) = withContext(Dispatchers.IO) {
        runCatching { File(book.dir.absolutePath).deleteRecursively() }
    }

    /** 旧版一步式导入（自动书名，直接落库） */
    suspend fun importEpub(uri: Uri): BookEntity = withContext(Dispatchers.IO) {
        commitImport(parser.import(uri), "")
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