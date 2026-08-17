package com.pocketreader.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {

    @Query("SELECT * FROM books ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE id = :id")
    suspend fun byId(id: Long): BookEntity?

    @Insert
    suspend fun insert(book: BookEntity): Long

    @Query("DELETE FROM books WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE books SET lastChapter = :chapter, lastPercent = :percent, lastScrollY = :scrollY WHERE id = :id")
    suspend fun saveProgress(id: Long, chapter: Int, percent: Int, scrollY: Int)
}

@Dao
interface DictDao {

    @Query("SELECT * FROM dict_meta ORDER BY importedAt ASC")
    fun observeMetas(): Flow<List<DictMeta>>

    @Query("SELECT * FROM dict_meta ORDER BY importedAt ASC")
    suspend fun metas(): List<DictMeta>

    @Insert
    suspend fun insertMeta(meta: DictMeta): Long

    @Query("DELETE FROM dict_meta WHERE id = :id")
    suspend fun deleteMeta(id: Long)

    @Query("DELETE FROM dict_entry WHERE sourceId = :sourceId")
    suspend fun deleteEntries(sourceId: Long)

    @Query("UPDATE dict_meta SET entryCount = :count WHERE id = :id")
    suspend fun setEntryCount(id: Long, count: Int)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntries(entries: List<DictEntry>)

    @Query("SELECT * FROM dict_entry WHERE sourceId = :sourceId AND word = :word LIMIT 1")
    suspend fun lookup(sourceId: Long, word: String): DictEntry?
}