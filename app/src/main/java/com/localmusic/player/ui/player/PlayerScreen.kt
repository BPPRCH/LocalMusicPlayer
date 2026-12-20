package com.localmusic.player.ui.player

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.localmusic.player.R
import com.localmusic.player.data.local.FavoritesRepository
import com.localmusic.player.data.local.PlaylistOpResult
import com.localmusic.player.data.source.InstalledSource
import com.localmusic.player.data.source.SourceRegistry
import com.localmusic.player.model.Track
import com.localmusic.player.model.isSameSong
import com.localmusic.player.ui.components.AddToPlaylistSheet
import com.localmusic.player.ui.components.CoverImages
import com.localmusic.player.ui.components.FavoriteButton
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.Player
import coil.compose.AsyncImage
import com.localmusic.player.ui.components.copyToClipboard
import com.localmusic.player.ui.components.formatDuration
import com.localmusic.player.util.ErrorCodes
import com.localmusic.player.viewmodel.PlayerViewModel
import kotlinx.coroutines.delay

/**
 * 全屏播放页（M1 文档 §5.1 / §5.2）：封面 / 标题歌手 / 进度条 / 播放控制。
 * 全部状态来自 PlayerRepository 冻结接口的 StateFlow，UI 无播放器引用。
 * fatalError（M1 兜底彻底失败）在此消费为对话框：重试 / 跳过，二选一关闭（零静默失败）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    onBack: () -> Unit,
    playerViewModel: PlayerViewModel = viewModel(),
) {
    val state by playerViewModel.uiState.collectAsState()
    val lyrics by playerViewModel.lyrics.collectAsState()
    val sleepEndAtMs by playerViewModel.sleepEndAtMs.collectAsState()
    // 12.19V4：倍速档位（0.5x–2.0x）
    val speed by playerViewModel.playbackSpeed.collectAsState()
    val context = LocalContext.current
    // 12.19V5：切音质 / 换源的状态、消息与弹窗开关
    val switching by playerViewModel.mediaSwitching.collectAsState()
    val switchMessage by playerViewModel.switchMessage.collectAsState()
    val sources by SourceRegistry.sources.collectAsState()
    var showQualityDialog by remember { mutableStateOf(false) }
    LaunchedEffect(switchMessage) {
        switchMessage?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            playerViewModel.clearSwitchMessage()
        }
    }
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    var showLyrics by remember { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }
    val track = state.currentTrack
    // T19：收藏状态（反应式）+ 加歌单弹窗开关
    val playlists by FavoritesRepository.playlists.collectAsState()
    // T20 P0 修复：isFavorite 必须从 collectAsState 的 playlists 派生（读取 Compose snapshot state），
    // 而非直接调 FavoritesRepository.isFavorite（读 StateFlow.value，非 snapshot state）。
    // 否则收藏操作更新 StateFlow 时 playlists 未被读取，不触发 recomposition，爱心视觉不刷新，
    // 表现为「点一次后再点取消无响应」。派生后连续点击每次都会 recompose 并正确切换。
    val isFavorite = track?.let { t ->
        playlists.firstOrNull { it.id == FavoritesRepository.FAVORITES_ID }
            ?.tracks?.any { tr -> tr.isSameSong(t) } == true
    } ?: false
    var showAddToPlaylist by remember { mutableStateOf(false) }
    // 定时剩余显示的 1s 节拍：激活时才走表，未激活/到期即停
    val nowMs by produceState(
        initialValue = System.currentTimeMillis(),
        key1 = sleepEndAtMs,
    ) {
        while (sleepEndAtMs != null) {
            value = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column {
            TopAppBar(
                title = { Text(text = "正在播放") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(imageVector = Icons.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { showLyrics = !showLyrics },
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        track == null -> Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(16.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MusicNote,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.size(96.dp),
                            )
                        }
                        // T7：点击封面/歌词区切换；拖动进度条时 positionMs 同步驱动歌词跳转
                        showLyrics -> LyricsPanel(
                            lines = lyrics.lines,
                            positionMs = state.positionMs,
                            modifier = Modifier.fillMaxSize(),
                        )
                        else -> AsyncImage(
                            // 在线曲用 coverUrl；本地曲缓存封面优先（T12 自动补全）
                            model = track.coverUrl ?: CoverImages.model(context, track.albumId),
                            contentDescription = "专辑封面（点击切换歌词）",
                            contentScale = ContentScale.Crop,
                            placeholder = painterResource(R.drawable.ic_music_placeholder),
                            error = painterResource(R.drawable.ic_music_placeholder),
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = track?.title ?: "未在播放",
                        style = MaterialTheme.typography.headlineSmall,
                        maxLines = 1,
                    )
                    Text(
                        text = track?.artist ?: "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                // T19：收藏（左）+ 添加到歌单（右）；无当前曲目时不渲染
                if (track != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FavoriteButton(
                            isFavorite = isFavorite,
                            onClick = { FavoritesRepository.toggleFavorite(track) },
                        )
                        // 12.19V5：在线曲显示「音质」入口（当前码率 / 自动），点开选档位或换源
                        if (track.remoteUrl != null) {
                            TextButton(
                                onClick = { showQualityDialog = true },
                                enabled = !switching,
                            ) {
                                Text(
                                    text = if (switching) "切换中…" else "音质 ${track.qualityLabel ?: "自动"}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        // 12.19V4：倍速切换（点一次升一档循环）
                        TextButton(onClick = { playerViewModel.cyclePlaybackSpeed() }) {
                            Text(
                                text = "倍速 ${formatSpeedLabel(speed)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (speed == 1.0f) MaterialTheme.colorScheme.onSurfaceVariant
                                else MaterialTheme.colorScheme.primary,
                            )
                        }
                        IconButton(onClick = { showAddToPlaylist = true }) {
                            Icon(
                                imageVector = Icons.Filled.PlaylistAdd,
                                contentDescription = "添加到歌单",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Column {
                    Slider(
                        value = when {
                            dragging -> dragValue
                            state.durationMs > 0 -> state.positionMs.toFloat()
                            else -> 0f
                        },
                        valueRange = 0f..state.durationMs.coerceAtLeast(1).toFloat(),
                        onValueChange = {
                            dragging = true
                            dragValue = it
                        },
                        onValueChangeFinished = {
                            dragging = false
                            playerViewModel.seekTo(dragValue.toLong())
                        },
                        enabled = state.durationMs > 0,
                    )
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = formatDuration(state.positionMs),
                            style = MaterialTheme.typography.labelSmall,
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        Text(
                            text = formatDuration(state.durationMs),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    // T9：定时剩余内嵌一行（激活时显示），不再依赖独立对话框常驻
                    sleepEndAtMs?.let { endAt ->
                        val remainingMs = (endAt - nowMs).coerceAtLeast(0L)
                        Text(
                            text = "定时停止：剩余 ${formatDuration(remainingMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { showSleepDialog = true }) {
                        Icon(
                            imageVector = Icons.Filled.Timer,
                            contentDescription = "定时停止",
                            tint = if (sleepEndAtMs != null) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { playerViewModel.toggleShuffle(!state.shuffleOn) }) {
                        Icon(
                            imageVector = Icons.Filled.Shuffle,
                            contentDescription = "随机",
                            tint = if (state.shuffleOn) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { playerViewModel.previous() }) {
                        Icon(imageVector = Icons.Filled.SkipPrevious, contentDescription = "上一首")
                    }
                    FilledIconButton(
                        onClick = { playerViewModel.togglePlayPause() },
                        modifier = Modifier.size(64.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                        ),
                    ) {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (state.isPlaying) "暂停" else "播放",
                            tint = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                    IconButton(onClick = { playerViewModel.next() }) {
                        Icon(imageVector = Icons.Filled.SkipNext, contentDescription = "下一首")
                    }
                    IconButton(onClick = {
                        val next = when (state.repeatMode) {
                            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                            else -> Player.REPEAT_MODE_OFF
                        }
                        playerViewModel.setRepeatMode(next)
                    }) {
                        Icon(
                            imageVector = if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                            contentDescription = "循环",
                            tint = if (state.repeatMode != Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    state.fatalError?.let { error ->
        val context = LocalContext.current
        val fullText = "错误码：${ErrorCodes.PLAYER_ERROR}（${ErrorCodes.describe(ErrorCodes.PLAYER_ERROR)}）\n" +
            "原因：${error.message}\n连续失败：${error.failedCount} 首"
        AlertDialog(
            onDismissRequest = { /* 零静默失败：必须通过 重试/跳过 关闭 */ },
            title = { Text(text = "播放失败（${ErrorCodes.PLAYER_ERROR}）") },
            text = {
                Column {
                    Text(text = "原因：${error.message}（连续失败 ${error.failedCount} 首，已停止播放）")
                    Spacer(modifier = Modifier.size(8.dp))
                    TextButton(onClick = { copyToClipboard(context, fullText) }) {
                        Text(text = "复制详情")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { playerViewModel.retry() }) { Text(text = "重试") }
            },
            dismissButton = {
                TextButton(onClick = { playerViewModel.skipFailed() }) { Text(text = "跳过") }
            },
        )
    }

    // 12.19V5：音质 / 换源弹窗（入口仅在在线曲时显示）
    if (track != null && showQualityDialog) {
        QualitySourceDialog(
            track = track,
            sources = sources,
            switching = switching,
            onPickQuality = { q ->
                showQualityDialog = false
                playerViewModel.switchQuality(q)
            },
            onPickSource = { id ->
                showQualityDialog = false
                playerViewModel.switchSource(id)
            },
            onDismiss = { showQualityDialog = false },
        )
    }

    // T19：添加到歌单底部弹窗
    if (track != null && showAddToPlaylist) {
        AddToPlaylistSheet(
            track = track,
            playlists = playlists,
            onDismiss = { showAddToPlaylist = false },
            onTogglePlaylist = { playlist ->
                if (FavoritesRepository.contains(playlist.id, track)) {
                    FavoritesRepository.removeFromPlaylist(playlist.id, track)
                } else {
                    FavoritesRepository.addToPlaylist(playlist.id, track)
                }
            },
            onCreatePlaylist = { name ->
                // T20：新建成功即自动把当前歌曲加入该新歌单（需求：创建后自动选中并完成添加）
                when (val r = FavoritesRepository.createPlaylist(name)) {
                    is PlaylistOpResult.Created -> {
                        FavoritesRepository.addToPlaylist(r.id, track)
                        r
                    }
                    else -> r
                }
            },
        )
    }

    // T9 修复：仅点击 Timer 图标时弹出；此前无条件挂载导致进入播放页即被对话框遮死无法返回
    if (showSleepDialog) {
        SleepTimerDialog(
            endAtMs = sleepEndAtMs,
            onStart = { minutes -> playerViewModel.startSleepTimer(minutes) },
            onCancel = { playerViewModel.cancelSleepTimer() },
            onDismiss = { showSleepDialog = false },
        )
    }
}

/** 睡眠定时器对话框（T7）：15/30/45/60 分钟快捷选项，激活时显示倒计时与取消 */
@Composable
private fun SleepTimerDialog(
    endAtMs: Long?,
    onStart: (Int) -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
) {
    val now by produceState(initialValue = System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(1_000L)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "定时停止") },
        text = {
            Column {
                if (endAtMs != null) {
                    val remainingMs = (endAtMs - now).coerceAtLeast(0L)
                    Text(
                        text = "剩余 ${formatDuration(remainingMs)} 后自动暂停",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    TextButton(onClick = { onCancel(); onDismiss() }) {
                        Text(text = "取消定时")
                    }
                    Spacer(modifier = Modifier.size(4.dp))
                } else {
                    Text(
                        text = "选择时长，到期自动暂停播放",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(modifier = Modifier.size(4.dp))
                }
                listOf(15, 30, 45, 60).forEach { minutes ->
                    TextButton(onClick = { onStart(minutes); onDismiss() }) {
                        Text(text = "$minutes 分钟")
                    }
                }
            }
        },
        confirmButton = {
            // T9：三路关闭之一——遮罩/返回键走 onDismissRequest，此按钮显式关闭
            TextButton(onClick = onDismiss) { Text(text = "关闭") }
        },
        dismissButton = {},
    )
}

/** 12.19V4：倍速显示文案（0.5 / 0.75 / 1.0 / 1.25 / 1.5 / 2.0） */
private fun formatSpeedLabel(speed: Float): String = when {
    kotlin.math.abs(speed - 0.75f) < 0.001f -> "0.75x"
    kotlin.math.abs(speed - 1.25f) < 0.001f -> "1.25x"
    else -> "%.1fx".format(speed)
}

/**
 * 12.19V5（功能项 6）：「音质与音源」弹窗。
 * - 音质：手动指定 MusicFree 档位（null=自动链 super→standard→low）；bilibili 插件按 bandwidth 排序映射
 *   low=最低轨 / standard=第 2 轨 / high=第 3 轨 / super=最高轨，取不到的档位由插件回退最高轨并在 Toast 报实际命中。
 * - 换源：列出「其它已启用音源」，点击后按 歌名+歌手 搜索同名曲、取流并原位替换当前曲。
 */
@Composable
private fun QualitySourceDialog(
    track: Track,
    sources: List<InstalledSource>,
    switching: Boolean,
    onPickQuality: (String?) -> Unit,
    onPickSource: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "音质与音源") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = "当前：${track.sourceLabel ?: "在线"} · ${track.qualityLabel ?: "自动"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(text = "音质（当前音源）", style = MaterialTheme.typography.titleSmall)
                listOf(
                    null to "自动（最高可用，取不到逐级降级）",
                    "super" to "super · 最高",
                    "high" to "high · 高",
                    "standard" to "standard · 标准",
                    "low" to "low · 最低（省流）",
                ).forEach { (q, label) ->
                    TextButton(
                        onClick = { onPickQuality(q) },
                        enabled = !switching,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(text = label, modifier = Modifier.fillMaxWidth()) }
                }
                Spacer(modifier = Modifier.size(8.dp))
                Text(text = "换源（其它已启用音源）", style = MaterialTheme.typography.titleSmall)
                val others = sources.filter { it.enabled && it.id != track.sourceId }
                if (others.isEmpty()) {
                    Text(
                        text = "没有其它已启用的音源（到 设置 → 音源管理 导入并启用后可用）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    others.forEach { s ->
                        TextButton(
                            onClick = { onPickSource(s.id) },
                            enabled = !switching,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(text = s.name, modifier = Modifier.fillMaxWidth()) }
                    }
                }
                if (switching) {
                    Text(
                        text = "正在重新取流…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(text = "关闭") }
        },
        dismissButton = {},
    )
}
