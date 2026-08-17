package com.pocketreader.app.net

import com.pocketreader.app.settings.SettingsRepo
import com.pocketreader.app.settings.TranslateEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * 在线翻译服务。
 *
 * - TENCENT：腾讯云机器翻译 tmt.tencentcloudapi.com（TC3-HMAC-SHA256 签名，
 *   需在设置中填写 SecretId / SecretKey；配置记忆化，重新进入软件无需重填）
 * - CUSTOM：用户自填 URL 模板，支持 {text} {to} {from} 占位符，
 *   响应支持 纯文本 / {"translatedText":...} / [“译文”,...] 三种形态
 */
class TranslationService(
    private val client: OkHttpClient,
    private val settings: SettingsRepo,
) {

    suspend fun translate(text: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val target = settings.targetLang.ifBlank { "zh-CN" }
            when (settings.engine) {
                TranslateEngine.TENCENT -> tencent(text, target)
                TranslateEngine.CUSTOM -> custom(text, target)
            }
        }
    }

    private fun get(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36",
            )
            .header("Accept", "*/*")
            .build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("翻译接口返回 HTTP ${resp.code}")
            return resp.body?.string() ?: throw IllegalStateException("翻译接口返回空响应")
        }
    }

    // ---------------------------------------------------------------- 腾讯云翻译

    companion object {
        private const val TENCENT_HOST = "tmt.tencentcloudapi.com"
        private const val TENCENT_SERVICE = "tmt"
        private const val TENCENT_ACTION = "TextTranslate"
        private const val TENCENT_VERSION = "2018-03-21"
    }

    /** 腾讯云机器翻译（TC3-HMAC-SHA256 签名） */
    private fun tencent(text: String, target: String): String {
        val secretId = settings.tencentSecretId
        val secretKey = settings.tencentSecretKey
        if (secretId.isBlank() || secretKey.isBlank()) {
            throw IllegalStateException(
                "请先在“设置→翻译引擎”中填写腾讯云 SecretId 与 SecretKey" +
                    "（腾讯云控制台 → 访问管理 → API 密钥管理）"
            )
        }
        val region = settings.tencentRegion.ifBlank { "ap-guangzhou" }

        // 单次请求源文本上限 2000 字节，超出则按字符边界截断
        var source = text
        while (source.toByteArray(Charsets.UTF_8).size > 1900 && source.isNotEmpty()) {
            source = source.dropLast(1)
        }

        val payload = JSONObject()
            .put("SourceText", source)
            .put("Source", "auto")
            .put("Target", tencentLang(target))
            .put("ProjectId", 0)
            .toString()
        val timestamp = System.currentTimeMillis() / 1000
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date(timestamp * 1000))

        // ── TC3 签名 ────────────────────────────────────────────────────────
        val hashedPayload = sha256Hex(payload.toByteArray(Charsets.UTF_8))
        val canonicalHeaders = "content-type:application/json; charset=utf-8\nhost:$TENCENT_HOST\n"
        val signedHeaders = "content-type;host"
        val canonicalRequest =
            "POST\n/\n\n$canonicalHeaders\n$signedHeaders\n$hashedPayload"
        val credentialScope = "$date/$TENCENT_SERVICE/tc3_request"
        val stringToSign = "TC3-HMAC-SHA256\n$timestamp\n$credentialScope\n" +
            sha256Hex(canonicalRequest.toByteArray(Charsets.UTF_8))

        val secretDate = hmacSha256(("TC3$secretKey").toByteArray(Charsets.UTF_8), date)
        val secretService = hmacSha256(secretDate, TENCENT_SERVICE)
        val secretSigning = hmacSha256(secretService, "tc3_request")
        val signature = hex(hmacSha256(secretSigning, stringToSign))
        val authorization = "TC3-HMAC-SHA256 Credential=$secretId/$credentialScope, " +
            "SignedHeaders=$signedHeaders, Signature=$signature"

        val request = Request.Builder()
            .url("https://$TENCENT_HOST/")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("Authorization", authorization)
            .header("Content-Type", "application/json; charset=utf-8")
            .header("Host", TENCENT_HOST)
            .header("X-TC-Action", TENCENT_ACTION)
            .header("X-TC-Version", TENCENT_VERSION)
            .header("X-TC-Timestamp", timestamp.toString())
            .header("X-TC-Region", region)
            .build()
        client.newCall(request).execute().use { resp ->
            val body = resp.body?.string()
                ?: throw IllegalStateException("腾讯翻译返回空响应")
            val response = JSONObject(body).optJSONObject("Response")
                ?: throw IllegalStateException("腾讯翻译响应异常：${body.take(200)}")
            response.optJSONObject("Error")?.let { err ->
                throw IllegalStateException(
                    "腾讯翻译失败：${err.optString("Code")} ${err.optString("Message")}"
                )
            }
            return response.optString("TargetText").trim()
                .ifEmpty { throw IllegalStateException("腾讯翻译未返回译文") }
        }
    }

    /** 把设置里的语言代码映射为腾讯 TMT 的 Target 值（zh-CN/zh-TW/zh-HK → zh） */
    private fun tencentLang(target: String): String = when {
        target.startsWith("zh", ignoreCase = true) -> "zh"
        target.isBlank() -> "zh"
        else -> target.lowercase(Locale.US)
    }

    private fun sha256Hex(data: ByteArray): String =
        hex(MessageDigest.getInstance("SHA-256").digest(data))

    private fun hmacSha256(key: ByteArray, data: String): ByteArray =
        Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(key, "HmacSHA256"))
            doFinal(data.toByteArray(Charsets.UTF_8))
        }

    private fun hex(bytes: ByteArray): String =
        bytes.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    private fun custom(text: String, target: String): String {
        val tpl = settings.customTemplate
        if (tpl.isBlank() || !tpl.contains("{text}")) {
            throw IllegalStateException("自定义接口模板必须包含 {text} 占位符")
        }
        val url = tpl
            .replace("{text}", URLEncoder.encode(text, "UTF-8"))
            .replace("{to}", URLEncoder.encode(target, "UTF-8"))
            .replace("{from}", "auto")
        val body = get(url).trim()
        if (body.startsWith("{")) {
            val o = JSONObject(body)
            o.optString("translatedText").takeIf { it.isNotBlank() }?.let { return it }
            o.optJSONObject("data")?.optJSONArray("translations")
                ?.optJSONObject(0)?.optString("translatedText")
                ?.takeIf { it.isNotBlank() }?.let { return it }
        } else if (body.startsWith("[")) {
            val a = JSONArray(body)
            a.optString(0).takeIf { it.isNotBlank() }?.let { return it }
        }
        return body
    }
}