package com.localmusic.player.ui.playlist

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.localmusic.player.data.local.FavoritesRepository
import com.localmusic.player.ui.components.TrackRow
import com.localmusic.player.ui.player.MiniPlayerBar
import com.localmusic.player.ui.player.QueueModalSheet
import com.localmusic.player.viewmodel.PlayerViewModel

/**
 * 歌单详情页（T20）：顶部「播放全部」+ 顺序/随机切换；曲目列表。
 * - 失效曲目（本地文件被删）灰色 + ⚠️，点击提示「音源已失效」；
 * - 空歌单显示空状态插画 + 引导文案；
 * - 播放全部跳过失效曲目（首首失效则提示）；点击正常曲目从该曲整组播放；
 * - 访问不存在的歌单优雅降级（提示而非崩溃）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistDetailScreen(
    playlistId: String,
    onBack: () -> Unit,
    onOpenPlayer: () -> Unit,
    playerViewModel: PlayerViewModel = viewModel(),
) {
    val playlists by FavoritesRepository.playlists.collectAsState()
    val playbackState by playerViewModel.uiState.collectAsState()
    val queue by playerViewModel.queue.collectAsState()
    val context = LocalContext.current
    var shuffleMode by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }

    val playlist = playlists.firstOrNull { it.id == playlistId }

    // 访问不存在的歌单：优雅降级，不崩溃
    if (playlist == null) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(text = "歌单") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(imageVector = Icons.Filled.ArrowBack, contentDescription = "返回")
                        }
                    },
                )
            },
        ) { padding ->
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "歌单不存在或已删除",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    val tracks = playlist.tracks
    // 实时判定失效（本地文件存在性检查；歌单量级下开销可忽略）。validIndex 为过滤后序号，供点击整组播放。
    var validCount = 0
    val rows = tracks.map { t ->
        val invalid = FavoritesRepository.isTrackInvalid(t)
        val vi = if (invalid) -1 else validCount
        if (!invalid) validCount++
        Triple(t, invalid, vi)
    }
    val validTracks = rows.filter { !it.second }.map { it.first }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = playlist.name) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(imageVector = Icons.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
        bottomBar = {
            val current = playbackState.currentTrack
            if (current != null) {
                MiniPlayerBar(
                    track = current,
                    isPlaying = playbackState.isPlaying,
                    onToggle = playerViewModel::togglePlayPause,
                    onOpen = onOpenPlayer,
                    onOpenQueue = { showQueueSheet = true },
                )
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            // 顶部「播放全部」+ 顺序/随机切换
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = {
                        if (validTracks.isEmpty()) {
                            Toast.makeText(
                                context,
                                if (tracks.isEmpty()) "歌单是空的" else "歌单中的歌曲均已失效",
                                Toast.LENGTH_SHORT,
                            ).show()
                        } else {
                            playerViewModel.toggleShuffle(shuffleMode)
                            playerViewModel.playTracks(validTracks, 0)
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = null,
                    )
                    Spacer(modifier = Modifier.size(4.dp))
                    Text(text = "播放全部")
                }
                Spacer(modifier = Modifier.size(12.dp))
                IconButton(onClick = { shuffleMode = !shuffleMode }) {
                    Icon(
                        imageVector = Icons.Filled.Shuffle,
                        contentDescription = "随机播放",
                        tint = if (shuffleMode) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = if (shuffleMode) "随机" else "顺序",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (shuffleMode) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (tracks.isEmpty()) {
                EmptyPlaylistState()
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(rows, key = { _, r -> r.first.id }) { _, row ->
                        val (track, invalid, validIndex) = row
                        if (invalid) {
                            InvalidTrackRow(
                                track = track,
                                onClick = {
                                    Toast.makeText(context, "音源已失效", Toast.LENGTH_SHORT).show()
                                },
                            )
                        } else {
                            TrackRow(
                                track = track,
                                playbackState = playbackState,
                                onClick = {
                                    if (validIndex >= 0 && validIndex < validTracks.size) {
                                        playerViewModel.playTracks(validTracks, validIndex)
                                    }
                                },
                                onAddToQueue = { target ->
                                    playerViewModel.addToQueue(target)
                                    Toast.makeText(
                                        context,
                                        "已加入播放列表：${target.title}",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    QueueModalSheet(
        visible = showQueueSheet,
        onDismiss = { showQueueSheet = false },
        queue = queue,
        currentId = playbackState.currentTrack?.id,
        onSelect = { index -> playerViewModel.seekToIndex(index) },
        onDelete = { index -> playerViewModel.removeQueueItem(index) },
        onMove = { from, to -> playerViewModel.moveQueueItem(from, to) },
    )
}

/** 失效曲目行：灰色 + ⚠️，点击提示音源已失效 */
@Composable
private fun InvalidTrackRow(track: com.localmusic.player.model.Track, onClick: () -> Unit) {
    val gray = Color(0xFF9E9E9E)
    ListItem(
        headlineContent = {
            Text(text = track.title, color = gray)
        },
        supportingContent = {
            Text(text = "${track.artist} · 音源已失效", color = gray)
        },
        leadingContent = {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = "音源已失效",
                tint = gray,
            )
        },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** 空歌单状态：插画 + 引导文案 */
@Composable
private fun EmptyPlaylistState() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.MusicNote,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.size(96.dp),
        )
        Spacer(modifier = Modifier.size(16.dp))
        Text(
            text = "这个歌单还是空的",
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(modifier = Modifier.size(8.dp))
        Text(
            text = "在播放页点「添加到歌单」，把喜欢的歌曲收进来吧",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
