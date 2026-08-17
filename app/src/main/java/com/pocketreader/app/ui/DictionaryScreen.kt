package com.pocketreader.app.ui

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.documentfile.provider.DocumentFile
import com.pocketreader.app.App
import com.pocketreader.app.data.db.DictMeta
import kotlinx.coroutines.launch

/** 词典管理：导入（TSV / StarDict）、删除、词条统计 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DictionaryScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val container = (context.applicationContext as App).container
    val metas by container.dictionaries.observeMetas().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()

    var importing by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<DictMeta?>(null) }
    var showImportMenu by remember { mutableStateOf(false) }

    fun displayName(uri: Uri): String = runCatching {
        context.contentResolver.query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null,
        )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: "未命名"

    val tsvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) scope.launch {
            importing = true
            importText = "正在解析词典…"
            val name = displayName(uri).substringBeforeLast('.').ifBlank { "TSV 词典" }
            runCatching {
                container.dictionaries.importTsv(uri, name) { n -> importText = "已导入 $n 条词条" }
            }.onFailure { error = it.message ?: "导入失败" }
            importing = false
        }
    }

    val dirLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) scope.launch {
            importing = true
            importText = "正在解析词典…"
            val name = DocumentFile.fromTreeUri(context, uri)?.name
                ?.substringBeforeLast('.')?.ifBlank { null } ?: "StarDict 词典"
            runCatching {
                container.dictionaries.importStarDict(uri, name) { done, total ->
                    importText = "已导入 $done / $total 条词条"
                }
            }.onFailure { error = it.message ?: "导入失败" }
            importing = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("词典管理") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showImportMenu = true },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("导入词典") },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            if (metas.isEmpty()) {
                Column(
                    Modifier.align(Alignment.Center).padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        Icons.Default.MenuBook,
                        contentDescription = null,
                        modifier = Modifier.padding(bottom = 8.dp),
                        tint = MaterialTheme.colorScheme.outline,
                    )
                    Text(
                        "尚未导入词典",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.outline,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "支持两种格式：\nTSV 文本（单词<Tab>释义，每行一条）\nStarDict（.ifo/.idx/.dict 家族）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(metas, key = { it.id }) { meta ->
                        Card(Modifier.fillMaxWidth()) {
                            Row(
                                Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(meta.name, style = MaterialTheme.typography.titleMedium)
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "格式：${if (meta.format == "tsv") "TSV 文本" else "StarDict"} · ${meta.entryCount} 条词条",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.outline,
                                    )
                                }
                                IconButton(onClick = { deleteTarget = meta }) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "删除",
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (importing) {
                Dialog(onDismissRequest = {}) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                    ) {
                        Column(
                            Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(16.dp))
                            Text(importText, style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "导入大词典需数分钟，请勿退出",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.outline,
                            )
                        }
                    }
                }
            }

            error?.let { msg ->
                AlertDialog(
                    onDismissRequest = { error = null },
                    title = { Text("导入失败") },
                    text = { Text(msg) },
                    confirmButton = {
                        TextButton(onClick = { error = null }) { Text("好") }
                    },
                )
            }
        }
    }

    deleteTarget?.let { meta ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除词典") },
            text = { Text("确定删除「${meta.name}」？共 ${meta.entryCount} 条词条将被移除。") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { container.dictionaries.delete(meta) }
                    deleteTarget = null
                }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("取消") }
            },
        )
    }

    if (showImportMenu) {
        ModalBottomSheet(onDismissRequest = { showImportMenu = false }) {
            Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
                ListItem(
                    headlineContent = { Text("TSV 文本词典（.txt / .tsv）") },
                    supportingContent = { Text("每行：单词<Tab>释义，UTF-8 编码") },
                    leadingContent = { Icon(Icons.Default.Description, contentDescription = null) },
                    modifier = Modifier.clickable {
                        showImportMenu = false
                        tsvLauncher.launch(arrayOf("*/*"))
                    },
                )
                HorizontalDivider()
                ListItem(
                    headlineContent = { Text("StarDict 词典（选择整个目录）") },
                    supportingContent = { Text("目录内须含 .ifo / .idx / .dict（或 .dict.dz）") },
                    leadingContent = { Icon(Icons.Default.FolderOpen, contentDescription = null) },
                    modifier = Modifier.clickable {
                        showImportMenu = false
                        dirLauncher.launch(null)
                    },
                )
            }
        }
    }
}