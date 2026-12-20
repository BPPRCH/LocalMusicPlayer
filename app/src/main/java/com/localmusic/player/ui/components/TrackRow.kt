package com.localmusic.player.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localmusic.player.model.PlaybackUiState
import com.localmusic.player.model.Track

/**
 * 通用曲目行：标题 / 歌手 / 时长 + 加入播放队列按钮（T5）；
 * 当前播放曲目标题高亮主色。
 * onClick = 整组入队并从该曲播放；onAddToQueue = 追加到当前队列末尾。
 */
@Composable
fun TrackRow(
    track: Track,
    playbackState: PlaybackUiState,
    onClick: () -> Unit,
    onAddToQueue: (Track) -> Unit,
) {
    val isCurrent = playbackState.currentTrack?.id == track.id
    ListItem(
        headlineContent = {
            Text(
                text = track.title,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else LocalContentColor.current,
            )
        },
        supportingContent = {
            // 12.19V3：歌手 + 音质角标（无损格式 / 码率；在线曲取已解析 qualityLabel）
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = track.artist,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                val badge = audioQualityBadge(track)
                if (badge != null) {
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        maxLines = 1,
                    )
                }
            }
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    // 12.19V2：在线曲搜索结果不带时长（SourceSong 无 durationMs=0）→ 显示占位符，不再误显 0:00
                    text = if (track.durationMs > 0L) formatDuration(track.durationMs) else "--:--",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.Gray,
                )
                IconButton(
                    onClick = { onAddToQueue(track) },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = "加入播放列表",
                        tint = Color.Gray,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/**
 * 12.19V3：曲目音质角标。
 * - 在线曲（remoteUrl 非空）：取已解析的 qualityLabel（如 192kbps / Hi-Res 无损），无则 null；
 * - 本地曲：无损扩展名（FLAC/WAV/APE/ALAC/AIFF）优先标格式，再拼码率；普通格式只显码率；
 *   两者都没有（码率未知且非无损）返回 null，不显示占位。
 */
internal fun audioQualityBadge(track: Track): String? {
    if (track.remoteUrl != null) return track.qualityLabel?.takeIf { it.isNotBlank() }
    val ext = track.path.substringAfterLast('.', "").lowercase()
    val lossless = when (ext) {
        "flac" -> "FLAC"
        "wav" -> "WAV"
        "ape" -> "APE"
        "alac" -> "ALAC"
        "aiff", "aif" -> "AIFF"
        else -> null
    }
    val rate = track.bitrateKbps?.takeIf { it > 0 }?.let { "${it}kbps" }
    return when {
        lossless != null && rate != null -> "$lossless · $rate"
        lossless != null -> lossless
        else -> rate
    }
}

internal fun formatDuration(ms: Long): String {
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
