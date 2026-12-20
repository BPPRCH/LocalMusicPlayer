package com.localmusic.player.model

/**
 * 三个分组视图模型（M1 技术设计文档 §3.2）。
 * 全部为 Track 的只读分组视图，不复制曲目对象，不驻留第二份曲目数据。
 * 归组与排序算法见 data/local/TrackGrouper（data 层，可单测）。
 */

/**
 * 专辑视图分组。
 * - [albumId] 为 [com.localmusic.player.data.local.TrackGrouper.UNKNOWN_ID]（-1）时表示「未知专辑」哨兵组
 * - 多值专辑字段（如 "A/B"）拆分后一首曲目会同时出现在多个组
 * - [artist] 为组内首个曲目的歌手原样串（复合专辑不展开多值）
 */
data class AlbumGroup(
    val albumId: Long,
    val name: String,
    val artist: String,
    val trackCount: Int,
    val tracks: List<Track>,
)

/**
 * 歌手视图分组。
 * - [artistId] 哨兵 -1 表示「未知歌手」
 * - 多歌手曲目（"A & B"、"A feat. B"）同时计入 A、B 两组，trackCount 在两组各计 1
 */
data class ArtistGroup(
    val artistId: Long,
    val name: String,
    val trackCount: Int,
)

/**
 * 文件夹视图分组。
 * - [dirPath] 为 DATA 列父目录全路径，作为分组键（多卷同名目录靠它消歧）
 * - [displayName] 为目录展示名（最后一段路径），根目录退化时用全路径
 */
data class FolderGroup(
    val dirPath: String,
    val displayName: String,
    val trackCount: Int,
    val tracks: List<Track>,
)
