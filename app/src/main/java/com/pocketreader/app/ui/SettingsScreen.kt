package com.pocketreader.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.pocketreader.app.App
import com.pocketreader.app.settings.TranslateEngine

/** 设置：翻译引擎 / 腾讯云密钥 / 目标语言 / 自定义接口模板 / 在线兜底开关 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val settings = (context.applicationContext as App).container.settings

    // 用 Compose 状态镜像 SharedPreferences：界面即时响应，写入时同步持久化
    var engine by remember { mutableStateOf(settings.engine) }
    var targetLang by remember { mutableStateOf(settings.targetLang) }
    var customTemplate by remember { mutableStateOf(settings.customTemplate) }
    var tencentSecretId by remember { mutableStateOf(settings.tencentSecretId) }
    var tencentSecretKey by remember { mutableStateOf(settings.tencentSecretKey) }
    var tencentRegion by remember { mutableStateOf(settings.tencentRegion) }
    var onlineWordFallback by remember { mutableStateOf(settings.onlineWordFallback) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SectionTitle("翻译引擎")
            TranslateEngine.entries.forEach { option ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            engine = option
                            settings.engine = option
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = engine == option,
                        onClick = {
                            engine = option
                            settings.engine = option
                        },
                    )
                    Text(option.label)
                }
            }

            if (engine == TranslateEngine.TENCENT) {
                HorizontalDivider()
                SectionTitle("腾讯云配置（机器翻译 TMT）")
                OutlinedTextField(
                    value = tencentSecretId,
                    onValueChange = {
                        tencentSecretId = it
                        settings.tencentSecretId = it
                    },
                    singleLine = true,
                    label = { Text("SecretId") },
                    placeholder = { Text("AKID 开头的一串字符") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = tencentSecretKey,
                    onValueChange = {
                        tencentSecretKey = it
                        settings.tencentSecretKey = it
                    },
                    singleLine = true,
                    label = { Text("SecretKey") },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = tencentRegion,
                    onValueChange = {
                        tencentRegion = it
                        settings.tencentRegion = it
                    },
                    singleLine = true,
                    label = { Text("地域 Region") },
                    placeholder = { Text("ap-guangzhou") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "密钥在「腾讯云控制台 → 访问管理 → API 密钥管理」创建；" +
                        "需开通「机器翻译」服务并领取免费额度。仅保存在本机，不上传。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }

            HorizontalDivider()
            SectionTitle("目标语言")
            OutlinedTextField(
                value = targetLang,
                onValueChange = {
                    targetLang = it
                    settings.targetLang = it
                },
                singleLine = true,
                placeholder = { Text("如 zh-CN / en / ja") },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "语言代码格式：中英混合时目标中文用 zh-CN，整句译为英文用 en",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline,
            )

            HorizontalDivider()
            SectionTitle("自定义翻译接口（可选）")
            OutlinedTextField(
                value = customTemplate,
                onValueChange = {
                    customTemplate = it
                    settings.customTemplate = it
                },
                minLines = 2,
                placeholder = {
                    Text("https://your-server/translate?q={text}&to={to}&from={from}")
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "模板支持 {text} {to} {from} 占位符；响应兼容纯文本 / {\"translatedText\":…} / [\"译文\",…]",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline,
            )

            HorizontalDivider()
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("词典未命中时在线翻译单词")
                    Text(
                        "开启后，单击查词若本地词典无结果会自动调用在线翻译",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                }
                Switch(
                    checked = onlineWordFallback,
                    onCheckedChange = {
                        onlineWordFallback = it
                        settings.onlineWordFallback = it
                    },
                )
            }

            HorizontalDivider()
            SectionTitle("使用说明")
            Text(
                "· 单击句中的单词 → 本地词典释义（可在线兜底）\n" +
                    "· 快速双击单词 → 自动选取整句并在线翻译\n" +
                    "· 阅读页全屏沉浸，控制栏在下端：上一章/目录/进度/字号/主题\n" +
                    "· 阅读位置自动记忆，重新打开从上次位置继续\n" +
                    "· 腾讯云翻译需在「腾讯云控制台」开通机器翻译并填写密钥（配置持久保存）；\n" +
                    "· 自定义接口可接入自建 LibreTranslate 等服务",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline,
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}