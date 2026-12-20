package com.localmusic.player.ui.player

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.localmusic.player.model.Track
import kotlin.math.roundToInt

/**
 * 播放队列抽屉（T6 手势版）：与 MediaController playlist 同源同步。
 * - 左滑（EndToStart）删除：行级 SwipeToDismissBox，删除当前播放曲由 Media3 自动过渡到相邻曲；
 * - 长按拖动排序：本地镜像列表即时让位（animateItem 平滑）+ graphicsLayer 浮起，
 *   松手一次性提交 moveQueueItem(from, to)；
 * - 两手势垂直/水平分离，天然共存。
 * 实现约束：队列内歌曲 id 唯一（addToQueue 防重），条目身份与定位全部按 id 实时反查，
 * pointerInput 闭包只读 remember 委托（规避长生命周期闭包的陈旧捕获）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QueueModalSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    queue: List<Track>,
    currentId: Long?,
    onSelect: (Int) -> Unit,
    onDelete: (Int) -> Unit,
    onMove: (from: Int, to: Int) -> Unit,
) {
    if (!visible) return
    ModalBottomSheet(onDismissRequest = onDismiss) {
        QueueSheetContent(
            queue = queue,
            currentId = currentId,
            onSelect = onSelect,
            onDelete = onDelete,
            onMove = onMove,
        )
    }
}

@Composable
private fun QueueSheetContent(
    queue: List<Track>,
    currentId: Long?,
    onSelect: (Int) -> Unit,
    onDelete: (Int) -> Unit,
    onMove: (from: Int, to: Int) -> Unit,
) {
    // 本地镜像：拖动中即时让位；外部队列变化（增删/移动确认）时重置
    var localQueue by remember(queue) { mutableStateOf(queue) }
    val listState = rememberLazyListState()
    var itemHeightPx by remember { mutableIntStateOf(0) }
    var dragTrackId by remember { mutableStateOf<Long?>(null) }
    var dragFromIndex by remember { mutableIntStateOf(-1) }
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current

    fun currentDragIndex(): Int =
        dragTrackId?.let { id -> localQueue.indexOfFirst { it.id == id } } ?: -1

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "播放队列 · ${localQueue.size} 首",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
        if (localQueue.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(80.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "队列已空",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
            ) {
                itemsIndexed(localQueue, key = { _, track -> "q-${track.id}" }) { index, track ->
                    val isDragging = dragTrackId == track.id
                    val isCurrent = track.id == currentId
                    // 拖动浮起动画（缩放/阴影随拖动状态切换）
                    val lift by animateFloatAsState(
                        targetValue = if (isDragging) 1f else 0f,
                        animationSpec = spring(stiffness = Spring.StiffnessMedium),
                        label = "queueLift",
                    )

                    val dismissState = rememberSwipeToDismissBoxState(
                        confirmValueChange = { value ->
                            // 仅确认方向，业务删除在 LaunchedEffect 实时反查 index 后执行
                            value == SwipeToDismissBoxValue.EndToStart
                        },
                    )
                    LaunchedEffect(dismissState.currentValue, localQueue) {
                        if (dismissState.currentValue == SwipeToDismissBoxValue.EndToStart) {
                            val idx = localQueue.indexOfFirst { it.id == track.id }
                            if (idx >= 0) {
                                onDelete(idx)
                            } else {
                                dismissState.snapTo(SwipeToDismissBoxValue.Settled)
                            }
                        }
                    }

                    SwipeToDismissBox(
                        state = dismissState,
                        enableDismissFromStartToEnd = false,
                        modifier = Modifier
                            .zIndex(if (isDragging) 1f else 0f)
                            .onSizeChanged { size ->
                                if (itemHeightPx == 0 && size.height > 0) {
                                    itemHeightPx = size.height
                                }
                            }
                            .then(
                                // 拖动条目退出 placement 动画（位移由 translationY 全权控制），
                                // 其余条目用 animateItem 平滑让位
                                if (isDragging) {
                                    Modifier
                                } else {
                                    Modifier.animateItem(
                                        placementSpec = spring(
                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                            stiffness = Spring.StiffnessMediumLow,
                                        ),
                                    )
                                },
                            )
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
                            headlineContent = {
                                Text(
                                    text = track.title,
                                    color = if (isCurrent) MaterialTheme.colorScheme.primary
                                    else LocalContentColor.current,
                                )
                            },
                            supportingContent = { Text(text = track.artist) },
                            leadingContent = {
                                Text(
                                    text = "${localQueue.indexOf(track) + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            trailingContent = {
                                if (isCurrent) {
                                    Text(
                                        text = "正在播放",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            },
                            modifier = Modifier
                                .clickable { onSelect(localQueue.indexOf(track)) }
                                .pointerInput(track.id) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            dragTrackId = track.id
                                            dragFromIndex = localQueue.indexOfFirst { it.id == track.id }
                                            dragOffsetPx = 0f
                                        },
                                        onDrag = { change, amount ->
                                            change.consume()
                                            if (dragTrackId == null || itemHeightPx <= 0) {
                                                return@detectDragGesturesAfterLongPress
                                            }
                                            dragOffsetPx += amount.y
                                            val from = currentDragIndex()
                                            if (from < 0) {
                                                return@detectDragGesturesAfterLongPress
                                            }
                                            val target = ((from * itemHeightPx + dragOffsetPx) / itemHeightPx)
                                                .roundToInt()
                                                .coerceIn(0, localQueue.lastIndex)
                                            if (target != from) {
                                                localQueue = localQueue.toMutableList().apply {
                                                    add(target, removeAt(from))
                                                }
                                                // 静止位置随交换平移，补偿拖动偏移保持视觉连续
                                                dragOffsetPx -= (target - from) * itemHeightPx
                                            }
                                        },
                                        onDragEnd = {
                                            val final = currentDragIndex()
                                            if (dragFromIndex >= 0 && final >= 0 && final != dragFromIndex) {
                                                onMove(dragFromIndex, final)
                                            }
                                            dragTrackId = null
                                            dragFromIndex = -1
                                            dragOffsetPx = 0f
                                        },
                                        onDragCancel = {
                                            dragTrackId = null
                                            dragFromIndex = -1
                                            dragOffsetPx = 0f
                                        },
                                    )
                                },
                        )
                    }
                }
            }
        }
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .height(16.dp),
        )
    }
}
