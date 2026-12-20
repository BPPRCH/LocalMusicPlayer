package com.localmusic.player.model

/**
 * 本地曲目（M1 技术设计文档 §3.2）。
 *
 * MediaStore.Audio 投影的内存态模型，T2 由 MediaLibraryDataSource 构造。
 * 排序使用 TITLE_KEY / ARTIST_KEY / ALBUM_KEY（系统拼音序），不在此模型中冗余。
 * 无损采样率/位深不落此模型（决策 D6：MediaStore 无对应列，标注后置）。
 */
data class Track(
    val id: Long,                    // MediaStore._ID；在线曲为负数（SourceRegistry.nextOnlineId）
    val title: String,
    val artist: String,
    val artistId: Long,
    val album: String,
    val albumId: Long,               // 专辑封面按 content://media/external/audio/albumart/{albumId} 加载
    val durationMs: Long,
    val path: String,                // DATA 列，文件夹视图按父目录分组（在线曲无此用途）
    val sizeBytes: Long,
    val bitrateKbps: Int?,
    val year: Int?,
    val trackNo: Int?,               // TRACK 列，专辑内排序
    val dateModifiedSec: Long,
    val artists: String? = null,     // 多艺人预留通道（\u0000 分隔，2026-10-24 冻结）；公共 SDK 无对应 MediaStore 列，索引层恒 null，实际拆分走顿号
    // ———— T10 在线音源扩展（可空尾字段，既有构造零破坏）————
    val remoteUrl: String? = null,   // 非空 = 在线曲：流地址（含 m3u8 时 ExoPlayer 自动走 HLS），不经 MediaStore
    val sourceLabel: String? = null, // 来源音源展示名（在线搜索结果标注）
    val qualityLabel: String? = null, // 音质标签（如 320kbps / FLAC）
    val coverUrl: String? = null,    // 在线曲封面地址（本地曲走 albumart URI）
    // ———— T14.1 防盗链请求头（可空尾字段，零破坏）————
    val remoteHeaders: Map<String, String>? = null, // 在线曲取流请求头（Referer/Cookie 等），本地曲恒 null
    // ———— T18 断链重取（可空尾字段，零破坏）————
    val sourceId: String? = null,       // 音源 registry id（在线曲 re-resolve 时定位音源）
    val remoteSongId: String? = null,   // 音源原始 songId（如 bvid/aid，re-resolve 时重建 SourceSong）
)

/**
 * 曲目同一性判定（T19 收藏/歌单去重）：
 * 在线曲按 sourceId + remoteSongId（跨会话稳定，MediaStore 无对应 id），
 * 本地曲按 MediaStore id。跨类型（本地 vs 在线）必然不同。
 */
fun Track.isSameSong(other: Track): Boolean =
    if (sourceId != null && remoteSongId != null && other.sourceId != null && other.remoteSongId != null) {
        sourceId == other.sourceId && remoteSongId == other.remoteSongId
    } else {
        id == other.id
    }
