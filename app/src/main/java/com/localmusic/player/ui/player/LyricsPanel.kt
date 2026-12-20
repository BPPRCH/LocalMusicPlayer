package com.localmusic.player.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.localmusic.player.data.local.LrcParser
import com.localmusic.player.data.local.LyricLine

/**
 * 歌词面板（T7）：LRC 逐行显示，当前行高亮放大并自动滚动；
 * 用户手动滑动后 3 秒内暂停自动跟随（拖动进度条跳转不受影响）。
 */
@Composable
internal fun LyricsPanel(
    lines: List<LyricLine>,
    positionMs: Long,
    modifier: Modifier = Modifier,
) {
    if (lines.isEmpty()) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = "暂无歌词\n（可将同名 .lrc 文件放在歌曲同目录）",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        return
    }

    val listState = rememberLazyListState()
    val currentIndex = remember(lines, positionMs) {
        LrcParser.currentLineIndex(lines, positionMs)
    }
    var userScrollHoldUntilMs by remember { mutableLongStateOf(0L) }
    val isUserDragging by listState.interactionSource.collectIsDraggedAsState()

    // 用户手动滑动歌词 → 3 秒内不自动跟随
    LaunchedEffect(isUserDragging) {
        if (isUserDragging) {
            userScrollHoldUntilMs = System.currentTimeMillis() + 3_000L
        }
    }
    // 播放推进 / 进度拖动 → 歌词同步跳转定位
    LaunchedEffect(currentIndex) {
        if (currentIndex >= 0 && System.currentTimeMillis() >= userScrollHoldUntilMs) {
            listState.animateScrollToItem(maxOf(0, currentIndex - 1))
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(vertical = 40.dp),
    ) {
        itemsIndexed(lines) { index, line ->
            val active = index == currentIndex
            Text(
                text = line.text,
                style = if (active) {
                    MaterialTheme.typography.titleMedium
                } else {
                    MaterialTheme.typography.bodyLarge
                },
                color = if (active) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 10.dp),
            )
        }
    }
}
