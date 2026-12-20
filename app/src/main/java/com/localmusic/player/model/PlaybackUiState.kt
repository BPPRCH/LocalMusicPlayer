package com.localmusic.player.model

import androidx.media3.common.Player

/**
 * 播放页/迷你播放条共享 UI 状态（M1 技术设计文档 §4.2）。
 * 由 PlayerRepository 以 StateFlow 暴露，UI 层 collect，不直接触碰 ExoPlayer。
 */
data class PlaybackUiState(
    val currentTrack: Track? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val shuffleOn: Boolean = false,
    val fatalError: PlaybackError? = null,   // T3 新增的唯一字段（默认 null，既有构造零破坏）：M1 兜底「彻底失败」的报错通道，见文档 §4.4
    val isBuffering: Boolean = false,        // T10 在线流缓冲态（STATE_BUFFERING），UI 显示加载指示
)

/**
 * 彻底失败信息（M1 文档 §4.4「静默失败零容忍」）：
 * 连续 3 首失败，或队列尾单曲失败且无下一首可跳时置位；
 * [PlayerRepository.playTracks] 重新发起播放时清除。
 */
data class PlaybackError(
    val message: String,    // 平台侧原因（Media3 errorCodeName / 系统消息）
    val failedCount: Int,   // 触发报错时连续失败曲目数
)
