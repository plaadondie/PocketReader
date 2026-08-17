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

    /** 阅读主题：light / sepia / dark */
    var readerTheme: String
        get() = sp.getString("reader_theme", "sepia")!!
        set(value) = sp.edit().putString("reader_theme", value).apply()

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