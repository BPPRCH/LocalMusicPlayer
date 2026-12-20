package com.localmusic.player.ui.main

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import kotlin.math.abs

/**
 * T24 边界感知手势：在搜索结果列表顶部/底部继续滑动时，触发上一首/下一首切换。
 *
 * 判定原理（纯用 [onPostScroll] 的剩余滚动量，不依赖外部状态）：
 * - [onPostScroll] 的 [available] 是「子列表未消费掉的滚动量」。列表未到边界时会全部消费，
 *   因此 available 恒为 0；仅当列表已到顶/底、用户继续滑动（overscroll）时 available 才非 0。
 * - available.y > 0 = 上滑（手指上移，滚动前进）→ 已在底部 → 下一首；
 * - available.y < 0 = 下滑（手指下移，滚动后退）→ 已在顶部 → 上一首。
 *
 * 约束：
 * - 仅响应 [NestedScrollSource.UserInput]（手指拖动），忽略惯性 fling，避免松手后误触；
 * - 累计滑动距离超过 [thresholdPx] 才触发（阈值防误触）；
 * - 单次手势只触发一次（[fired]），拖动结束后由 [reset] 复位（见 MainScreen 中
 *   snapshotFlow { listState.isScrollInProgress } 的观察），杜绝逐帧重复切歌；
 * - 始终返回 Offset.Zero：本连接只观察不消费，绝不干扰列表正常滚动，无手势冲突。
 */
class SearchSwipeHandler(
    private val onSwipeUp: () -> Unit,
    private val onSwipeDown: () -> Unit,
    private val thresholdPx: Float = 60f,
) : NestedScrollConnection {

    private var accumulated = 0f
    private var fired = false

    fun reset() {
        accumulated = 0f
        fired = false
    }

    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        if (fired) return Offset.Zero
        if (available.y == 0f) return Offset.Zero

        accumulated += available.y
        if (abs(accumulated) >= thresholdPx) {
            fired = true
            val wentUp = accumulated > 0f
            accumulated = 0f
            if (wentUp) onSwipeUp() else onSwipeDown()
        }
        return Offset.Zero
    }
}
