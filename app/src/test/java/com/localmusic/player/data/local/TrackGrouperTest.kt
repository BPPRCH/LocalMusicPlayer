package com.localmusic.player.data.local

import com.localmusic.player.model.Track
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * TrackGrouper 单测（2026-10-24 Hugo 冻结版归组规则）：
 * - 专辑【不拆分】：albumId/album 原样归组；
 * - 歌手【只认真实分隔】：\u0000（ARTISTS 列）+ 中文顿号；/ , ; & feat 一律不拆；
 * - unknown（空 / "<unknown>"）进哨兵组。
 * 不依赖 Android 框架，`gradlew test` 即可跑（编译冒烟时一并验证）。
 */
class TrackGrouperTest {

    private fun track(
        id: Long = 1L,
        title: String = "Song",
        artist: String = "Artist",
        artistId: Long = 100L,
        album: String = "Album",
        albumId: Long = 200L,
        path: String = "/storage/emulated/0/Music/song.flac",
        artists: String? = null,
    ) = Track(
        id = id,
        title = title,
        artist = artist,
        artistId = artistId,
        album = album,
        albumId = albumId,
        durationMs = 200_000L,
        path = path,
        sizeBytes = 30_000_000L,
        bitrateKbps = 1000,
        year = 2024,
        trackNo = 1,
        dateModifiedSec = 0L,
        artists = artists,
    )

    // —— 歌手：真实分隔才拆 ——

    @Test
    fun `ampersand is not a separator`() {
        val groups = TrackGrouper.byArtist(listOf(track(artist = "A & B")))
        assertEquals(1, groups.size)
        assertEquals("A & B", groups[0].name)
    }

    @Test
    fun `slash is not a separator ac dc case`() {
        val groups = TrackGrouper.byArtist(listOf(track(artist = "AC/DC")))
        assertEquals(1, groups.size)
        assertEquals("AC/DC", groups[0].name)
    }

    @Test
    fun `english comma and semicolon are not separators`() {
        assertEquals(1, TrackGrouper.byArtist(listOf(track(artist = "A, B; C"))).size)
    }

    @Test
    fun `feat marker is not a separator`() {
        assertEquals(1, TrackGrouper.byArtist(listOf(track(artist = "A feat. B"))).size)
    }

    @Test
    fun `chinese enumeration comma splits`() {
        val groups = TrackGrouper.byArtist(listOf(track(artist = "周杰伦、费玉清")))
        assertEquals(2, groups.size)
        assertEquals(1, groups[0].trackCount)
        assertEquals(1, groups[1].trackCount)
    }

    @Test
    fun `null separated artists split`() {
        val groups = TrackGrouper.byArtist(listOf(track(artists = "A\u0000B")))
        assertEquals(2, groups.size)
    }

    @Test
    fun `artists column preferred over single artist field`() {
        val groups = TrackGrouper.byArtist(listOf(track(artist = "A & B", artists = "X\u0000Y")))
        assertEquals(listOf("X", "Y"), groups.map { it.name })
    }

    @Test
    fun `trim and dedupe within real separators`() {
        val groups = TrackGrouper.byArtist(listOf(track(artists = "A\u0000 A\u0000B")))
        assertEquals(2, groups.size)
    }

    // —— unknown 歌手（哨兵） ——

    @Test
    fun `unknown artist groups into sentinel`() {
        val groups = TrackGrouper.byArtist(listOf(track(artist = "", artistId = 0L)))
        assertEquals(1, groups.size)
        assertEquals(TrackGrouper.UNKNOWN_ID, groups[0].artistId)
        assertEquals("未知歌手", groups[0].name)
    }

    @Test
    fun `literal unknown tag groups into sentinel`() {
        val groups = TrackGrouper.byArtist(listOf(track(artist = "<Unknown>", artistId = 0L)))
        assertEquals(TrackGrouper.UNKNOWN_ID, groups[0].artistId)
    }

    // —— 专辑：不拆分 ——

    @Test
    fun `multi album name stays as single group`() {
        val groups = TrackGrouper.byAlbum(listOf(track(album = "A/B", albumId = 7L)))
        assertEquals(1, groups.size)
        assertEquals(7L, groups[0].albumId)
        assertEquals("A/B", groups[0].name)
        assertEquals(1, groups[0].trackCount)
    }

    @Test
    fun `unknown album groups into sentinel`() {
        val groups = TrackGrouper.byAlbum(listOf(track(album = "<unknown>", albumId = 0L)))
        assertEquals(1, groups.size)
        assertEquals(TrackGrouper.UNKNOWN_ID, groups[0].albumId)
        assertEquals("未知专辑", groups[0].name)
    }

    @Test
    fun `blank album groups into sentinel`() {
        val groups = TrackGrouper.byAlbum(listOf(track(album = " ", albumId = 5L)))
        assertEquals(TrackGrouper.UNKNOWN_ID, groups[0].albumId)
    }

    @Test
    fun `folder name auto filled album groups into sentinel`() {
        // MediaStore 对无 ID3 标签音频用父目录名填充 ALBUM：audio/Download 这类目录名归未知专辑
        val tracks = listOf(
            track(id = 1L, album = "Download", path = "/storage/emulated/0/Download/a.mp3"),
            track(id = 2L, album = "audio", path = "/storage/emulated/0/Recordings/audio/b.mp3"),
        )
        val groups = TrackGrouper.byAlbum(tracks)
        assertEquals(1, groups.size)
        assertEquals(TrackGrouper.UNKNOWN_ID, groups[0].albumId)
        assertEquals(2, groups[0].trackCount)
    }

    @Test
    fun `real album name different from folder stays`() {
        val groups = TrackGrouper.byAlbum(
            listOf(track(album = "叶惠美", albumId = 7L, path = "/storage/emulated/0/Music/Jay/a.mp3"))
        )
        assertEquals(1, groups.size)
        assertEquals("叶惠美", groups[0].name)
    }

    @Test
    fun `same artist across albums merges into one group`() {
        val tracks = listOf(
            track(id = 1L, artist = "周杰伦", album = "叶惠美"),
            track(id = 2L, artist = "周杰伦", album = "七里香"),
        )
        val groups = TrackGrouper.byArtist(tracks)
        assertEquals(1, groups.size)
        assertEquals(2, groups[0].trackCount)
    }

    @Test
    fun `album artist falls back when blank`() {
        val groups = TrackGrouper.byAlbum(listOf(track(artist = "", album = "合集")))
        assertEquals("未知歌手", groups[0].artist)
    }

    // —— 文件夹视图 ——

    @Test
    fun `folder displayName is last path segment`() {
        val groups = TrackGrouper.byFolder(
            listOf(track(path = "/storage/emulated/0/Music/FLAC/a.flac"))
        )
        assertEquals(1, groups.size)
        assertEquals("/storage/emulated/0/Music/FLAC", groups[0].dirPath)
        assertEquals("FLAC", groups[0].displayName)
        assertEquals(1, groups[0].trackCount)
    }

    @Test
    fun `files in same dir group together`() {
        val groups = TrackGrouper.byFolder(
            listOf(
                track(id = 1L, path = "/storage/emulated/0/Music/a.flac"),
                track(id = 2L, path = "/storage/emulated/0/Music/b.flac"),
                track(id = 3L, path = "/storage/emulated/0/Download/c.mp3"),
            )
        )
        assertEquals(2, groups.size)
    }
}
