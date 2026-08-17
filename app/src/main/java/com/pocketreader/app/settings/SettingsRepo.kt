package com.pocketreader.app.settings

import android.content.Context
import android.content.SharedPreferences

/** 翻译引擎 */
enum class TranslateEngine(val label: String) {
    TENCENT("腾讯云翻译（推荐）"),
    CUSTOM("自定义接口"),
}

/** 应用设置存储（SharedPreferences） */
class SettingsRepo(context: Context) {

    private val sp: SharedPreferences =
        context.getSharedPreferences("pocket_reader_settings", Context.MODE_PRIVATE)

    /** 阅读字号（CSS px） */
    var fontSp: Int
        get() = sp.getInt("font_sp", 17)
        set(value) = sp.edit().putInt("font_sp", value.coerceIn(12, 28)).apply()

    /** 行高倍率 */
    var lineHeight: Float
        get() = sp.getFloat("line_height", 1.8f)
        set(value) = sp.edit().putFloat("line_height", value.coerceIn(1.3f, 2.4f)).apply()

    /** 阅读主题：light / sepia / dark（v1.2.0 起由背景预设替代，仅保留兼容字段） */
    var readerTheme: String
        get() = sp.getString("reader_theme", "day")!!
        set(value) = sp.edit().putString("reader_theme", value).apply()

    /** 背景预设：day（白天）/ night（黑夜）/ eye（护眼）/ custom（自定义） */
    var bgPreset: String
        get() = sp.getString("bg_preset", null)?.let { if (it in PRESETS) it else "day" }
            ?: migrateLegacyTheme()
        set(value) {
            val v = if (value in PRESETS) value else "day"
            sp.edit().putString("bg_preset", v).apply()
        }

    /** 自定义背景色（#RRGGBB） */
    var customBgColor: String
        get() = sp.getString("custom_bg", "#F5ECD9")!!
        set(value) = sp.edit().putString("custom_bg", value).apply()

    /** 自定义文字色（#RRGGBB） */
    var customFgColor: String
        get() = sp.getString("custom_fg", "#4B3B2A")!!
        set(value) = sp.edit().putString("custom_fg", value).apply()

    /** 阅读页边距（左右 padding，CSS px） */
    var marginPx: Int
        get() = sp.getInt("margin_px", 18)
        set(value) = sp.edit().putInt("margin_px", value.coerceIn(6, 48)).apply()

    /** 将旧 reader_theme 迁移为新背景预设（dark→night；sepia→custom 保留羊皮纸色调；其余→day） */
    private fun migrateLegacyTheme(): String {
        val legacy = sp.getString("reader_theme", "sepia")!!
        val preset = when (legacy) {
            "dark" -> "night"
            "sepia" -> "custom"
            else -> "day"
        }
        sp.edit().putString("bg_preset", preset).apply()
        return preset
    }

    companion object {
        private val PRESETS = setOf("day", "night", "eye", "custom")
    }

    /** 翻译引擎（持久化记忆：重新进入软件仍保留上次选择与配置） */
    var engine: TranslateEngine
        get() = runCatching { TranslateEngine.valueOf(sp.getString("engine", "TENCENT")!!) }
            .getOrDefault(TranslateEngine.TENCENT)
        set(value) = sp.edit().putString("engine", value.name).apply()

    /** 目标语言，如 zh-CN / en / ja */
    var targetLang: String
        get() = sp.getString("target_lang", "zh-CN")!!
        set(value) = sp.edit().putString("target_lang", value).apply()

    /** 自定义翻译接口 URL 模板，支持 {text} {to} {from} 占位符 */
    var customTemplate: String
        get() = sp.getString("custom_template", "")!!
        set(value) = sp.edit().putString("custom_template", value).apply()

    /** 腾讯云密钥 ID（SecretId） */
    var tencentSecretId: String
        get() = sp.getString("tencent_secret_id", "")!!
        set(value) = sp.edit().putString("tencent_secret_id", value.trim()).apply()

    /** 腾讯云密钥 Key（SecretKey） */
    var tencentSecretKey: String
        get() = sp.getString("tencent_secret_key", "")!!
        set(value) = sp.edit().putString("tencent_secret_key", value.trim()).apply()

    /** 腾讯云机器翻译所在地域，如 ap-guangzhou / ap-shanghai / ap-beijing */
    var tencentRegion: String
        get() = sp.getString("tencent_region", "ap-guangzhou")!!
        set(value) = sp.edit().putString("tencent_region", value.trim()).apply()

    /** 单词词典未命中时，是否在线翻译兜底 */
    var onlineWordFallback: Boolean
        get() = sp.getBoolean("online_word_fallback", true)
        set(value) = sp.edit().putBoolean("online_word_fallback", value).apply()
}