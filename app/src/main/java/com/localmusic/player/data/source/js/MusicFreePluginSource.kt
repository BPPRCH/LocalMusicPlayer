package com.localmusic.player.data.source.js

import android.util.Log
import com.localmusic.player.data.source.MusicSource
import com.localmusic.player.data.source.ResolvedMedia
import com.localmusic.player.data.source.SourceSong
import com.localmusic.player.util.DebugLog
import com.localmusic.player.util.ErrorCodes
import com.localmusic.player.util.PluginErrorException
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * MusicFree 脚本插件适配层（T14）：把 MusicFree 插件协议桥到 App 的 [MusicSource] 接口。
 *
 * 字段映射（MusicFree IMusicItem → SourceSong）：
 * - id → songId；title → title；artist → artist（string 或 object.name）；album → album；artwork → coverUrl。
 * - search(query, page=1, type="music") → {isEnd, data}；取 data 数组。
 * - getMediaSource(musicItem, quality="standard") → {url}（或 null）。
 * - getLyric(musicItem) → {rawLrc, translation}（或 null）。
 *
 * 关键：getMediaSource/getLyric 需要「搜索返回的原始 musicItem」（含扩展字段），故按 songId
 * 缓存 search 结果原文，取地址/歌词时复用；缓存 miss 时回退为从 SourceSong 重建的简化 item。
 */
class MusicFreePluginSource(
    private val runtime: MusicFreeRuntime,
    override val id: String,
    override val name: String,
    override val version: String,
) : MusicSource {

    private val itemCache = ConcurrentHashMap<String, String>()

    override suspend fun search(keyword: String): List<SourceSong> {
        val args = JSONArray().put(keyword).put(1).put("music").toString()
        val resultJson = runtime.call(id, "search", args) ?: return emptyList()
        val data = runCatching { JSONObject(resultJson).optJSONArray("data") }
            .getOrNull() ?: return emptyList()
        val out = ArrayList<SourceSong>(data.length())
        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val songId = item.optString("id").takeIf { it.isNotEmpty() } ?: continue
            val title = item.optString("title").takeIf { it.isNotEmpty() } ?: continue
            itemCache[songId] = item.toString()
            out += SourceSong(
                songId = songId,
                title = title,
                artist = extractArtist(item),
                album = item.optString("album").ifEmpty { null },
                coverUrl = item.optString("artwork").ifEmpty { null },
                qualityLabel = null,
            )
        }
        DebugLog.info(TAG, "搜索 \"$keyword\" 返回 ${out.size} 条")
        return out
    }

    override suspend fun resolvePlayUrl(song: SourceSong, quality: String?): ResolvedMedia {
        val itemJson = itemCache[song.songId] ?: fallbackItem(song)
        // T18：quality 降级链——优先请求最高码率（super，B站取 bandwidth 最高音轨），
        // 插件不支持该档位（返回 null/undefined，如猫耳FM 的 high/super 直接 return）时逐级降级重试。
        // 12.19V5：手动音质——用户选定档位时把它置顶，取不到再按默认链兜底（DebugLog 如实记录命中档位）。
        val chain = if (quality != null) listOf(quality) + QUALITY_CHAIN.filter { it != quality } else QUALITY_CHAIN
        if (quality != null) {
            DebugLog.info(TAG, "手动音质请求 songId=${song.songId} 指定=$quality 尝试链=$chain")
        }
        for (tier in chain) {
            val args = JSONArray().put(JSONObject(itemJson)).put(tier).toString()
            Log.d(TAG, "[getMediaSource] 入参 songId=${song.songId} quality=$tier")
            DebugLog.info(TAG, "getMediaSource 调用 songId=${song.songId} quality=$tier")
            val resultJson = runtime.call(id, "getMediaSource", args)
            if (resultJson == null || resultJson == "null" || resultJson.isBlank()) {
                DebugLog.warn(TAG, "quality=$tier 返回空，降级重试（songId=${song.songId}）")
                continue
            }
            Log.d(TAG, "[getMediaSource] 原始返回值=$resultJson")
            DebugLog.info(TAG, "getMediaSource 原始返回值=${resultJson.take(300)}")
            val obj = runCatching { JSONObject(resultJson) }
                .getOrElse {
                    DebugLog.error(TAG, ErrorCodes.MEDIA_SOURCE_BAD_JSON, "getMediaSource 返回不是合法 JSON：$resultJson")
                    throw PluginErrorException(
                        ErrorCodes.MEDIA_SOURCE_BAD_JSON,
                        "getMediaSource 返回不是合法 JSON：$resultJson",
                        cause = it,
                    )
                }
            val url = obj.optString("url").takeIf { it.isNotEmpty() }
            if (url == null) {
                DebugLog.warn(TAG, "quality=$tier 返回无 url（原始=$resultJson），降级重试")
                continue
            }
            val headers = obj.optJSONObject("headers")?.let { h ->
                val map = HashMap<String, String>()
                h.keys().forEach { k -> map[k] = h.optString(k) }
                map
            } ?: emptyMap()
            val qualityLabel = obj.optString("quality").takeIf { it.isNotEmpty() }
                ?: extractBitrateLabel(url)
            Log.d(TAG, "[getMediaSource] 转换后 quality=$tier url=$url 码率=$qualityLabel headers=$headers")
            DebugLog.info(TAG, "getMediaSource 命中 quality=$tier 码率=${qualityLabel ?: "未知"} url=$url")
            return ResolvedMedia(url, headers, qualityLabel)
        }
        // 所有档位都返回空
        DebugLog.error(TAG, ErrorCodes.GET_MEDIA_SOURCE_NULL, "getMediaSource 所有档位返回 null/undefined（songId=${song.songId}）")
        throw PluginErrorException(
            ErrorCodes.GET_MEDIA_SOURCE_NULL,
            "getMediaSource 返回 null/undefined（音源未返回播放信息）",
        )
    }

    /**
     * 从播放地址解析实际码率（T18）：B站 m4s 路径含 `-{音频轨id}.m4s`，id 映射到码率档位。
     * 非 B站源（如 HLS m3u8）无此特征，返回 null。
     */
    private fun extractBitrateLabel(url: String): String? {
        val audioId = Regex("-(\\d+)\\.m4s").find(url)?.groupValues?.getOrNull(1) ?: return null
        return when (audioId) {
            "30216" -> "64kbps"
            "30232" -> "132kbps"
            "30280" -> "192kbps"
            "30250" -> "杜比全景声"
            "30251" -> "Hi-Res 无损"
            else -> "音频轨 $audioId"
        }
    }

    override suspend fun resolveLyric(song: SourceSong): String? {
        val itemJson = itemCache[song.songId] ?: fallbackItem(song)
        val args = JSONArray().put(JSONObject(itemJson)).toString()
        val resultJson = runtime.call(id, "getLyric", args) ?: return null
        return runCatching { JSONObject(resultJson).optString("rawLrc") }
            .getOrNull()?.takeIf { it.isNotEmpty() }
    }

    override suspend fun resolveCover(song: SourceSong): String? = song.coverUrl

    private fun extractArtist(item: JSONObject): String = when (val a = item.opt("artist")) {
        is String -> a
        is JSONObject -> a.optString("name").ifEmpty { a.optString("id").ifEmpty { "未知歌手" } }
        else -> "未知歌手"
    }

    private fun fallbackItem(song: SourceSong): String = JSONObject()
        .put("id", song.songId)
        .put("title", song.title)
        .put("artist", song.artist)
        .put("album", song.album ?: "")
        .put("artwork", song.coverUrl ?: "")
        .toString()

    companion object {
        private const val TAG = "MusicFreePluginSource"
        /** T18：quality 降级链——super（B站最高码率）→ standard（猫耳FM 等通用档位）→ low */
        private val QUALITY_CHAIN = listOf("super", "standard", "low")
    }
}
