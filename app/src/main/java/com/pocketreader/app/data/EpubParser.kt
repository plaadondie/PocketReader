package com.pocketreader.app.data

import android.content.Context
import android.net.Uri
import android.util.Log
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.io.PushbackInputStream
import java.nio.charset.Charset
import java.util.zip.ZipInputStream

/** 章节引用：file 为 EPUB 内相对路径，title 为目录标题（可为空） */
data class ChapterRef(val file: String, val title: String)

/** 解析结果 */
data class ImportedBook(
    val title: String,
    val author: String,
    val dir: File,
    val cover: File?,
    val chapters: List<ChapterRef>,
)

class EpubImportException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * EPUB 解析器：解压 → 定位 OPF（container.xml）→ 解析清单/脊柱 →
 * 提取封面与目录 → 向每章 HTML 注入阅读样式与取词脚本（一次性写入磁盘）。
 *
 * 之后 WebView 直接加载注入后的章节文件，无需依赖任何 EPUB 第三方库。
 */
class EpubParser(private val context: Context) {

    companion object { private const val TAG = "PocketReader" }

    private data class ManItem(val path: String, val mediaType: String)

    private data class OpfData(
        val title: String,
        val author: String,
        val manifest: LinkedHashMap<String, ManItem>,
        val spine: List<String>,
        val coverId: String?,
    )

    fun import(uri: Uri): ImportedBook {
        val booksDir = File(context.filesDir, "books").apply { mkdirs() }
        val bookDir = File(booksDir, "book_${System.currentTimeMillis()}").apply { mkdirs() }
        // 防止书籍图片进入系统相册
        runCatching { File(bookDir, ".nomedia").writeBytes(ByteArray(0)) }

        val tmp = File(context.cacheDir, "import_${System.currentTimeMillis()}.epub")
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { out -> input.copyTo(out) }
            } ?: throw EpubImportException("无法读取所选文件")
            Log.i(TAG, "import: copied ${tmp.length()} bytes")

            unzip(tmp, bookDir)
            Log.i(TAG, "import: unzip ok -> ${bookDir.absolutePath}")

            val containerFile = File(bookDir, "META-INF/container.xml")
            if (!containerFile.exists()) throw EpubImportException("不是有效的 EPUB：缺少 META-INF/container.xml")

            val opf = resolveOpf(bookDir, containerFile)
            Log.i(TAG, "import: container ok -> opf=${opf.name}")
            val opfData = parseOpf(opf, bookDir)
            Log.i(TAG, "import: opf ok -> title=${opfData.title} manifest=${opfData.manifest.size} spine=${opfData.spine.size} coverId=${opfData.coverId}")
            val ncxTitles = parseNcxTitles(opfData.manifest)

            val chapters = opfData.spine.mapNotNull { id ->
                val item = opfData.manifest[id] ?: return@mapNotNull null
                val isHtml = item.mediaType.contains("html", ignoreCase = true) ||
                    item.path.endsWith(".html") || item.path.endsWith(".htm") || item.path.endsWith(".xhtml")
                if (!isHtml) return@mapNotNull null
                val rel = item.path.removePrefix(bookDir.absolutePath).trimStart('/')
                ChapterRef(rel, ncxTitles[item.path] ?: "")
            }
            if (chapters.isEmpty()) throw EpubImportException("EPUB 中没有可读的 HTML 章节")
            Log.i(TAG, "import: chapters=${chapters.size}")

            // 向每章注入阅读样式与取词脚本
            val css = loadAsset("reader/reader.css")
            val js = loadAsset("reader/reader.js")
            var injectedCount = 0
            chapters.forEach { ch ->
                val f = File(bookDir, ch.file)
                if (f.exists()) {
                    val injected = injectAssets(f.readBytes(), css, js)
                    f.writeBytes(injected)
                    injectedCount++
                }
            }
            Log.i(TAG, "import: injected $injectedCount / ${chapters.size} chapters")

            val cover = opfData.coverId?.let { opfData.manifest[it] }
                ?.let { File(it.path) }?.takeIf { it.exists() }
            val fallbackTitle = queryDisplayName(uri)
            val finalTitle = opfData.title.ifBlank { fallbackTitle }
            Log.i(TAG, "import: DONE title=$finalTitle (meta='${opfData.title}' file='$fallbackTitle') cover=${cover?.name}")

            return ImportedBook(
                title = finalTitle,
                author = opfData.author,
                dir = bookDir,
                cover = cover,
                chapters = chapters,
            )
        } finally {
            tmp.delete()
        }
    }

    // ---------------------------------------------------------------- 解压

    /** 从 ContentResolver 查询文件显示名（去除扩展名；失败回退"未命名书籍"） */
    private fun queryDisplayName(uri: Uri): String {
        val name = runCatching {
            context.contentResolver.query(
                uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                null, null, null,
            )?.use { c ->
                if (c.moveToFirst()) c.getString(0).orEmpty() else ""
            }.orEmpty()
        }.getOrDefault("")
        val base = name.substringBeforeLast('.', name).ifBlank { "未命名书籍" }
        return base
    }

    private fun unzip(zip: File, dest: File) {
        ZipInputStream(zip.inputStream().buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val name = safeName(entry.name)
                if (name != null && !entry.isDirectory) {
                    val target = File(dest, name)
                    if (target.path.startsWith(dest.absolutePath)) {
                        target.parentFile?.mkdirs()
                        target.outputStream().use { out -> zis.copyTo(out) }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
    }

    /** 清洗压缩包内路径：防目录穿越、URL 解码、统一分隔符 */
    private fun safeName(name: String): String? {
        var p = name.replace('\\', '/')
        p = Uri.decode(p)
        while (p.startsWith("/")) p = p.removePrefix("/")
        val parts = p.split('/')
        if (parts.any { it == ".." }) return null
        if (parts.all { it.isBlank() }) return null
        return parts.joinToString("/")
    }

    // ---------------------------------------------------------------- OPF

    private fun resolveOpf(bookDir: File, containerFile: File): File {
        val parser = try {
            newParser(containerFile.inputStream())
        } catch (e: EpubImportException) {
            throw EpubImportException("解析 container.xml 失败（${containerFile.name}）：${e.message}", e)
        }
        var rootfile: String? = null
        var event = parser.eventType
        try {
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.name == "rootfile") {
                    rootfile = parser.getAttributeValue(null, "full-path")
                    break
                }
                event = parser.next()
            }
        } catch (e: XmlPullParserException) {
            throw EpubImportException("解析 container.xml 失败（${containerFile.name}）：${e.message}", e)
        }
        val rf = rootfile ?: throw EpubImportException("container.xml 缺少 rootfile")
        // OCF 规范：full-path 相对 EPUB 压缩包根目录（bookDir）。
        // 个别生成工具会把 full-path 写成相对 META-INF 的路径，兜底兼容。
        val f = buildList {
            if (rf.startsWith("/")) add(File(bookDir, rf.trimStart('/')))
            else add(File(bookDir, rf))
            add(File(containerFile.parentFile ?: bookDir, rf))
        }.firstOrNull { it.exists() }
            ?: throw EpubImportException("找不到 OPF：$rf（EPUB 结构异常或文件损坏）")
        return f
    }

    private fun parseOpf(opfFile: File, bookRoot: File): OpfData {
        val parser = try {
            newParser(opfFile.inputStream())
        } catch (e: EpubImportException) {
            throw EpubImportException("解析 OPF 失败（${opfFile.name}）：${e.message}", e)
        }
        val dcNs = "http://purl.org/dc/elements/1.1/"
        var title = ""
        var author = ""
        val manifest = LinkedHashMap<String, ManItem>()
        val spine = ArrayList<String>()
        var coverId: String? = null
        val opfDir = opfFile.parentFile ?: bookRoot

        var event = parser.eventType
        try {
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    when (parser.name) {
                        "title" -> if (parser.namespace == dcNs && title.isBlank()) title = readText(parser)
                        "creator" -> if (parser.namespace == dcNs && author.isBlank()) author = readText(parser)
                        "item" -> {
                            val id = parser.getAttributeValue(null, "id") ?: ""
                            val href = parser.getAttributeValue(null, "href") ?: ""
                            val mediaType = parser.getAttributeValue(null, "media-type") ?: ""
                            val props = parser.getAttributeValue(null, "properties") ?: ""
                            val path = resolveHref(opfDir, href, bookRoot)
                            manifest[id] = ManItem(path, mediaType)
                            if (props.split(' ').any { it == "cover-image" }) coverId = id
                        }
                        "itemref" -> parser.getAttributeValue(null, "idref")?.let { spine.add(it) }
                    }
                }
                event = parser.next()
            }
        } catch (e: XmlPullParserException) {
            throw EpubImportException("解析 OPF 失败（${opfFile.name}）：${e.message}", e)
        }
        // 兜底：无 properties 标记时按 id 命名习惯找封面
        if (coverId == null) {
            coverId = manifest.keys.firstOrNull { it.equals("cover-image", ignoreCase = true) }
        }
        return OpfData(title, author, manifest, spine, coverId)
    }

    private fun resolveHref(opfDir: File, href: String, bookRoot: File): String {
        val decoded = Uri.decode(href)
        val f = if (decoded.startsWith("/")) File(bookRoot, decoded.trimStart('/'))
        else File(opfDir, decoded)
        return f.absolutePath
    }

    // ---------------------------------------------------------------- NCX 目录

    private fun parseNcxTitles(manifest: Map<String, ManItem>): Map<String, String> {
        val ncx = manifest.values.firstOrNull {
            it.mediaType == "application/x-dtbncx+xml" || it.path.endsWith(".ncx")
        } ?: return emptyMap()
        val file = File(ncx.path)
        if (!file.exists()) return emptyMap()

        val out = LinkedHashMap<String, String>()
        try {
            val parser = newParser(file.inputStream())
            var pendingLabel: String? = null
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    when (parser.name) {
                        "text" -> pendingLabel = readText(parser).trim().ifBlank { null }
                        "content" -> {
                            val src = parser.getAttributeValue(null, "src") ?: ""
                            if (src.isNotBlank()) {
                                val path = resolveHref(file.parentFile ?: File("."), src, file.parentFile ?: File("."))
                                out.putIfAbsent(path, pendingLabel ?: "")
                            }
                        }
                    }
                }
                event = parser.next()
            }
        } catch (_: Exception) {
            // 目录解析失败不致命
        }
        return out
    }

    // ---------------------------------------------------------------- 注入

    private fun loadAsset(name: String): String =
        context.assets.open(name).use { it.readBytes().toString(Charsets.UTF_8) }

    /**
     * 剥离书籍自带样式，保证任何 EPUB 换肤（羊皮纸/夜间）都无白边残留：
     * 1) 移除 `<link rel="stylesheet">` 样式表引用（含 type=text/css、href 以 .css 结尾）
     * 2) 移除 `<style>…</style>` 块
     * 3) 清掉内联 style 属性中的背景声明与背景色（background/background-color/background-image 等）
     * 4) 移除标的 HTML 老式背景属性（bgcolor / background）
     *
     * 仅作用于章节 HTML 的样式面；正文文本、图片、脚本均原样保留。
     * 注入的 reader.css/reader.js 是唯一合法样式源，v1.0.9 的运行时横向清零仍作兜底。
     */
    private fun stripBookStyles(html: String): String {
        // 1) <style>…</style> 块（不区分大小写、跨行匹配到第一个 </style>）
        var out = html.replace(
            Regex("<style\\b[^>]*>[\\s\\S]*?</style\\s*>", RegexOption.IGNORE_CASE),
            "",
        )
        // 2) <link rel="stylesheet"> 样式表引用（保留非样式 link，如 favicon）
        out = out.replace(Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE)) { m ->
            val tag = m.value
            val lower = tag.lowercase()
            val isStylesheet = lower.contains("stylesheet") ||
                lower.contains("type=\"text/css\"") || lower.contains("type='text/css'") ||
                Regex("href\\s*=\\s*[\"'][^\"']*\\.css[\"']").containsMatchIn(lower)
            if (isStylesheet) "" else tag
        }
        // 3) 内联 style 属性：剔除背景相关声明（保留其余排版声明，如 text-align/margin）
        out = out.replace(Regex("style\\s*=\\s*(\"[^\"]*\"|'[^']*')", RegexOption.IGNORE_CASE)) { m ->
            val raw = m.value
            val eq = raw.indexOf('=')
            val value = raw.substring(eq + 1).trim()
            val quote = value.firstOrNull()?.toString() ?: return@replace raw
            val body = value.removeSurrounding("\"").removeSurrounding("'")
            val cleaned = body
                .replace(
                    Regex(
                        "(?:^|;)\\s*background(?:-color|-image|-repeat|-position|-size|-attachment|-clip|-origin)?\\s*:[^;]*;?",
                        RegexOption.IGNORE_CASE,
                    ),
                    ";",
                )
                .replace(Regex("^\\s*;|;\\s*$"), "")
                .replace(Regex(";\\s*;+"), ";")
                .trim()
            if (cleaned.isEmpty()) "" else "style=$quote$cleaned$quote"
        }
        // 4) 老式背景属性
        out = out.replace(Regex("\\s+bgcolor\\s*=\\s*(\"[^\"]*\"|'[^']*')", RegexOption.IGNORE_CASE), "")
        out = out.replace(Regex("\\s+background\\s*=\\s*(\"[^\"]*\"|'[^']*')", RegexOption.IGNORE_CASE), "")
        return out
    }

    /** 向章节 HTML 注入 viewport、阅读样式与取词脚本，统一为 UTF-8 */
    private fun injectAssets(raw: ByteArray, css: String, js: String): ByteArray {
        val text = stripBookStyles(decodeText(raw))
        val meta = "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no\"/>\n" +
            "<meta http-equiv=\"Content-Type\" content=\"text/html; charset=utf-8\"/>\n" +
            "<style>\n$css\n</style>"
        val script = "<script>\n$js\n</script>"

        var out = text
        val headIdx = out.indexOf("<head", ignoreCase = true)
        if (headIdx >= 0) {
            val close = out.indexOf('>', headIdx)
            if (close >= 0) {
                out = out.substring(0, close + 1) + meta + out.substring(close + 1)
            }
        } else {
            val bodyIdx = out.indexOf("<body", ignoreCase = true)
            if (bodyIdx >= 0) {
                out = out.substring(0, bodyIdx) + "<head>$meta</head>" + out.substring(bodyIdx)
            } else {
                out = "<html><head>$meta</head><body>$out</body></html>"
            }
        }
        val bodyEnd = out.lastIndexOf("</body>")
        out = if (bodyEnd >= 0) out.substring(0, bodyEnd) + script + out.substring(bodyEnd)
        else out + script
        return out.toByteArray(Charsets.UTF_8)
    }

    /** 依 meta 声明探测章节编码（EPUB 规范为 UTF-8/UTF-16，少数老书为 GBK） */
    private fun decodeText(raw: ByteArray): String {
        val head = String(raw, 0, minOf(raw.size, 2000), Charsets.ISO_8859_1).lowercase()
        val enc = when {
            head.contains("charset=gbk") || head.contains("charset=gb2312") || head.contains("charset=gb18030") -> "GBK"
            head.contains("charset=utf-16") -> "UTF-16"
            else -> "UTF-8"
        }
        return runCatching { String(raw, java.nio.charset.Charset.forName(enc)) }
            .getOrElse { String(raw, Charsets.UTF_8) }
    }

    private fun readText(parser: XmlPullParser): String {
        val sb = StringBuilder()
        while (true) {
            val ev = parser.next()
            if (ev == XmlPullParser.TEXT || ev == XmlPullParser.CDSECT) sb.append(parser.text)
            else if (ev == XmlPullParser.END_TAG) break
            else if (ev == XmlPullParser.END_DOCUMENT) break
        }
        return sb.toString().trim()
    }

    /**
     * kxml2（Android 内置的 XML pull 解析器）对文件头极其敏感：
     * - UTF-8 BOM（EF BB BF）会被当成 TEXT 节点，直接抛
     *   "unexpected token (position:TEXT@1:2 ...)" —— EPUB 导入失败的经典元凶；
     * - 少数生成工具产出的 OPF 是 UTF-16 编码，按 UTF-8 强解会得到乱码同样崩掉。
     *
     * 这里手动嗅探头字节：跳过 BOM、按实际编码喂给解析器，
     * 并在开头不是合法 XML（非空白、非 `<`）时给出可读的中文报错。
     */
    private fun newParser(input: InputStream): XmlPullParser {
        val pushback = PushbackInputStream(input, 4)
        val head = ByteArray(4)
        var n = 0
        while (n < head.size) {
            val r = pushback.read(head, n, head.size - n)
            if (r < 0) break
            n += r
        }
        if (n == 0) throw EpubImportException("文件为空，不是有效 XML")

        var charset: Charset = Charsets.UTF_8
        var skip = 0
        when {
            // UTF-8 BOM
            n >= 3 && head[0] == 0xEF.toByte() && head[1] == 0xBB.toByte() && head[2] == 0xBF.toByte() -> skip = 3
            // UTF-16 LE / BE BOM
            n >= 2 && head[0] == 0xFF.toByte() && head[1] == 0xFE.toByte() -> {
                skip = 2
                charset = Charsets.UTF_16LE
            }
            n >= 2 && head[0] == 0xFE.toByte() && head[1] == 0xFF.toByte() -> {
                skip = 2
                charset = Charsets.UTF_16BE
            }
        }

        if (skip == 0) {
            // 无 BOM：文件头必须是合法 XML（允许前导空白，首个非空白字节应为 '<'）
            val ws = setOf(0x20, 0x09, 0x0D, 0x0A)
            val first = head.take(n).firstOrNull { (it.toInt() and 0xFF) !in ws }
            if (first != null && (first.toInt() and 0xFF) != 0x3C) {
                val shown = head.take(n).joinToString(" ") { b ->
                    "0x" + (b.toInt() and 0xFF).toString(16).padStart(2, '0')
                }
                throw EpubImportException(
                    "文件头不是 XML 内容（开头字节：$shown，应以 < 开头）。" +
                        "请确认选择的是标准 EPUB 文件，而不是被重命名的压缩包/其他格式"
                )
            }
            pushback.unread(head, 0, n) // 把读过的字节全部放回
        } else {
            // 有 BOM：BOM 字节已消费；把探针读到的、BOM 之后的剩余字节放回，
            // 否则下一个字节（通常是 '<'）会丢失 → kxml2 报 TEXT "?xml..." 崩
            pushback.unread(head, skip, n - skip)
        }

        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setInput(InputStreamReader(pushback, charset))
        return parser
    }
}