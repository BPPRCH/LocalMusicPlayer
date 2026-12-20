package com.localmusic.player.ui.playlist

import android.widget.Toast
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.localmusic.player.data.local.FavoritesRepository
import com.localmusic.player.data.local.PlaylistOpResult
import com.localmusic.player.model.Playlist
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 歌单管理页（T20）：列表展示所有歌单。
 * - 系统歌单「我的收藏」置顶，无编辑/删除/拖拽入口；
 * - 用户歌单：左滑删除（二次确认）、长按重命名、长按拖动排序；
 * - 点击任意歌单进入详情页。
 * 拖拽语义同播放队列（T6）：长按拖动让位 + 松手一次性提交 movePlaylist(from, to)。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistManagementScreen(
    onBack: () -> Unit,
    onOpenPlaylist: (String) -> Unit,
) {
    val playlists by FavoritesRepository.playlists.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // 本地镜像：拖动中即时让位；外部数据变化时重置
    var localPlaylists by remember(playlists) { mutableStateOf(playlists) }
    var itemHeightPx by remember { mutableIntStateOf(0) }
    var dragId by remember { mutableStateOf<String?>(null) }
    var dragFromIndex by remember { mutableIntStateOf(-1) }
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current

    // 二次确认删除目标（null = 无）；取消/确认后回 null，行据此 snapTo Settled 或消失
    var confirmDelete by remember { mutableStateOf<Playlist?>(null) }
    // 重命名目标
    var renaming by remember { mutableStateOf<Playlist?>(null) }

    fun currentDragIndex(): Int =
        dragId?.let { id -> localPlaylists.indexOfFirst { it.id == id } } ?: -1

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = "歌单管理") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(imageVector = Icons.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        if (localPlaylists.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "暂无歌单",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
                itemsIndexed(localPlaylists, key = { _, p -> p.id }) { index, playlist ->
                    if (playlist.isSystem) {
                        // 系统歌单：置顶展示，无编辑/删除/拖拽入口
                        ListItem(
                            headlineContent = { Text(text = playlist.name) },
                            supportingContent = { Text(text = "${playlist.tracks.size} 首 · 系统歌单") },
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Filled.Star,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            },
                            modifier = Modifier.clickable { onOpenPlaylist(playlist.id) },
                        )
                    } else {
                        UserPlaylistRow(
                            playlist = playlist,
                            index = index,
                            isDragging = dragId == playlist.id,
                            dragOffsetPx = if (dragId == playlist.id) dragOffsetPx else 0f,
                            itemHeightPx = itemHeightPx,
                            density = density,
                            onItemHeightMeasured = { if (itemHeightPx == 0 && it > 0) itemHeightPx = it },
                            onOpen = { onOpenPlaylist(playlist.id) },
                            onSwiped = { confirmDelete = playlist },
                            onDragStart = {
                                dragId = playlist.id
                                dragFromIndex = localPlaylists.indexOfFirst { it.id == playlist.id }
                                dragOffsetPx = 0f
                            },
                            onDrag = { amount ->
                                if (dragId != null && itemHeightPx > 0) {
                                    dragOffsetPx += amount
                                    val from = currentDragIndex()
                                    if (from >= 0) {
                                        val target = ((from * itemHeightPx + dragOffsetPx) / itemHeightPx)
                                            .roundToInt()
                                            .coerceIn(1, localPlaylists.lastIndex)
                                        if (target != from) {
                                            localPlaylists = localPlaylists.toMutableList().apply {
                                                add(target, removeAt(from))
                                            }
                                            dragOffsetPx -= (target - from) * itemHeightPx
                                        }
                                    }
                                }
                            },
                            onDragEnd = {
                                val final = currentDragIndex()
                                if (dragFromIndex >= 0 && final >= 0 && final != dragFromIndex) {
                                    // 发生了位移 → 排序
                                    FavoritesRepository.movePlaylist(dragFromIndex, final)
                                } else if (dragFromIndex >= 0 && final >= 0) {
                                    // 长按未移动 → 重命名
                                    renaming = playlist
                                }
                                dragId = null
                                dragFromIndex = -1
                                dragOffsetPx = 0f
                            },
                            onDragCancel = {
                                dragId = null
                                dragFromIndex = -1
                                dragOffsetPx = 0f
                            },
                            // 二次确认取消/完成后，把仍存在的行滑回原位
                            onResetSwipe = confirmDelete == null,
                        )
                    }
                }
            }
        }
    }

    // 删除二次确认
    confirmDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(text = "删除歌单「${target.name}」？") },
            text = {
                Text(
                    text = "仅移除该歌单（${target.tracks.size} 首），歌曲不会被删除，" +
                        "仍保留在「我的收藏」等其他歌单中。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = null
                        // 批量删除（可能上百首）走 IO 线程，避免 UI 卡死
                        scope.launch(Dispatchers.IO) {
                            FavoritesRepository.deletePlaylist(target.id)
                        }
                        Toast.makeText(context, "已删除歌单「${target.name}」", Toast.LENGTH_SHORT).show()
                    },
                ) { Text(text = "删除") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) { Text(text = "取消") }
            },
        )
    }

    // 长按重命名对话框
    renaming?.let { target ->
        RenamePlaylistDialog(
            playlist = target,
            onRename = { newName ->
                when (FavoritesRepository.renamePlaylist(target.id, newName)) {
                    PlaylistOpResult.Ok -> {
                        renaming = null
                        Toast.makeText(context, "已重命名", Toast.LENGTH_SHORT).show()
                        null
                    }
                    PlaylistOpResult.EmptyName -> "歌单名不能为空"
                    PlaylistOpResult.DuplicateName -> "歌单名已存在"
                    PlaylistOpResult.NameTooLong -> "歌单名最长 20 字符"
                    else -> "重命名失败，请重试"
                }
            },
            onDismiss = { renaming = null },
        )
    }
}

/** 用户歌单行：左滑删除（二次确认由外层处理）+ 点击进详情 + 长按拖动排序/重命名 */
@Composable
private fun UserPlaylistRow(
    playlist: Playlist,
    index: Int,
    isDragging: Boolean,
    dragOffsetPx: Float,
    itemHeightPx: Int,
    density: androidx.compose.ui.unit.Density,
    onItemHeightMeasured: (Int) -> Unit,
    onOpen: () -> Unit,
    onSwiped: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    onResetSwipe: Boolean,
) {
    val lift by animateFloatAsState(
        targetValue = if (isDragging) 1f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "plLift",
    )
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { it == SwipeToDismissBoxValue.EndToStart },
    )
    LaunchedEffect(dismissState.currentValue) {
        if (dismissState.currentValue == SwipeToDismissBoxValue.EndToStart) {
            onSwiped()
        }
    }
    // 二次确认被取消（confirmDelete 回 null 而本行仍在）→ 滑回原位
    LaunchedEffect(onResetSwipe) {
        if (onResetSwipe && dismissState.currentValue == SwipeToDismissBoxValue.EndToStart) {
            dismissState.snapTo(SwipeToDismissBoxValue.Settled)
        }
    }

    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        modifier = Modifier
            .zIndex(if (isDragging) 1f else 0f)
            .onSizeChanged { onItemHeightMeasured(it.height) }
            .graphicsLayer {
                translationY = if (isDragging) dragOffsetPx else 0f
                scaleX = 1f + lift * 0.03f
                scaleY = 1f + lift * 0.03f
                shadowElevation = lift * with(density) { 8.dp.toPx() }
            },
        backgroundContent = {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.errorContainer)
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = "删除",
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        },
    ) {
        ListItem(
            colors = ListItemDefaults.colors(
                containerColor = if (isDragging) {
                    MaterialTheme.colorScheme.surfaceVariant
                } else {
                    MaterialTheme.colorScheme.surface
                },
            ),
            headlineContent = { Text(text = playlist.name) },
            supportingContent = { Text(text = "${playlist.tracks.size} 首") },
            leadingContent = {
                Text(
                    text = "${index}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            modifier = Modifier
                .clickable(onClick = onOpen)
                .pointerInput(playlist.id) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { onDragStart() },
                        onDrag = { change, amount ->
                            change.consume()
                            onDrag(amount.y)
                        },
                        onDragEnd = { onDragEnd() },
                        onDragCancel = { onDragCancel() },
                    )
                },
        )
    }
}

/** 长按重命名对话框：预填原名，空名 / 重名 / 超长校验；返回错误串（null 表示成功关闭） */
@Composable
private fun RenamePlaylistDialog(
    playlist: Playlist,
    onRename: (String) -> String?,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(playlist.name) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "重命名歌单") },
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
                    val err = onRename(name)
                    if (err == null) {
                        onDismiss()
                    } else {
                        error = err
                    }
                },
            ) { Text(text = "保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(text = "取消") }
        },
    )
}
