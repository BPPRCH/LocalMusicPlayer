package com.localmusic.player.ui.main

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.localmusic.player.ui.components.TrackRow
import com.localmusic.player.ui.player.MiniPlayerBar
import com.localmusic.player.ui.player.QueueModalSheet
import com.localmusic.player.viewmodel.LibraryViewModel
import com.localmusic.player.viewmodel.PlayerViewModel

/**
 * 组内曲目页（M1 文档 §5.1 detail/{type}/{key}）：
 * type = album | artist | folder；key = albumId / artistId / 目录路径。
 * 点击曲目：整组入队并从该曲播放（M1 文档 §5.2，保证上下曲连续）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailListScreen(
    type: String,
    key: String,
    onBack: () -> Unit,
    onOpenPlayer: () -> Unit,
    libraryViewModel: LibraryViewModel = viewModel(),
    playerViewModel: PlayerViewModel = viewModel(),
) {
    val uiState by libraryViewModel.uiState.collectAsState()
    val playbackState by playerViewModel.uiState.collectAsState()
    val queue by playerViewModel.queue.collectAsState()
    val context = LocalContext.current
    var showQueueSheet by remember { mutableStateOf(false) }

    val (title, tracks) = remember(uiState, type, key) {
        when (type) {
            "album" -> uiState.albums.find { it.albumId.toString() == key }
                ?.let { group -> group.name to group.tracks }
            "artist" -> uiState.artists.find { it.artistId.toString() == key }
                ?.let { group -> group.name to uiState.tracks.filter { track -> track.artistId.toString() == key } }
            else -> uiState.folders.find { it.dirPath == key }
                ?.let { group -> group.displayName to group.tracks }
        } ?: ("" to emptyList())
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = title.ifEmpty { "曲目" }) },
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
        LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
            itemsIndexed(tracks, key = { _, track -> track.id }) { index, track ->
                TrackRow(
                    track = track,
                    playbackState = playbackState,
                    onClick = { playerViewModel.playTracks(tracks, index) },
                    onAddToQueue = { target ->
                        val already = queue.any { it.id == target.id }
                        playerViewModel.addToQueue(target)
                        val message = if (already) {
                            "已在播放队列中"
                        } else {
                            "已加入播放列表：${target.title}"
                        }
                        android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
                    },
                )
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
