package com.localmusic.player.data.repository

import com.localmusic.player.model.PlaybackUiState
import com.localmusic.player.model.Track
import kotlinx.coroutines.flow.StateFlow

/**
 * 播放控制门面 —— UI 层唯一播放入口。
 *
 * 接口形状已冻结（2026-10-24 Hugo 确认，不再调整）。三处复用承诺：
 * 1. T3 由 MediaController（SessionToken 连接 PlaybackService）实现；
 * 2. M3 聚合源在其上叠加三层兜底状态机（PRD §三）；
 * 3. Windows 版复用该抽象（PRD §五）。
 */
interface PlayerRepository {

    /** 当前曲目 / 队列 / 播放态 / 进度，UI 每 500ms 轮询进度（不双向绑定） */
    val playbackState: StateFlow<PlaybackUiState>

    /** 整个视图入队并从 [startIndex] 开始播放，保证上下曲连续（M1 §5.2） */
    fun playTracks(tracks: List<Track>, startIndex: Int)

    fun togglePlayPause()

    fun seekTo(ms: Long)

    fun next()

    fun previous()

    /** androidx.media3.common.Player.REPEAT_MODE_* 常量 */
    fun setRepeatMode(mode: Int)

    fun toggleShuffle(on: Boolean)

    // ———— 12.19V4 播放倍速（接口扩展已向 Hugo 报告，功能项 8）————

    /** 设置播放倍速（0.5x–2.0x）；ExoPlayer 的 PlaybackParameters 跨曲目保持 */
    fun setPlaybackSpeed(speed: Float)

    // ———— 12.19V5 切源 / 换音质（接口扩展已向 Hugo 报告，功能项 6）————

    /**
     * 原位替换当前播放条目（同一 id、队列位置不变）：传入换音质或换源后重建的在线曲 Track
     * （新 url / headers / qualityLabel / sourceId / remoteSongId…），从当前进度立即重播；
     * 清空连击计数、该曲断链重试计数与 fatalError。
     */
    fun replaceCurrentMedia(updated: Track)

    // ———— 以下为 T5 播放列表交互新增（2026-10-25，接口扩展已向 Hugo 报告）————

    /** 当前播放队列的顺序视图（timeline 事件驱动刷新），供队列抽屉渲染 */
    val queue: StateFlow<List<Track>>

    /** 追加单曲到播放队列末尾（不动当前播放位置） */
    fun addToQueue(track: Track)

    /** 跳转到队列内指定位置并播放（队列抽屉切歌） */
    fun seekToIndex(index: Int)

    // ———— 以下为 T6 队列手势交互新增（2026-10-25，接口扩展已向 Hugo 报告）————

    /** 移除队列内指定位置的曲目；若移除的是当前播放曲，Media3 自动过渡到相邻曲 */
    fun removeQueueItem(index: Int)

    /** 将队列内 from 位置的曲目移动到 to 位置（长按拖动排序提交） */
    fun moveQueueItem(from: Int, to: Int)

    // ———— T8 睡眠定时器（Service 侧执行，接口扩展已向 Hugo 报告）————

    /** 启动睡眠定时器：经 SessionCommand 由 PlaybackService 执行，UI 页面销毁不影响 */
    fun startSleepTimer(minutes: Int)

    /** 取消睡眠定时器 */
    fun cancelSleepTimer()

    // ———— T7 数据持久化新增（2026-10-25，接口扩展已向 Hugo 报告）————

    /**
     * 无声恢复队列：setMediaItems + seekTo(index, positionMs) + prepare，不 play。
     * 冷启动由 Impl 读取 DataStore 后调用（Track 序列化自包含，不依赖 MediaStore 索引）。
     */
    fun restoreQueue(tracks: List<Track>, startIndex: Int, positionMs: Long)

    // ———— 12.19V2 致命失败弹窗「跳过」交互（接口扩展已向 Hugo 报告，方案 A）————

    /**
     * 清错停播并关闭致命失败弹窗：连续失败或队尾失败后，用户点「跳过」但队列里已无下一首可跳时调用。
     * 语义：清 fatalError、连击计数归零、停止播放（当前曲位置归零，停在暂停态），用户可再手动点播。
     */
    fun dismissFatalError()

    /** 释放底层连接；T3 实现中同步 MediaController 生命周期 */
    fun release()
}
