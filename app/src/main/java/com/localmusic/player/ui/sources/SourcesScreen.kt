package com.localmusic.player.ui.sources

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.lifecycle.viewmodel.compose.viewModel
import com.localmusic.player.data.source.SourceRegistry
import com.localmusic.player.data.source.SourceType
import com.localmusic.player.data.source.SubscriptionPlugin
import com.localmusic.player.viewmodel.LibraryViewModel
import kotlinx.coroutines.launch

/** MusicFree 官方订阅源（用于「导入订阅源」的默认地址，用户可改） */
private const val OFFICIAL_SUBSCRIPTION_URL =
    "https://gitee.com/maotoumao/MusicFreePlugins/raw/master/plugins.json"

/**
 * 音源管理（T10/M3 前置）：导入（本地 SAF / URL）、启用禁用、删除。
 * 合规：App 不内置任何平台接口；导入失败明确报错，脚本型音源状态可见（执行引擎待接入）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourcesScreen(
    onBack: () -> Unit,
    libraryViewModel: LibraryViewModel = viewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sources by SourceRegistry.sources.collectAsState()
    LaunchedEffect(Unit) { SourceRegistry.load(context) }

    var showUrlDialog by remember { mutableStateOf(false) }
    var showSubscriptionDialog by remember { mutableStateOf(false) }
    var subscriptionPlugins by remember { mutableStateOf<List<SubscriptionPlugin>?>(null) }
    var importError by remember { mutableStateOf<String?>(null) }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val content = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader()?.use { it.readText() }
                    ?: throw IllegalStateException("无法读取所选文件")
                val name = uri.lastPathSegment ?: "imported.json"
                val installed = SourceRegistry.import(context, name, content)
                Toast.makeText(context, "已导入：${installed.name}", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                importError = e.message ?: "导入失败"
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = "音源管理") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(imageVector = Icons.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState()),
        ) {
            Text(
                text = "合规提示：App 不内置任何平台接口；所有音源由用户自行导入并承担其来源合法性，" +
                    "请仅使用拥有合法授权的音源。导入失败会有明确提示。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
            Text(
                text = "音源类型说明：①JSON 配置型（声明式接口描述）；" +
                    "②JS 脚本型（MusicFree 插件，基于 QuickJS 引擎执行，" +
                    "可直接导入 MusicFree 订阅源下的单平台插件）。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                Button(
                    onClick = {
                        filePicker.launch("*/*")
                    },
                    modifier = Modifier.weight(1f),
                ) { Text(text = "导入本地文件") }
                OutlinedButton(
                    onClick = { showUrlDialog = true },
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 8.dp),
                ) { Text(text = "URL 导入") }
            }
            OutlinedButton(
                onClick = { showSubscriptionDialog = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) { Text(text = "导入 MusicFree 订阅源") }
            OutlinedButton(
                onClick = {
                    scope.launch {
                        try {
                            val installed = SourceRegistry.importBuiltinSample(context)
                            Toast.makeText(
                                context,
                                "已导入内置示例：${installed.name}（未混淆版）",
                                Toast.LENGTH_SHORT,
                            ).show()
                        } catch (e: Exception) {
                            importError = e.message ?: "内置示例导入失败"
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) { Text(text = "导入内置示例插件（bilibili·未混淆）") }

            if (sources.isEmpty()) {
                Text(
                    text = "尚未导入音源。导入 .json 配置型音源或 MusicFree 脚本插件（.js）即可启用在线搜索与播放。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            } else {
                sources.forEach { source ->
                    ListItem(
                        headlineContent = { Text(text = source.name) },
                        supportingContent = {
                            val typeLabel = when (source.type) {
                                SourceType.JSON_CONFIG -> "JSON 配置型"
                                SourceType.SCRIPT_JS -> "脚本型（MusicFree）"
                            }
                            Text(
                                text = "$typeLabel · v${source.version} · " +
                                    if (source.enabled) "已启用" else "已禁用",
                            )
                        },
                        trailingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(
                                    checked = source.enabled,
                                    onCheckedChange = { checked ->
                                        SourceRegistry.setEnabled(context, source.id, checked)
                                    },
                                )
                                IconButton(onClick = {
                                    SourceRegistry.delete(context, source.id)
                                    Toast.makeText(context, "已删除音源", Toast.LENGTH_SHORT).show()
                                }) {
                                    Icon(
                                        imageVector = Icons.Filled.Delete,
                                        contentDescription = "删除音源",
                                    )
                                }
                            }
                        },
                    )
                }
            }
        }
    }

    if (showUrlDialog) {
        var urlInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showUrlDialog = false },
            title = { Text(text = "URL 导入音源") },
            text = {
                Column {
                    Text(
                        text = "粘贴音源配置或脚本地址（.json / .js），将下载内容导入。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        placeholder = { Text(text = "https://…") },
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (urlInput.isBlank()) return@TextButton
                    scope.launch {
                        try {
                            val installed = SourceRegistry.importFromUrl(context, urlInput.trim())
                            Toast.makeText(
                                context,
                                "已导入：${installed.name}",
                                Toast.LENGTH_SHORT,
                            ).show()
                            showUrlDialog = false
                        } catch (e: Exception) {
                            importError = e.message ?: "URL 导入失败"
                        }
                    }
                }) { Text(text = "导入") }
            },
            dismissButton = {
                TextButton(onClick = { showUrlDialog = false }) { Text(text = "取消") }
            },
        )
    }

    if (showSubscriptionDialog) {
        var subUrlInput by remember { mutableStateOf(OFFICIAL_SUBSCRIPTION_URL) }
        AlertDialog(
            onDismissRequest = { showSubscriptionDialog = false },
            title = { Text(text = "导入 MusicFree 订阅源") },
            text = {
                Column {
                    Text(
                        text = "粘贴订阅源 plugins.json 地址，将列出其中插件供选择导入。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = subUrlInput,
                        onValueChange = { subUrlInput = it },
                        placeholder = { Text(text = "https://…/plugins.json") },
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (subUrlInput.isBlank()) return@TextButton
                    scope.launch {
                        try {
                            subscriptionPlugins = SourceRegistry.fetchSubscription(subUrlInput.trim())
                            showSubscriptionDialog = false
                        } catch (e: Exception) {
                            importError = e.message ?: "订阅源获取失败"
                        }
                    }
                }) { Text(text = "获取插件列表") }
            },
            dismissButton = {
                TextButton(onClick = { showSubscriptionDialog = false }) { Text(text = "取消") }
            },
        )
    }

    subscriptionPlugins?.let { plugins ->
        AlertDialog(
            onDismissRequest = { subscriptionPlugins = null },
            title = { Text(text = "选择要导入的插件") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    plugins.forEach { p ->
                        ListItem(
                            headlineContent = { Text(text = p.name) },
                            supportingContent = { Text(text = "v${p.version}") },
                            modifier = Modifier.clickable {
                                scope.launch {
                                    try {
                                        val installed = SourceRegistry.importFromUrl(context, p.url)
                                        Toast.makeText(context, "已导入：${installed.name}", Toast.LENGTH_SHORT).show()
                                        subscriptionPlugins = null
                                    } catch (e: Exception) {
                                        importError = e.message ?: "插件导入失败"
                                        subscriptionPlugins = null
                                    }
                                }
                            },
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { subscriptionPlugins = null }) { Text(text = "关闭") }
            },
        )
    }

    importError?.let { message ->
        AlertDialog(
            onDismissRequest = { importError = null },
            title = { Text(text = "导入失败") },
            text = { Text(text = message) },
            confirmButton = {
                TextButton(onClick = { importError = null }) { Text(text = "知道了") }
            },
        )
    }
}
