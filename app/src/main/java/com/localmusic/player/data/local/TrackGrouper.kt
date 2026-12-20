package com.localmusic.player.data.local

import com.localmusic.player.model.AlbumGroup
import com.localmusic.player.model.ArtistGroup
import com.localmusic.player.model.FolderGroup
import com.localmusic.player.model.Track
import java.text.Collator
import java.util.Locale

/**
 * 三个分组视图的纯函数实现（M1 技术设计文档 §3.2）。无 Android 依赖，可 JUnit 单测。
 *
 * 归组规则（2026-10-24 Hugo 冻结版）：
 * - 专辑【不拆分】：按 albumId/album 原样归组，一张封面只出现一处；
 * - 歌手【只认真实分隔】：Track.artists（\u0000 分隔）叠加中文顿号"、"；
 *   斜杠 / 英文逗号 / & / feat 系列【一律不拆】——不做符号猜测，避免误伤 AC/DC 这类乐队名；
 *   注：公共 SDK 无多艺人列，artists 当前恒 null，实际走单艺人 + 顿号拆分，通道预留；
 * - 组内排序：保持输入序（DataSource 已按 TITLE_KEY 系统拼音序输出）；
 * - 组间排序：[Collator]（Locale.CHINA）拼音序，JVM 内置零第三方依赖；
 * - A-Z 首字母字母条（侧边快速索引）后置：需要 TinyPinyin 等依赖提取首字母，
 *   实现位置约定在本层（分组时算好组 header 字母，UI 只渲染，不做实时计算）。
 */
object TrackGrouper {

    /** 无专辑 / 无歌手的哨兵组 ID，与 MediaStore 合法 ID（>0）不相交 */
    const val UNKNOWN_ID = -1L
    const val UNKNOWN_ALBUM_NAME = "未知专辑"
    const val UNKNOWN_ARTIST_NAME = "未知歌手"

    private val collator: Collator = Collator.getInstance(Locale.CHINA)

    /**
     * 多艺人分隔：\u0000（ID3 真实分隔约定，预留）+ 中文顿号。
     * 注意：\u0000 不会出现在常规字符串里，顿号是唯一保留的可见分隔符。
     */
    private val MULTI_ARTIST_SEPARATOR = charArrayOf('\u0000', '、')

    /**
     * 专辑视图：albumId/album 原样归组【不拆分】。
     * 未知专辑判定（T12 增强）：空 / "<unknown>" / **ALBUM 等于父目录名** 均进哨兵组——
     * MediaStore 对无 ID3 专辑标签的音频会用父目录名自动填充 ALBUM（audio/CallRecord/Download
     * 这类目录名当专辑即此来源）；真实专辑名恰等于文件夹名的库会受此启发式影响， Hugo 已明确按此规则归并。
     */
    fun byAlbum(tracks: List<Track>): List<AlbumGroup> {
        data class Key(val id: Long, val name: String)

        val groups = LinkedHashMap<Key, MutableList<Track>>()
        for (track in tracks) {
            val folderName = track.path.substringBeforeLast('/').substringAfterLast('/')
            val looksLikeFolderAutoFill =
                track.album.trim().equals(folderName, ignoreCase = true) && folderName.isNotEmpty()
            val key = if (isUnknownMediaName(track.album) || looksLikeFolderAutoFill) {
                Key(UNKNOWN_ID, UNKNOWN_ALBUM_NAME)
            } else {
                Key(track.albumId, track.album.trim())
            }
            groups.getOrPut(key) { mutableListOf() }.add(track)
        }
        return groups.map { (key, groupTracks) ->
            AlbumGroup(
                albumId = key.id,
                name = key.name,
                artist = groupTracks.first().artist.ifBlank { UNKNOWN_ARTIST_NAME },
                trackCount = groupTracks.size,
                tracks = groupTracks.toList(),
            )
        }.sortedWith(compareBy(collator) { it.name })
    }

    /**
     * 歌手视图：artists 列（\u0000）+ 顿号拆分；其余符号不猜。
     * 一首多艺人曲目计入每个歌手组。
     */
    fun byArtist(tracks: List<Track>): List<ArtistGroup> {
        data class Key(val id: Long, val name: String)

        val groups = LinkedHashMap<Key, Int>()
        for (track in tracks) {
            for (name in artistNamesOf(track)) {
                val unknown = name == UNKNOWN_ARTIST_NAME
                val key = Key(if (unknown) UNKNOWN_ID else track.artistId, name)
                groups.merge(key, 1, Int::plus)
            }
        }
        return groups.map { (key, count) ->
            ArtistGroup(artistId = key.id, name = key.name, trackCount = count)
        }.sortedWith(compareBy(collator) { it.name })
    }

    /** 文件夹视图：按 DATA 父目录聚合，输出展示名（最后一段路径） */
    fun byFolder(tracks: List<Track>): List<FolderGroup> {
        val groups = LinkedHashMap<String, MutableList<Track>>()
        for (track in tracks) {
            groups.getOrPut(parentDirOf(track.path)) { mutableListOf() }.add(track)
        }
        return groups.map { (dir, groupTracks) ->
            FolderGroup(
                dirPath = dir,
                displayName = dir.substringAfterLast('/').ifEmpty { dir },
                trackCount = groupTracks.size,
                tracks = groupTracks.toList(),
            )
        }.sortedWith(compareBy(collator) { it.displayName })
    }

    /**
     * 单曲的艺人名集合：
     * 1. 优先 [Track.artists]（\u0000 分隔，预留通道，当前数据源恒 null）；
     * 2. 回退 artist 单值字段，仅按顿号拆；
     * 3. 全部缺失 / "<unknown>" → 哨兵名。
     */
    private fun artistNamesOf(track: Track): List<String> {
        val raw = track.artists?.takeIf { it.isNotBlank() } ?: track.artist
        if (isUnknownMediaName(raw)) return listOf(UNKNOWN_ARTIST_NAME)
        val names = raw.split(*MULTI_ARTIST_SEPARATOR)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        return names.ifEmpty { listOf(raw.trim()) }
    }

    /** MediaStore 对缺失专辑/歌手的约定值：空串或 "<unknown>"（大小写不敏感） */
    private fun isUnknownMediaName(raw: String): Boolean =
        raw.isBlank() || raw.trim().equals("<unknown>", ignoreCase = true)

    private fun parentDirOf(path: String): String = path.substringBeforeLast('/')
}
