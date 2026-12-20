package com.localmusic.player.data.local

import com.localmusic.player.model.Track

/**
 * 队列持久化序列化（T7 + T10 在线字段）。
 * 字段分隔 \u0001、条目分隔 \u0002——媒体元数据（标题/歌手/路径）不含控制字符，
 * 不存在分隔符冲突；artists 多艺人串内含 \u0000（ID3 约定）同样安全。
 * 自包含设计：恢复队列不依赖 MediaStore 重新索引。
 * 向后兼容：v1 = 14 字段（本地）；v2 = 17 字段（+remoteUrl/sourceLabel/qualityLabel，T10）。
 * 在线曲的时效性 URL 过期时由 M1 兜底跳歌路径处理。
 */
object QueueSerializer {

    private const val FIELD_SEP = "\u0001"
    private const val ITEM_SEP = "\u0002"

    // 字段顺序：id, title, artist, artistId, album, albumId,
    // durationMs, path, sizeBytes, bitrateKbps, year, trackNo, dateModifiedSec, artists,
    // remoteUrl, sourceLabel, qualityLabel, coverUrl
    private const val FIELD_COUNT_V1 = 14
    private const val FIELD_COUNT_V2 = 18

    fun encode(tracks: List<Track>): String = tracks.joinToString(ITEM_SEP) { t ->
        listOf(
            t.id.toString(),
            t.title,
            t.artist,
            t.artistId.toString(),
            t.album,
            t.albumId.toString(),
            t.durationMs.toString(),
            t.path,
            t.sizeBytes.toString(),
            (t.bitrateKbps ?: -1).toString(),
            (t.year ?: -1).toString(),
            (t.trackNo ?: -1).toString(),
            t.dateModifiedSec.toString(),
            t.artists.orEmpty(),
            t.remoteUrl.orEmpty(),
            t.sourceLabel.orEmpty(),
            t.qualityLabel.orEmpty(),
            t.coverUrl.orEmpty(),
        ).joinToString(FIELD_SEP)
    }

    fun decode(raw: String): List<Track> {
        if (raw.isBlank()) return emptyList()
        return raw.split(ITEM_SEP).mapNotNull { item ->
            if (item.isBlank()) return@mapNotNull null
            val f = item.split(FIELD_SEP)
            val count = f.size
            if (count < FIELD_COUNT_V1) return@mapNotNull null
            runCatching {
                Track(
                    id = f[0].toLong(),
                    title = f[1],
                    artist = f[2],
                    artistId = f[3].toLong(),
                    album = f[4],
                    albumId = f[5].toLong(),
                    durationMs = f[6].toLong(),
                    path = f[7],
                    sizeBytes = f[8].toLong(),
                    bitrateKbps = f[9].toInt().takeIf { it >= 0 },
                    year = f[10].toInt().takeIf { it >= 0 },
                    trackNo = f[11].toInt().takeIf { it >= 0 },
                    dateModifiedSec = f[12].toLong(),
                    artists = f[13].takeIf { it.isNotEmpty() },
                    remoteUrl = f.getOrNull(14)?.takeIf { it.isNotEmpty() },
                    sourceLabel = f.getOrNull(15)?.takeIf { it.isNotEmpty() },
                    qualityLabel = f.getOrNull(16)?.takeIf { it.isNotEmpty() },
                    coverUrl = f.getOrNull(17)?.takeIf { it.isNotEmpty() },
                )
            }.getOrNull()
        }
    }
}
