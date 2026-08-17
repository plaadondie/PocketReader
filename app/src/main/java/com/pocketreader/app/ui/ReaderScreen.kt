package com.pocketreader.app.ui

import android.app.Activity
import android.view.ViewGroup
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.List
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pocketreader.app.App
import com.pocketreader.app.data.db.BookEntity
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.json.JSONTokener

/** reader.js 返回的取词结果 */
private data class WordProbe(val word: String, val sentence: String)

private fun parseProbe(raw: String?): WordProbe? {
    if (raw.isNullOrBlank() || raw == "null") return null
    return runCatching {
        val v = JSONTokener(raw).nextValue()
        if (v is String && v.isNotBlank()) {
            val o = JSONObject(v)
            val w = o.optString("word").trim()
            if (w.isNotEmpty()) WordProbe(w, o.optString("sentence").trim()) else null
        } else null
    }.getOrNull()
}

/** 单词弹层状态 */
private sealed interface WordCardUi {
    val word: String

    data class Dict(override val word: String, val dictName: String, val definition: String) : WordCardUi
    data class Online(override val word: String, val text: String) : WordCardUi
    data class Miss(override val word: String) : WordCardUi
}

/** 整句翻译弹层状态 */
private data class SentenceUi(
    val source: String,
    val translation: String? = null,
    val error: String? = null,
) {
    val translating: Boolean get() = translation == null && error == null
}

/** 阅读主题 → 全界面配色（白底 / 羊皮纸 / 夜间，跟随阅读主题统一变化） */
private fun themeScheme(theme: String): ColorScheme = when (theme) {
    "dark" -> darkColorScheme(
        background = Color(0xFF101014),
        surface = Color(0xFF1B1B22),
        surfaceContainer = Color(0xFF1B1B22),
        onSurface = Color(0xFFE8E6E3),
        onSurfaceVariant = Color(0xFFB0AEAA),
        primary = Color(0xFFBB86FC),
        onPrimary = Color(0xFF1B1B22),
        primaryContainer = Color(0xFF332244),
        onPrimaryContainer = Color(0xFFE9D6FF),
        surfaceVariant = Color(0xFF26262E),
        outline = Color(0xFF8A8884),
        error = Color(0xFFCF6679),
    )

    "sepia" -> lightColorScheme(
        background = Color(0xFFF5ECD9),
        surface = Color(0xFFEDE3CC),
        surfaceContainer = Color(0xFFE5DAC0),
        onSurface = Color(0xFF4B3B2A),
        onSurfaceVariant = Color(0xFF7A6A55),
        primary = Color(0xFF8A6D3B),
        onPrimary = Color(0xFFFFFBF0),
        primaryContainer = Color(0xFFE3D2B4),
        onPrimaryContainer = Color(0xFF4B3B2A),
        surfaceVariant = Color(0xFFE4D8BE),
        outline = Color(0xFF9A8B74),
        error = Color(0xFFB3261E),
    )

    else -> lightColorScheme(
        background = Color(0xFFFFFFFF),
        surface = Color(0xFFF7F7F5),
        surfaceContainer = Color(0xFFEFEFED),
        onSurface = Color(0xFF2B2B2B),
        onSurfaceVariant = Color(0xFF6E6E6E),
        primary = Color(0xFF2F6FD6),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFDCE7FB),
        onPrimaryContainer = Color(0xFF1B3A6B),
        surfaceVariant = Color(0xFFECECEA),
        outline = Color(0xFF979797),
        error = Color(0xFFB3261E),
    )
}

/**
 * 阅读器（微信读书式沉浸阅读）：
 * - 全屏沉浸（隐藏系统状态栏/导航栏），系统返回键退出
 * - 顶部细栏：返回 + 章节标题；底部控制栏：上一章/目录/进度/字号/主题
 * - 主题（白底/羊皮纸/夜间）应用到整个阅读界面（含顶栏、底栏、弹层）
 * - 单击单词查词、双击整句翻译；退出/切后台自动记忆阅读位置
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(bookId: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    val container = (context.applicationContext as App).container

    var book by remember(bookId) { mutableStateOf<BookEntity?>(null) }
    LaunchedEffect(bookId) { book = container.books.byId(bookId) }

    val chapters = remember(book) { book?.let { container.books.chapters(it) } ?: emptyList() }
    // 初始为 -1，待书籍元数据就绪后恢复上次章节下标
    var chapterIndex by rememberSaveable(bookId) { mutableIntStateOf(-1) }
    var fontSize by rememberSaveable(bookId) { mutableIntStateOf(container.settings.fontSp) }
    var lineHeight by rememberSaveable(bookId) { mutableFloatStateOf(container.settings.lineHeight) }
    var readerTheme by rememberSaveable(bookId) { mutableStateOf(container.settings.readerTheme) }

    var webView by remember { mutableStateOf<ReaderWebView?>(null) }
    var wordCard by remember { mutableStateOf<WordCardUi?>(null) }
    var sentenceUi by remember { mutableStateOf<SentenceUi?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showChapters by remember { mutableStateOf(false) }
    var showThemeMenu by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // 全屏沉浸（隐藏系统状态栏与导航栏）；离开阅读器时恢复
    val window = (context as? Activity)?.window
    DisposableEffect(Unit) {
        if (window != null) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            val controller = WindowInsetsControllerCompat(window, window.decorView)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (window != null) {
                val controller = WindowInsetsControllerCompat(window, window.decorView)
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    LaunchedEffect(book) {
        val b = book ?: return@LaunchedEffect
        val saved = b.lastChapter.coerceIn(0, (chapters.size - 1).coerceAtLeast(0))
        if (chapterIndex != saved && saved >= 0) chapterIndex = saved
        else if (chapterIndex < 0 && chapters.isNotEmpty()) chapterIndex = 0
    }

    fun loadChapter() {
        val b = book ?: return
        if (chapterIndex < 0 || chapterIndex >= chapters.size) return
        val wv = webView ?: return
        val ref = chapters[chapterIndex]
        val file = container.books.chapterFile(b, ref)
        if (!file.exists()) return
        val html = file.readText(Charsets.UTF_8)
        val dir = file.parentFile?.absolutePath ?: b.dirPath
        wv.loadDataWithBaseURL("file://$dir/", html, "text/html", "UTF-8", null)
    }

    fun applyReaderCss() {
        val wv = webView ?: return
        wv.evaluateJavascript(
            "(function(){var r=window.__reader;if(!r)return;r.setFontSize($fontSize);r.setLineHeight($lineHeight);r.setTheme('$readerTheme');})();",
            null,
        )
    }

    fun restoreScroll(percent: Int) {
        val wv = webView ?: return
        if (percent > 0) {
            wv.evaluateJavascript(
                "(function(){var d=document.documentElement;var h=d.scrollHeight-window.innerHeight;if(h>0)window.scrollTo(0,Math.round(h*$percent/100));})();",
                null,
            )
        }
    }

    fun readScrollPercent(callback: (Int) -> Unit) {
        val wv = webView ?: run {
            callback(book?.lastPercent ?: 0)
            return
        }
        wv.evaluateJavascript(
            "(function(){var d=document.documentElement;var h=d.scrollHeight-window.innerHeight;var p=h>0?Math.round(window.scrollY/h*100):0;return String(p);})();"
        ) { raw ->
            callback(runCatching { raw.trim().toInt() }.getOrDefault(book?.lastPercent ?: 0))
        }
    }

    fun persistProgress() {
        val b = book ?: return
        if (chapterIndex < 0) return
        readScrollPercent { p -> scope.launch { container.books.saveProgress(b.id, chapterIndex, p) } }
    }

    // 系统返回键：先保存进度再退出
    BackHandler { persistProgress(); onBack() }

    fun jumpToChapter(index: Int) {
        if (index < 0 || index >= chapters.size || index == chapterIndex) {
            showChapters = false
            return
        }
        persistProgress()
        chapterIndex = index
        wordCard = null
        sentenceUi = null
        showChapters = false
    }

    fun changeFont(delta: Int) {
        val next = (fontSize + delta).coerceIn(12, 28)
        if (next != fontSize) {
            fontSize = next
            container.settings.fontSp = next
        }
    }

    fun cycleTheme(theme: String) {
        readerTheme = theme
        container.settings.readerTheme = theme
        showThemeMenu = false
    }

    fun handleProbe(doubleTap: Boolean, x: Int, y: Int) {
        val wv = webView ?: return
        wv.evaluateJavascript("window.__reader.getWordInfo($x,$y);") { raw ->
            val info = parseProbe(raw) ?: return@evaluateJavascript
            if (doubleTap) {
                scope.launch {
                    busy = true
                    wordCard = null
                    val text = info.sentence.ifBlank { info.word }
                    sentenceUi = SentenceUi(source = text)
                    val result = container.translator.translate(text)
                    sentenceUi = result.fold(
                        onSuccess = { SentenceUi(text, translation = it) },
                        onFailure = { SentenceUi(text, error = it.message ?: "翻译失败") },
                    )
                    busy = false
                }
            } else {
                scope.launch {
                    busy = true
                    sentenceUi = null
                    val hit = container.dictionaries.lookup(info.word)
                    wordCard = when {
                        hit != null -> WordCardUi.Dict(info.word, hit.meta.name, hit.entry.definition)
                        container.settings.onlineWordFallback -> {
                            val r = container.translator.translate(info.word)
                            r.fold(
                                onSuccess = { WordCardUi.Online(info.word, it) },
                                onFailure = { WordCardUi.Miss(info.word) },
                            )
                        }
                        else -> WordCardUi.Miss(info.word)
                    }
                    busy = false
                }
            }
        }
    }

    // 章节加载
    LaunchedEffect(book?.id, chapterIndex) { loadChapter() }
    // 样式（字号/行高/主题）变化只刷 CSS，不重载页面
    LaunchedEffect(fontSize, lineHeight, readerTheme) { applyReaderCss() }

    // 退出/后台时保存阅读位置
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP || event == Lifecycle.Event.ON_PAUSE) persistProgress()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            persistProgress()
        }
    }

    val scheme = themeScheme(readerTheme)
    MaterialTheme(colorScheme = scheme) {
        Box(
            Modifier
                .fillMaxSize()
                .background(scheme.background),
        ) {
            AndroidView(
                factory = { ctx ->
                    ReaderWebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        keepScreenOn = true
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = true
                        settings.allowFileAccessFromFileURLs = true
                        settings.allowUniversalAccessFromFileURLs = true
                        settings.builtInZoomControls = false
                        settings.displayZoomControls = false
                        settings.setSupportZoom(false)
                        settings.loadWithOverviewMode = false
                        settings.useWideViewPort = false
                        settings.cacheMode = WebSettings.LOAD_DEFAULT
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                applyReaderCss()
                                if (chapterIndex == book?.lastChapter) {
                                    restoreScroll(book?.lastPercent ?: 0)
                                }
                            }
                        }
                        onWordTap = { x, y -> handleProbe(false, x, y) }
                        onSentenceTap = { x, y -> handleProbe(true, x, y) }
                    }
                },
                modifier = Modifier.fillMaxSize(),
                update = { webView = it },
            )

            // 顶部细栏：返回 + 章节标题
            Row(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(scheme.surface.copy(alpha = 0.92f)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { persistProgress(); onBack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回书架")
                }
                Text(
                    chapters.getOrNull(chapterIndex)?.title ?: "",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(48.dp)) // 平衡左右留白
            }

            // 底部控制栏（状态栏置于下端；原“单击查词·翻译”提示条已删除）
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(scheme.surface.copy(alpha = 0.95f))
                    .padding(horizontal = 4.dp, vertical = 2.dp)
                    .navigationBarsPadding(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                IconButton(onClick = { jumpToChapter(chapterIndex - 1) }, enabled = chapterIndex > 0) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "上一章")
                }
                IconButton(onClick = { showChapters = true }) {
                    Icon(Icons.Default.List, contentDescription = "目录")
                }
                Text(
                    "${chapterIndex + 1}/${chapters.size}　${book?.lastPercent ?: 0}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                IconButton(onClick = { changeFont(-1) }) { Text("A-", style = MaterialTheme.typography.labelLarge) }
                IconButton(onClick = { changeFont(1) }) { Text("A+", style = MaterialTheme.typography.labelLarge) }
                Box {
                    IconButton(onClick = { showThemeMenu = true }) {
                        Icon(
                            when (readerTheme) {
                                "dark" -> Icons.Default.DarkMode
                                "sepia" -> Icons.Default.LightMode
                                else -> Icons.Default.Contrast
                            },
                            contentDescription = "主题",
                        )
                    }
                    DropdownMenu(expanded = showThemeMenu, onDismissRequest = { showThemeMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("☀ 白底") },
                            onClick = { cycleTheme("light") },
                        )
                        DropdownMenuItem(
                            text = { Text("📖 羊皮纸") },
                            onClick = { cycleTheme("sepia") },
                        )
                        DropdownMenuItem(
                            text = { Text("🌙 夜间") },
                            onClick = { cycleTheme("dark") },
                        )
                    }
                }
            }

            // 底部弹层（查词/翻译），位于控制栏上方
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 64.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (busy) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 3.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(10.dp))
                            Text("查询中…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                sentenceUi?.let { SentenceCard(it, onClose = { sentenceUi = null }) }
                wordCard?.let { WordCard(it, onClose = { wordCard = null }) }
            }
        }

        // 章节列表
        if (showChapters) {
            ModalBottomSheet(onDismissRequest = { showChapters = false }) {
                Text(
                    "章节列表",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
                LazyColumn(Modifier.heightIn(max = 480.dp)) {
                    itemsIndexed(chapters) { index, ref ->
                        val selected = index == chapterIndex
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { jumpToChapter(index) }
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surface
                                )
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                ref.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        HorizontalDivider()
                    }
                }
                Spacer(Modifier.navigationBarsPadding().height(8.dp))
            }
        }
    }
}

// ---------------- 弹层卡片 ----------------

@Composable
private fun WordCard(state: WordCardUi, onClose: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 6.dp,
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp).heightIn(max = 280.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    state.word,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onClose, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "关闭", modifier = Modifier.size(18.dp))
                }
            }
            when (state) {
                is WordCardUi.Dict -> {
                    Text(
                        "词典：${state.dictName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        state.definition,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                    )
                }

                is WordCardUi.Online -> {
                    Text(
                        "在线翻译",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        state.text,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                    )
                }

                is WordCardUi.Miss -> {
                    Text(
                        "词典未收录「${state.word}」，在线翻译也失败了。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.outline,
                    )
                }
            }
        }
    }
}

@Composable
private fun SentenceCard(state: SentenceUi, onClose: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 6.dp,
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp).heightIn(max = 320.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "整句翻译",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onClose, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "关闭", modifier = Modifier.size(18.dp))
                }
            }
            Text(
                state.source,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.verticalScroll(rememberScrollState()),
            )
            Spacer(Modifier.height(10.dp))
            HorizontalDivider()
            Spacer(Modifier.height(10.dp))
            when {
                state.translating -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("翻译中…", style = MaterialTheme.typography.bodySmall)
                    }
                }

                state.error != null -> Text(
                    state.error,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )

                else -> Text(
                    state.translation ?: "",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            }
        }
    }
}