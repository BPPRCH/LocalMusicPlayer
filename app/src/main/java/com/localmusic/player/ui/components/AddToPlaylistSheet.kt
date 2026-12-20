package com.localmusic.player.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.localmusic.player.data.local.PlaylistOpResult
import com.localmusic.player.model.Playlist
import com.localmusic.player.model.Track
import com.localmusic.player.model.isSameSong

/**
 * 「添加到歌单」底部弹窗（T19 起步，T20 加「新建歌单」）。
 * - 列出所有歌单（含系统「我的收藏」）；已在歌单中的条目显示 ✅，点击在添加/移除间切换；
 * - 底部固定「新建歌单」按钮：空名 / 重名 / 超长（>20 字符）校验，创建成功自动添加当前歌曲。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistSheet(
    track: Track,
    playlists: List<Playlist>,
    onDismiss: () -> Unit,
    onTogglePlaylist: (Playlist) -> Unit,
    onCreatePlaylist: (String) -> PlaylistOpResult,
) {
    var showCreateDialog by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "添加到歌单",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Text(
                text = track.title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            if (playlists.isEmpty()) {
                Text(
                    text = "暂无歌单",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                ) {
                    items(playlists, key = { it.id }) { playlist ->
                        val contained = playlist.tracks.any { it.isSameSong(track) }
                        ListItem(
                            headlineContent = { Text(text = playlist.name) },
                            supportingContent = {
                                if (playlist.isSystem) {
                                    Text(
                                        text = "系统歌单 · 不可删除",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                            trailingContent = {
                                if (contained) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = "已添加",
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            },
                            modifier = Modifier.clickable { onTogglePlaylist(playlist) },
                        )
                    }
                }
            }
            // T20：底部固定「新建歌单」按钮（弹窗底部常驻，不随列表滚动）
            OutlinedButton(
                onClick = { showCreateDialog = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = null,
                    modifier = Modifier.height(18.dp),
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(text = "新建歌单")
            }
        }
    }

    if (showCreateDialog) {
        CreatePlaylistDialog(
            onCreate = onCreatePlaylist,
            onCreated = { showCreateDialog = false },
            onDismiss = { showCreateDialog = false },
        )
    }
}
