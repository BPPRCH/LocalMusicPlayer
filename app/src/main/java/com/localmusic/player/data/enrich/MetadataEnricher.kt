package com.localmusic.player.data.enrich

import android.content.Context
import com.localmusic.player.data.local.AppPreferences
import com.localmusic.player.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 封面 / 歌词自动补全（T12）。
 *
 * 规则：
 * - 缺封面的专辑：MusicBrainz 搜索 release（album+artist）→ Cover Art Archive 取 front-250，
 *   缓存到 filesDir/covers/{albumId}.jpg（UI 的 CoverImages 缓存优先读取）；
 * - 缺歌词的曲目：LRCLIB 按 artist+title 匹配 syncedLyrics → 写同名 .lrc 到音频同目录
 *   （复用 LrcLoader 现有歌词滚动链路）；
 * - 只补元数据，**不下载任何音频文件**；开放公共服务，无平台破解接口；
 * - 设置开关默认关（联网需用户显式开启）；失败静默跳过（不弹错、不中断队列）；
 * - 串行执行 + 礼貌限速（MusicBrainz 1 req/s），processed 集合去重防重复请求。
 */
object MetadataEnricher {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var enrichJob: Job? = null
    private val processedAlbums = mutableSetOf<Long>()
    private val processedTracks = mutableSetOf<Long>()

    /** 索引完成 / 外部变更后调用；single-flight，重复调用不叠加任务 */
    fun enqueue(context: Context, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        if (enrichJob?.isActive == true) return
        val appContext = context.applicationContext
        enrichJob = scope.launch {
            if (!AppPreferences.enrichEnabledOnce(appContext)) return@launch

            // ———— 封面：按专辑 ————
            val albums = tracks.groupBy { it.albumId }
            for ((albumId, albumTracks) in albums) {
                if (albumId <= 0) continue                       // 未知专辑哨兵不补
                if (processedAlbums.contains(albumId)) continue
                processedAlbums.add(albumId)
                if (hasLocalCover(appContext, albumId)) continue
                if (coverFile(appContext, albumId).exists()) continue
                val first = albumTracks.first()
                runCatching { enrichCover(appContext, albumId, first.album, first.artist) }
                delay(1_000L)                                     // MusicBrainz 礼貌限速
            }

            // ———— 歌词：按曲目 ————
            for (track in tracks) {
                if (processedTracks.contains(track.id)) continue
                processedTracks.add(track.id)
                if (lrcFileOf(track).exists()) continue
                runCatching { enrichLyric(track) }
                delay(400L)
            }
        }
    }

    private fun coverFile(context: Context, albumId: Long): File =
        File(File(context.filesDir, "covers"), "$albumId.jpg")

    private fun lrcFileOf(track: Track): File =
        File(track.path.substringBeforeLast('.') + ".lrc")

    private fun hasLocalCover(context: Context, albumId: Long): Boolean {
        if (albumId <= 0) return false
        return runCatching {
            val stream = context.contentResolver.openInputStream(
                android.net.Uri.parse("content://media/external/audio/albumart/$albumId"),
            )
            stream?.close()
            stream != null
        }.getOrDefault(false)
    }

    private fun enrichCover(context: Context, albumId: Long, album: String, artist: String) {
        val query = URLEncoder.encode("release:$album AND artist:$artist", "UTF-8")
        val body = httpGet(
            "https://musicbrainz.org/ws/2/release/?query=$query&fmt=json&limit=1",
            userAgent = "LocalMusicPlayer/0.1 (metadata-enrich)",
        )
        val releaseId = JSONObject(body).optJSONArray("releases")
            ?.optJSONObject(0)?.optString("id") ?: return
        val bytes = httpGetBytes("https://coverartarchive.org/release/$releaseId/front-250.jpg")
        val file = coverFile(context, albumId)
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
    }

    private fun enrichLyric(track: Track) {
        val artist = URLEncoder.encode(track.artist, "UTF-8")
        val title = URLEncoder.encode(track.title, "UTF-8")
        val body = httpGet("https://lrclib.net/api/get?artist_name=$artist&track_name=$title")
        val lyric = JSONObject(body).optString("syncedLyrics").takeIf { it.isNotBlank() } ?: return
        lrcFileOf(track).writeText(lyric)
    }

    private fun httpGet(url: String, userAgent: String? = null): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            if (userAgent != null) connection.setRequestProperty("User-Agent", userAgent)
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${connection.responseCode}")
            }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun httpGetBytes(url: String): ByteArray {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${connection.responseCode}")
            }
            return connection.inputStream.use { it.readBytes() }
        } finally {
            connection.disconnect()
        }
    }
}
