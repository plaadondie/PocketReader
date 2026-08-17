package com.pocketreader.app.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/** 已导入的书籍 */
@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val author: String,
    /** 书籍解压目录（filesDir/books/...） */
    val dirPath: String,
    /** 封面相对路径（相对 dirPath），可为 null */
    val coverPath: String?,
    /** 章节目录 JSON：[{file, title}, ...]，file 为相对路径 */
    val spineJson: String,
    val addedAt: Long = System.currentTimeMillis(),
    /** 阅读进度：上次章节下标 */
    var lastChapter: Int = 0,
    /** 阅读进度：上次滚动百分比 0-100（兼容旧数据） */
    var lastPercent: Int = 0,
    /** 阅读进度：上次绝对滚动像素（精确到段落级） */
    var lastScrollY: Int = 0,
)

/** 词典元信息 */
@Entity(tableName = "dict_meta")
data class DictMeta(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** tsv / stardict */
    val format: String,
    var entryCount: Int = 0,
    val importedAt: Long = System.currentTimeMillis(),
    val fileSize: Long = 0,
)

/** 词典词条（word 一律小写存储，便于不区分大小写查词） */
@Entity(
    tableName = "dict_entry",
    primaryKeys = ["sourceId", "word"],
    indices = [androidx.room.Index(value = ["sourceId"])],
)
data class DictEntry(
    val sourceId: Long,
    val word: String,
    val definition: String,
    /** 词典中的原始词形 */
    val original: String,
)