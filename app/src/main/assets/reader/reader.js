/*
 * 阅词阅读器 —— 注入 EPUB 章节的取词/取句脚本
 *
 * getWordInfo(px, py)：接收 Android 视图像素坐标，转换为 CSS 坐标后
 * 定位光标所在文本节点，返回 { word, sentence } JSON 字符串（或 null）。
 *
 * 说明：单点取词 + 双击取整句的时序判定由原生侧（ReaderWebView）完成，
 * 本脚本只负责“坐标 → 单词/句子”的解析。
 */
(function (global) {
    "use strict";
    if (global.__pocketReaderLoaded) return;
    global.__pocketReaderLoaded = true;

    var WORD_RE = /[A-Za-z0-9\u00C0-\u024F\u0400-\u04FF\u3040-\u30FF\u4E00-\u9FFF'’\-]+/g;
    var SENT_END_RE = /[.!?…\u3002\uff01\uff1f]/;

    function getCaretRange(x, y) {
        try {
            if (document.caretRangeFromPoint) return document.caretRangeFromPoint(x, y);
            if (document.caretPositionFromPoint) {
                var pos = document.caretPositionFromPoint(x, y);
                if (pos) {
                    var r = document.createRange();
                    r.setStart(pos.offsetNode, pos.offset);
                    r.collapse(true);
                    return r;
                }
            }
        } catch (e) { /* 忽略 */ }
        return null;
    }

    function textNodeAt(range) {
        if (!range) return null;
        var node = range.startContainer;
        if (node.nodeType !== 3 /* TEXT_NODE */) {
            var children = node.childNodes;
            if (children && children.length && range.startOffset < children.length) {
                node = children[range.startOffset];
            } else return null;
        }
        return node && node.nodeType === 3 ? node : null;
    }

    function wordAt(text, offset) {
        var m;
        WORD_RE.lastIndex = 0;
        while ((m = WORD_RE.exec(text)) !== null) {
            if (offset >= m.index && offset <= m.index + m[0].length) {
                return { word: m[0], start: m.index, end: m.index + m[0].length };
            }
            if (m.index > offset) break;
        }
        return null;
    }

    function sentenceBounds(text, wStart, wEnd) {
        var sStart = 0, sEnd = text.length;
        for (var i = wStart - 1; i >= 0; i--) {
            var ch = text.charAt(i);
            if (SENT_END_RE.test(ch) || ch === "\n") { sStart = i + 1; break; }
        }
        while (sStart <= wStart && /\s/.test(text.charAt(sStart))) sStart++;
        for (var j = wEnd; j < text.length; j++) {
            var c = text.charAt(j);
            if (SENT_END_RE.test(c)) { sEnd = j + 1; break; }
            if (c === "\n") { sEnd = j; break; }
        }
        return { start: sStart, end: sEnd };
    }

    function getWordInfo(px, py) {
        if (typeof px !== "number" || typeof py !== "number") return null;
        var dpr = window.devicePixelRatio || 1;
        var range = getCaretRange(px / dpr, py / dpr);
        var node = textNodeAt(range);
        if (!node) return null;
        var text = node.textContent || "";
        var w = wordAt(text, range.startOffset);
        if (!w) return null;
        var s = sentenceBounds(text, w.start, w.end);
        var sentence = text.substring(s.start, s.end).replace(/\s+/g, " ").trim();
        return JSON.stringify({ word: w.word, sentence: sentence });
    }

    /*
     * 动态注入“阅读强制样式”：加 !important 以压过书籍自带 CSS，
     * 消除左右白边，并保证 html/body 背景跟随主题（夜间模式无白边）。
     * 运行时生效，因此旧书（导入时注入的旧 css）也会被纠正。
     */
    function ensureBaseStyle() {
        var style = document.getElementById("pr-base");
        if (style) return style;
        style = document.createElement("style");
        style.id = "pr-base";
        style.textContent =
            "html,body{margin:0!important;padding:0!important;}" +
            "body{padding:14px 0 48px!important;}" +
            "/* 横向清零：消除书籍自带 CSS 的左右边距/宽度约束导致的白边 */" +
            "html,body,div,p,section,article,main,header,footer,nav,aside,figure,blockquote," +
            "h1,h2,h3,h4,h5,h6,dl,dd,dt,address,hr{" +
            "margin-left:0!important;margin-right:0!important;" +
            "padding-left:0!important;padding-right:0!important;" +
            "max-width:none!important;width:auto!important;}" +
            "body.theme-light{background:#ffffff!important;color:#2c2c2e!important;}" +
            "body.theme-sepia{background:#f5ecd9!important;color:#433422!important;}" +
            "body.theme-dark{background:#121212!important;color:#cfcfcf!important;}";
        var head = document.head || document.documentElement;
        head.appendChild(style);
        return style;
    }

    function setTheme(theme) {
        var cls = theme || "light";
        if (!/^(light|sepia|dark)$/.test(cls)) cls = "light";
        ensureBaseStyle();
        document.body.className = "theme-" + cls;
        // 直接把背景色写到 html 上，防书籍 CSS 把背景撑成白色
        var bg = cls === "dark" ? "#121212" : (cls === "sepia" ? "#f5ecd9" : "#ffffff");
        document.documentElement.style.background = bg;
    }
    function setFontSize(px) {
        document.documentElement.style.setProperty("--fs", px + "px");
    }
    function setLineHeight(lh) {
        document.documentElement.style.setProperty("--lh", String(lh));
    }

    global.__reader = {
        getWordInfo: getWordInfo,
        setTheme: setTheme,
        setFontSize: setFontSize,
        setLineHeight: setLineHeight
    };
})(window);