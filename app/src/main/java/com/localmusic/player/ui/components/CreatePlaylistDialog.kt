package com.localmusic.player.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.localmusic.player.data.local.PlaylistOpResult

/**
 * 新建歌单输入对话框（T20 起，T23 提为公共组件供「添加到歌单」弹窗与「歌单」Tab 共用）。
 * 空名 / 重名 / 超长（>20 字符）校验；[onCreate] 返回结构化结果驱动错误提示，成功即 [onCreated]。
 */
@Composable
fun CreatePlaylistDialog(
    onCreate: (String) -> PlaylistOpResult,
    onCreated: () -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "新建歌单") },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; error = null },
                    label = { Text(text = "歌单名") },
                    singleLine = true,
                    isError = error != null,
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    when (val r = onCreate(name)) {
                        is PlaylistOpResult.Created -> onCreated()
                        PlaylistOpResult.EmptyName -> error = "歌单名不能为空"
                        PlaylistOpResult.DuplicateName -> error = "歌单名已存在"
                        PlaylistOpResult.NameTooLong -> error = "歌单名最长 20 字符"
                        else -> error = "创建失败，请重试"
                    }
                },
            ) { Text(text = "创建") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(text = "取消") }
        },
    )
}
