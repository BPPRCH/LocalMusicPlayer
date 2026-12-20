package com.localmusic.player.model

/**
 * 歌单（T19 收藏/歌单）。
 * - [id] 系统收藏歌单固定 "favorites"，用户歌单本阶段暂不支持新建（仅系统歌单）；
 * - [isSystem] 系统歌单不可删除/重命名；
 * - [tracks] 自包含曲目列表（在线曲含 sourceId/remoteSongId/headers，可离线重建播放与断链重取）。
 */
data class Playlist(
    val id: String,
    val name: String,
    val isSystem: Boolean = false,
    val tracks: List<Track> = emptyList(),
)
