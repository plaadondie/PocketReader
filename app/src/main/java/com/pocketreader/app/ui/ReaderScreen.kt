package com.pocketreader.app.ui

import android.app.Activity
import android.util.Log
import android.view.ViewGroup
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ColorScheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import kotlinx.coroutines.delay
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

/** 背景预设 → (背景色, 文字色)。配色参考微信读书：白天/黑夜/护眼 */
private data class ReaderColors(val bg: Color, val fg: Color)

private const val PRESET_DAY = "day"
private const val PRESET_NIGHT = "night"
private const val PRESET_EYE = "eye"
private const val PRESET_CUSTOM = "custom"

private fun presetColors(preset: String, customBg: String, customFg: String): ReaderColors = when (preset) {
    // 微信读书白天：白底 · 深灰黑字
    PRESET_DAY -> ReaderColors(Color(0xFFFFFFFF), Color(0xFF2B2B2B))
    // 微信读书黑夜：近黑底 · 柔和浅灰字
    PRESET_NIGHT -> ReaderColors(Color(0xFF101014), Color(0xFF9A9A9A))
    // 微信读书护眼：豆绿底 · 深灰字
    PRESET_EYE -> ReaderColors(Color(0xFFC7EDCC), Color(0xFF3F3F3F))
    // 自定义：用户自选背景与文字色
    else -> ReaderColors(parseHexColor(customBg), parseHexColor(customFg))
}

/** #RRGGBB / #AARRGGBB → Color；解析失败回退白色 */
private fun parseHexColor(hex: String): Color = runCatching {
    val v = hex.trim().removePrefix("#")
    val argb = when (v.length) {
        6 -> (0xFF000000L or v.toLong(16))
        8 -> v.toLong(16)
        else -> return@runCatching Color.White
    }
    Color(argb.toInt())
}.getOrDefault(Color.White)

/** 阅读界面配色：背景/前景跟随当前阅读配色，控件的亮暗模式由背景亮度决定 */
private fun themeScheme(colors: ReaderColors, preset: String): ColorScheme {
    val dark = colors.bg.luminance() < 0.4f
    val bg = colors.bg
    val fg = colors.fg
    if (dark) {
        return darkColorScheme(
            background = bg, surface = bg.copy(alpha = 1f),
            surfaceContainer = bg.lighten(0.08f), onSurface = fg,
            onSurfaceVariant = fg.copy(alpha = 0.78f), primary = Color(0xFF8F8FFF),
            onPrimary = Color(0xFF101014), primaryContainer = Color(0xFF2A2A3E),
            onPrimaryContainer = Color(0xFFD6D6FF), surfaceVariant = bg.lighten(0.12f),
            outline = fg.copy(alpha = 0.55f), error = Color(0xFFCF6679),
        )
    }
    return lightColorScheme(
        background = bg, surface = bg.copy(alpha = 1f),
        surfaceContainer = bg.darken(0.03f), onSurface = fg,
        onSurfaceVariant = fg.copy(alpha = 0.72f), primary = Color(0xFF2F6FD6),
        onPrimary = Color(0xFFFFFFFF), primaryContainer = Color(0xFFDCE7FB),
        onPrimaryContainer = Color(0xFF1B3A6B), surfaceVariant = bg.darken(0.05f),
        outline = fg.copy(alpha = 0.5f), error = Color(0xFFB3261E),
    )
}

private fun Color.lighten(f: Float): Color = Color(
    red = red + (1f - red) * f,
    green = green + (1f - green) * f,
    blue = blue + (1f - blue) * f,
    alpha = alpha,
)

private fun Color.darken(f: Float): Color = Color(
    red = red * (1f - f),
    green = green * (1f - f),
    blue = blue * (1f - f),
    alpha = alpha,
)

/**
 * 阅读器（微信读书式）：
 * - 上下滑动翻页时自动进入全屏沉浸；点击页面空白处或双指向内捏合退出沉浸
 * - 顶部细栏：返回 + 章节标题；底部控制栏：上一章/下一章/目录/界面
 * - 「界面」面板：字体大小 / 页边距 / 文字颜色 / 背景（白天·黑夜·护眼·自定义，配色参考微信读书）
 * - 背景预设与自定义色持久化，下次阅读沿用；进度精确到像素级保存与恢复
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(bookId: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    val container = (context.applicationContext as App).container

    var book by remember(bookId) { mutableStateOf<BookEntity?>(null) }
    LaunchedEffect(bookId) { book = container.books.byId(bookId) }

    val chapters = remember(book) { book?.let { container.books.chapters(it) } ?: emptyList() }
    var chapterIndex by rememberSaveable(bookId) { mutableIntStateOf(-1) }
    var fontSize by rememberSaveable(bookId) { mutableIntStateOf(container.settings.fontSp) }
    var lineHeight by rememberSaveable(bookId) { mutableFloatStateOf(container.settings.lineHeight) }
    var marginPx by rememberSaveable(bookId) { mutableIntStateOf(container.settings.marginPx) }
    var bgPreset by rememberSaveable(bookId) { mutableStateOf(container.settings.bgPreset) }
    var customBg by rememberSaveable(bookId) { mutableStateOf(container.settings.customBgColor) }
    var customFg by rememberSaveable(bookId) { mutableStateOf(container.settings.customFgColor) }

    var webView by remember { mutableStateOf<ReaderWebView?>(null) }
    var wordCard by remember { mutableStateOf<WordCardUi?>(null) }
    var sentenceUi by remember { mutableStateOf<SentenceUi?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showChapters by remember { mutableStateOf(false) }
    var showSettingsPanel by remember { mutableStateOf(false) }
    // 沉浸模式：true = 隐藏系统栏 + 控制栏
    var immersive by rememberSaveable(bookId) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // ── 沉浸模式控制 ────────────────────────────────────────────────────────
    val window = (context as? Activity)?.window
    fun setImmersive(on: Boolean) {
        if (window == null) return
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        if (on) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    // 初始进入时不强制沉浸，等用户交互触发
    DisposableEffect(Unit) {
        onDispose { setImmersive(false) }
    }
    // immersive 状态变化时同步系统栏
    LaunchedEffect(immersive) { setImmersive(immersive) }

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
        val colors = presetColors(bgPreset, customBg, customFg)
        val bgHex = "#%06X".format(colors.bg.toArgb() and 0xFFFFFF)
        val fgHex = "#%06X".format(colors.fg.toArgb() and 0xFFFFFF)
        wv.setBackgroundColor(colors.bg.toArgb())
        // 自愈注入：每次应用前重置标记并重跑最新 reader.js，保证 window.__reader
        // 含 setColors/setMargin（旧书页面里是老脚本，直接调用会报错中断）。
        val js = runCatching {
            context.assets.open("reader/reader.js").bufferedReader().use { it.readText() }
        }.getOrNull() ?: return
        val css = runCatching {
            context.assets.open("reader/reader.css").bufferedReader().use { it.readText() }
        }.getOrNull() ?: ""
        val jsLit = JSONObject.quote(js)
        val cssLit = JSONObject.quote(css)
        wv.evaluateJavascript(
            "(function(){try{window.__pocketReaderLoaded=false;}catch(e){}" +
                "var s=document.createElement('script');s.textContent=$jsLit;" +
                "(document.head||document.documentElement).appendChild(s);" +
                "var st=document.getElementById('pr-runtime-css');" +
                "if(st)st.textContent=$cssLit;else{st=document.createElement('style');st.id='pr-runtime-css';" +
                "st.textContent=$cssLit;(document.head||document.documentElement).appendChild(st);}" +
                "var r=window.__reader;if(!r)return 'NO_READER';" +
                "try{r.setColors('$bgHex','$fgHex');r.setMargin($marginPx);" +
                "r.setFontSize($fontSize);r.setLineHeight($lineHeight);" +
                "var cs=getComputedStyle(document.body);" +
                "return JSON.stringify({ok:true,fs:cs.fontSize,lh:cs.lineHeight," +
                "pl:cs.paddingLeft,pr:cs.paddingRight,bg:cs.backgroundColor,col:cs.color," +
                "mx:getComputedStyle(document.documentElement).getPropertyValue('--mx')});" +
                "}catch(e){return JSON.stringify({ok:false,err:e.message});}})();",
        ) { raw ->
            Log.i("PocketReader", "applyReaderCss: $raw")
        }
    }

    /** 把当前 assets 里的 reader.js / reader.css 运行时注入页面，覆盖旧书里的旧版脚本 */
    fun injectLatestReaderRuntime(wv: WebView?) {
        if (wv == null) return
        val js = runCatching {
            context.assets.open("reader/reader.js").bufferedReader().use { it.readText() }
        }.getOrNull() ?: return
        val css = runCatching {
            context.assets.open("reader/reader.css").bufferedReader().use { it.readText() }
        }.getOrNull() ?: ""
        // 重置加载标记后重跑 reader.js；css 以追加 style 覆盖旧变量定义
        val jsLit = JSONObject.quote(js)
        val cssLit = JSONObject.quote(css)
        wv.evaluateJavascript(
            "(function(){try{window.__pocketReaderLoaded=false;}catch(e){}" +
                "var s=document.createElement('script');s.textContent=$jsLit;" +
                "(document.head||document.documentElement).appendChild(s);" +
                "var st=document.getElementById('pr-runtime-css');" +
                "if(st)st.textContent=$cssLit;else{st=document.createElement('style');st.id='pr-runtime-css';" +
                "st.textContent=$cssLit;(document.head||document.documentElement).appendChild(st);}})();",
            null,
        )
    }

    /** 切换背景预设：day / night / eye / custom */
    fun setBgPreset(preset: String) {
        if (preset !in setOf(PRESET_DAY, PRESET_NIGHT, PRESET_EYE, PRESET_CUSTOM)) return
        bgPreset = preset
        container.settings.bgPreset = preset
    }

    /** 用绝对像素恢复滚动位置（比百分比精确到段落级） */
    fun restoreScroll(scrollY: Int) {
        val wv = webView ?: return
        if (scrollY > 0) {
            wv.evaluateJavascript(
                "(function(){window.scrollTo(0,$scrollY);})();",
                null,
            )
        }
    }

    fun readScrollState(callback: (percent: Int, scrollY: Int) -> Unit) {
        val wv = webView ?: run {
            callback(book?.lastPercent ?: 0, book?.lastScrollY ?: 0)
            return
        }
        wv.evaluateJavascript(
            "(function(){var d=document.documentElement;var h=d.scrollHeight-window.innerHeight;" +
                "var p=h>0?Math.round(window.scrollY/h*100):0;" +
                "return JSON.stringify({p:p,y:window.scrollY});})();"
        ) { raw ->
            val parsed = runCatching {
                val o = JSONObject(raw.trim().removeSurrounding("\"").replace("\\\"", "\""))
                Pair(o.optInt("p", 0), o.optInt("y", 0))
            }.getOrDefault(Pair(book?.lastPercent ?: 0, book?.lastScrollY ?: 0))
            callback(parsed.first, parsed.second)
        }
    }

    fun persistProgress() {
        val b = book ?: return
        if (chapterIndex < 0) return
        readScrollState { p, y ->
            scope.launch { container.books.saveProgress(b.id, chapterIndex, p, y) }
        }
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

    /** 自定义配色：设置背景色 / 文字色（hex #RRGGBB），并切到自定义预设 */
    fun pickCustomColor(bg: String? = null, fg: String? = null) {
        if (bg != null) {
            customBg = bg
            container.settings.customBgColor = bg
        }
        if (fg != null) {
            customFg = fg
            container.settings.customFgColor = fg
        }
        bgPreset = PRESET_CUSTOM
        container.settings.bgPreset = PRESET_CUSTOM
    }

    /** 改变字号（CSS px） */
    fun changeFont(delta: Int) {
        val next = (fontSize + delta).coerceIn(12, 28)
        if (next != fontSize) {
            fontSize = next
            container.settings.fontSp = next
        }
    }

    /** 改变页边距（左右 padding，CSS px） */
    fun changeMargin(delta: Int) {
        val next = (marginPx + delta).coerceIn(6, 48)
        if (next != marginPx) {
            marginPx = next
            container.settings.marginPx = next
        }
    }

    fun handleProbe(doubleTap: Boolean, x: Int, y: Int) {
        val wv = webView ?: return
        wv.evaluateJavascript("window.__reader.getWordInfo($x,$y);") { raw ->
            val info = parseProbe(raw)
            if (info == null) {
                // 点到空白处（无文字）→ 退出沉浸模式
                if (immersive) immersive = false
                return@evaluateJavascript
            }
            if (doubleTap) {
                scope.launch {
                    busy = true; wordCard = null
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
                    busy = true; sentenceUi = null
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
    // 样式变化只刷 CSS（字体/行高/页边距/背景预设/自定义色）
    LaunchedEffect(fontSize, lineHeight, marginPx, bgPreset, customBg, customFg) { applyReaderCss() }

    // 退出/后台时保存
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

    val colors = presetColors(bgPreset, customBg, customFg)
    val scheme = themeScheme(colors, bgPreset)
    MaterialTheme(colorScheme = scheme) {
        Box(Modifier.fillMaxSize().background(scheme.background)) {

            // ── WebView（带滑动检测 → 自动进入沉浸） ──────────────────────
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
                        overScrollMode = android.view.View.OVER_SCROLL_NEVER
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                // 运行时重注入最新阅读脚本/样式：旧书（导入时写入的旧版
                                // reader.js/css）也即时获得 setColors/setMargin 等新能力
                                injectLatestReaderRuntime(view)
                                applyReaderCss()
                                // CSS 应用后延迟恢复滚动位置，确保排版已稳定
                                if (chapterIndex == book?.lastChapter) {
                                    val savedY = book?.lastScrollY ?: 0
                                    view?.postDelayed({ restoreScroll(savedY) }, 120)
                                }
                            }
                        }
                        onWordTap = { x, y -> handleProbe(false, x, y) }
                        onSentenceTap = { x, y -> handleProbe(true, x, y) }
                        // 滑动翻页时自动进入沉浸
                        onScroll = { scrollY, oldScrollY ->
                            if (kotlin.math.abs(scrollY - oldScrollY) > 30 && !immersive) {
                                immersive = true
                            }
                        }
                        // 双指向内捏合 → 退出沉浸模式
                        onPinchIn = { immersive = false }
                    }
                },
                modifier = Modifier.fillMaxSize(),
                update = { webView = it },
            )

            // ── 顶部细栏（沉浸时隐藏） ────────────────────────────────────
            if (!immersive) {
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
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(48.dp))
                }
            }

            // ── 底部控制栏（沉浸时隐藏；上一章/下一章/目录/界面） ────────
            if (!immersive) {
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
                    IconButton(onClick = { jumpToChapter(chapterIndex + 1) }, enabled = chapterIndex < chapters.lastIndex) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "下一章")
                    }
                    IconButton(onClick = { showChapters = true }) {
                        Icon(Icons.Default.List, contentDescription = "目录")
                    }
                    IconButton(onClick = { showSettingsPanel = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "界面")
                    }
                }
            }

            // ── 弹层（查词/翻译），始终可见不受沉浸影响 ───────────────────
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = if (immersive) 16.dp else 64.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (busy) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 3.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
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
                Text("章节列表", style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                LazyColumn(Modifier.heightIn(max = 480.dp)) {
                    itemsIndexed(chapters) { index, ref ->
                        val selected = index == chapterIndex
                        Row(
                            Modifier.fillMaxWidth().clickable { jumpToChapter(index) }
                                .background(if (selected) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surface)
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(ref.title, style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurface)
                        }
                        HorizontalDivider()
                    }
                }
                Spacer(Modifier.navigationBarsPadding().height(8.dp))
            }
        }

        // 界面设置面板
        if (showSettingsPanel) {
            ModalBottomSheet(onDismissRequest = { showSettingsPanel = false }) {
                SettingsPanelContent(
                    fontSize = fontSize,
                    marginPx = marginPx,
                    bgPreset = bgPreset,
                    customBg = customBg,
                    customFg = customFg,
                    onFontChange = { changeFont(it) },
                    onMarginChange = { changeMargin(it) },
                    onPreset = { setBgPreset(it) },
                    onPickColor = { bg, fg -> pickCustomColor(bg, fg) },
                )
            }
        }
    }
}

// ---------------- 界面设置面板 ----------------

private val PRESET_OPTIONS = listOf(
    Triple(PRESET_DAY, "☀ 白天", "#FFFFFF"),
    Triple(PRESET_NIGHT, "🌙 黑夜", "#101014"),
    Triple(PRESET_EYE, "🌿 护眼", "#C7EDCC"),
    Triple(PRESET_CUSTOM, "🎨 自定义", "#F5ECD9"),
)

/** 常用自定义背景色 */
private val CUSTOM_BG_COLORS = listOf(
    0xFFFFFFFF, 0xFFF5ECD9, 0xFFC7EDCC, 0xFFFDF6E3,
    0xFFE8F0E8, 0xFFDCE9F5, 0xFFEFEFEF, 0xFF2C2C2E,
)

/** 常用自定义文字色 */
private val CUSTOM_FG_COLORS = listOf(
    0xFF2B2B2B, 0xFF4B3B2A, 0xFF3F3F3F, 0xFF1B3A6B,
    0xFF6E2F2F, 0xFF2F5D3A, 0xFFE8E6E3, 0xFF9A9A9A,
)

private fun Long.toColorHex(): String = "#%06X".format(this and 0xFFFFFF)

@Composable
private fun SettingsPanelContent(
    fontSize: Int,
    marginPx: Int,
    bgPreset: String,
    customBg: String,
    customFg: String,
    onFontChange: (Int) -> Unit,
    onMarginChange: (Int) -> Unit,
    onPreset: (String) -> Unit,
    onPickColor: (String?, String?) -> Unit,
) {
    val fullWidth = Modifier.fillMaxWidth()
    Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 12.dp)) {
        Text("界面设置", style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(vertical = 4.dp))
        Spacer(Modifier.height(4.dp))

        // ── 字体大小 ─────────────────────────────────────────────
        SettingRow(label = "字体大小") {
            Text("A-", style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.clickable { onFontChange(-1) }.padding(horizontal = 10.dp))
            Text("$fontSize", style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.width(34.dp),
                textAlign = TextAlign.Center)
            Text("A+", style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.clickable { onFontChange(1) }.padding(horizontal = 10.dp))
        }

        // ── 页边距 ───────────────────────────────────────────────
        SettingRow(label = "页边距") {
            Text("−", style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.clickable { onMarginChange(-2) }.padding(horizontal = 12.dp))
            Text("$marginPx", style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.width(34.dp),
                textAlign = TextAlign.Center)
            Text("＋", style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.clickable { onMarginChange(2) }.padding(horizontal = 12.dp))
        }

        HorizontalDivider(Modifier.padding(vertical = 10.dp))

        // ── 背景预设 ─────────────────────────────────────────────
        Text("背景", style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PRESET_OPTIONS.forEach { (preset, label, _) ->
                val selected = preset == bgPreset
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(
                        if (selected) 1.5.dp else 0.5.dp,
                        if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outline,
                    ),
                    modifier = Modifier.weight(1f).clickable { onPreset(preset) },
                ) {
                    Text(label, style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 8.dp).fillMaxWidth())
                }
            }
        }

        if (bgPreset == PRESET_CUSTOM) {
            Spacer(Modifier.height(14.dp))
            Text("自定义背景色", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            ColorSwatchRow(
                colors = CUSTOM_BG_COLORS.map { it.toColorHex() },
                selected = customBg,
                onSelect = { onPickColor(it, null) },
            )
            Spacer(Modifier.height(12.dp))
            Text("自定义文字色", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            ColorSwatchRow(
                colors = CUSTOM_FG_COLORS.map { it.toColorHex() },
                selected = customFg,
                onSelect = { onPickColor(null, it) },
            )
        }

        Spacer(Modifier.navigationBarsPadding().height(8.dp))
    }
}

@Composable
private fun SettingRow(label: String, content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) { content() }
    }
}

@Composable
private fun ColorSwatchRow(colors: List<String>, selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        colors.forEach { hex ->
            val isSel = hex.equals(selected, ignoreCase = true)
            Box(
                Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(parseHexColor(hex))
                    .border(if (isSel) 2.dp else 0.dp, MaterialTheme.colorScheme.primary, CircleShape)
                    .clickable { onSelect(hex) },
            )
        }
    }
}

@Composable
private fun WordCard(state: WordCardUi, onClose: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface,
        tonalElevation = 6.dp, shadowElevation = 6.dp, modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp).heightIn(max = 280.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(state.word, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = onClose, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "关闭", modifier = Modifier.size(18.dp))
                }
            }
            when (state) {
                is WordCardUi.Dict -> {
                    Text("词典：${state.dictName}", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline)
                    Spacer(Modifier.height(6.dp))
                    Text(state.definition, style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.verticalScroll(rememberScrollState()))
                }
                is WordCardUi.Online -> {
                    Text("在线翻译", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline)
                    Spacer(Modifier.height(6.dp))
                    Text(state.text, style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.verticalScroll(rememberScrollState()))
                }
                is WordCardUi.Miss -> {
                    Text("词典未收录「${state.word}」，在线翻译也失败了。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.outline)
                }
            }
        }
    }
}

@Composable
private fun SentenceCard(state: SentenceUi, onClose: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface,
        tonalElevation = 6.dp, shadowElevation = 6.dp, modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp).heightIn(max = 320.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("整句翻译", style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = onClose, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "关闭", modifier = Modifier.size(18.dp))
                }
            }
            Text(state.source, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.verticalScroll(rememberScrollState()))
            Spacer(Modifier.height(10.dp))
            HorizontalDivider()
            Spacer(Modifier.height(10.dp))
            when {
                state.translating -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("翻译中…", style = MaterialTheme.typography.bodySmall)
                }
                state.error != null -> Text(state.error,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error)
                else -> Text(state.translation ?: "",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.verticalScroll(rememberScrollState()))
            }
        }
    }
}
