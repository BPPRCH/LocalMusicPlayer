package com.localmusic.player.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.localmusic.player.data.local.AppPreferences
import com.localmusic.player.ui.components.copyToClipboard
import com.localmusic.player.util.DebugLog
import com.localmusic.player.util.ErrorCodes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 调试日志页（T15.1）：展示 [DebugLog] 记录的最多 50 条插件相关事件
 * （加载 / 搜索 / getMediaSource 调用 / 播放 / 错误），每条含时间戳 + 模块 + 级别 +
 * 错误码（原始码 + 可读描述）+ 详情。支持一键复制全部、导出为文本文件、清空、
 * 查看完整错误码对照表。
 *
 * 入口：设置 → 关于/高级 → 调试日志。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebugLogScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val events by DebugLog.events.collectAsState()
    val playStats by AppPreferences.playStatsFlow(context).collectAsState(
        initial = AppPreferences.PlayStats(0, 0),
    )
    var showCodeTable by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(DebugLog.exportText().toByteArray(Charsets.UTF_8))
                        } != null
                    }.getOrDefault(false)
                }
                snackbarHostState.showSnackbar(if (ok) "已导出日志文件" else "导出失败")
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = "调试日志（${events.size}）") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(imageVector = Icons.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                TextButton(
                    onClick = {
                        copyToClipboard(context, DebugLog.exportText())
                        scope.launch { snackbarHostState.showSnackbar("已复制全部日志") }
                    },
                ) { Text(text = "复制全部") }
                TextButton(
                    onClick = { exportLauncher.launch("LocalMusicPlayer_debug_log.txt") },
                ) { Text(text = "导出文件") }
                TextButton(onClick = { showCodeTable = true }) { Text(text = "错误码表") }
                TextButton(onClick = { DebugLog.clear() }) { Text(text = "清空") }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
            )

            // T18：播放成功率本地统计（持久化）
            Text(
                text = "播放成功率：${playStats.successRatePercent}%（成功 ${playStats.success} / 失败 ${playStats.fail}）",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
            )

            if (events.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "暂无插件相关日志\n（执行一次搜索 / 播放后返回此处查看）",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(events) { event -> EventRow(event) }
                }
            }
        }
    }

    if (showCodeTable) {
        CodeTableDialog(onDismiss = { showCodeTable = false })
    }
}

/** 单条日志事件行：时间戳 + 级别 + 模块 + 错误码（原始码 + 描述）+ 详情 */
@Composable
private fun EventRow(event: DebugLog.Event) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = event.level.label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = levelColor(event.level),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = event.formattedTime,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = event.module,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        event.code?.let { code ->
            Text(
                text = "$code（${ErrorCodes.describe(code)}）",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Text(
            text = event.detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f)),
    )
}

@Composable
private fun levelColor(level: DebugLog.Level): Color = when (level) {
    DebugLog.Level.ERROR -> MaterialTheme.colorScheme.error
    DebugLog.Level.WARN -> Color(0xFFB26A00)
    DebugLog.Level.INFO -> MaterialTheme.colorScheme.onSurfaceVariant
}

/** 错误码对照表对话框：原始码 + 可读描述 */
@Composable
private fun CodeTableDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "错误码对照表") },
        text = {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .height(400.dp),
            ) {
                ErrorCodes.all.forEach { (code, desc) ->
                    Text(
                        text = "$code　$desc",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                    Spacer(modifier = Modifier.size(2.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(text = "关闭") }
        },
    )
}
