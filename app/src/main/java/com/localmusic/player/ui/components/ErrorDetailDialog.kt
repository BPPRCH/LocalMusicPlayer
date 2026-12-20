package com.localmusic.player.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.localmusic.player.util.PluginError

/**
 * 持久化错误详情对话框（T15.1）：替代自动消失的 Toast。
 *
 * - 不随点击外部/返回键关闭（onDismissRequest 空实现），只能点「关闭」按钮手动关闭；
 * - 展示：错误码 + 可读描述 + 发生时间 + 完整异常消息 + JS 堆栈（如有）；
 * - 「复制详情」一键把完整内容写入剪贴板。
 */
@Composable
fun ErrorDetailDialog(
    error: PluginError,
    title: String = "播放失败",
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { /* 不自动消失：必须手动关闭 */ },
        title = { Text(text = "$title（${error.code}）") },
        text = {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState()),
            ) {
                FieldText("错误码", "${error.code}（${error.description}）")
                FieldText("发生时间", error.formattedTime)
                FieldText("异常信息", error.message)
                if (!error.jsStack.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "JS 堆栈：",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = error.jsStack,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    copyToClipboard(context, error.fullText())
                    copied = true
                },
            ) { Text(text = if (copied) "已复制" else "复制详情") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(text = "关闭") }
        },
    )
}

@Composable
private fun FieldText(label: String, value: String) {
    Spacer(modifier = Modifier.height(6.dp))
    Text(
        text = "$label：$value",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

/** 写入剪贴板（错误详情 / 调试日志共用） */
fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("LocalMusicPlayer", text))
}
