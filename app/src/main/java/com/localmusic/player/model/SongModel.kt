package com.localmusic.player.model

/**
 * 聚合搜索统一数据结构（PRD v1.0 §2.2）。
 *
 * T1 仅落形状，不写业务逻辑；M2 聚合搜索接入时由音源解析层构造。
 * 播放地址懒加载：[Quality.playUrl] 只在真正开播时向音源请求并填充，避免取流地址过期。
 */
data class SongModel(
    val songId: String,              // 平台内歌曲 ID
    val source: String,              // 来源平台标识（netease / qq / kugou / kuwo ...）
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val qualityList: List<Quality>,  // 该曲目可用音质档
    val coverUrl: String?,
)

/**
 * 音质档。排序规则（PRD §2.2）：[QualityLevel] 声明顺序即优先级，
 * 同名曲目多源去重后优先高码率。
 */
data class Quality(
    val level: QualityLevel,         // FLAC > 320K > 192K > 128K
    val bitrateKbps: Int?,
    val playUrl: String,             // 实际取流地址，播放前才请求
)

enum class QualityLevel {
    FLAC,
    BITRATE_320K,
    BITRATE_192K,
    BITRATE_128K,
}
