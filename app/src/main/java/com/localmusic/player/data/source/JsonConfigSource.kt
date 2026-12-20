package com.localmusic.player.data.source

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URLEncoder

/**
 * JSON 配置型音源（T10 可执行的音源形态）：声明式 URL 模板 + JSON 字段路径映射。
 *
 * 配置 schema（导入的 .json 即此结构）：
 * ```json
 * {
 *   "name": "示例源",
 *   "version": "1.0",
 *   "api": {
 *     "search": {
 *       "url": "https://example.com/api/search?kw={keyword}",
 *       "listPath": "data.list",
 *       "fields": { "id": "songId", "title": "name", "artist": "singer.name",
 *                   "album": "albumName", "cover": "picUrl", "quality": "bitrate" }
 *     },
 *     "play":  { "url": "https://example.com/api/url?id={id}", "path": "data.url" },
 *     "lyric": { "url": "https://example.com/api/lyric?id={id}", "path": "data.lrc" }
 *   }
 * }
 * ```
 * - `{keyword}` `{id}` 为占位符（URL 编码后替换）；
 * - listPath/fields/path 支持 `a.b.c` 点导航；fields 任一字段缺失则该歌曲条目跳过；
 * - resolvePlayUrl 返回的地址直接交 ExoPlayer（m3u8 → HLS，其余按渐进式流处理）。
 */
class JsonConfigSource(
    override val id: String,
    private val configJson: String,
) : MusicSource {

    override val name: String
    override val version: String

    private val searchApi: JSONObject?
    private val playApi: JSONObject?
    private val lyricApi: JSONObject?

    init {
        val root = runCatching { JSONObject(configJson) }.getOrElse {
            throw IllegalStateException("音源配置不是合法 JSON", it)
        }
        name = root.optString("name").ifEmpty { "未命名音源" }
        version = root.optString("version").ifEmpty { "0.0" }
        val api = root.optJSONObject("api")
        searchApi = api?.optJSONObject("search")
        playApi = api?.optJSONObject("play")
        lyricApi = api?.optJSONObject("lyric")
    }

    val isSearchable: Boolean get() = searchApi != null

    override suspend fun search(keyword: String): List<SourceSong> = withContext(Dispatchers.IO) {
        val api = searchApi ?: throw IllegalStateException("该音源未声明 search 接口")
        val body = httpGet(fillTemplate(api.getString("url"), keyword to keyword))
        val root = JSONObject(body)
        val list = navigateArray(root, api.getString("listPath"))
            ?: throw IllegalStateException("listPath '${api.getString("listPath")}' 未命中任何数组")
        val fields = api.optJSONObject("fields") ?: JSONObject()
        val out = ArrayList<SourceSong>(list.length())
        for (i in 0 until list.length()) {
            val entry = list.optJSONObject(i) ?: continue
            val songId = navigate(entry, fields.optString("id", "id")) ?: continue
            val title = navigate(entry, fields.optString("title", "title")) ?: continue
            out += SourceSong(
                songId = songId,
                title = title,
                artist = navigate(entry, fields.optString("artist", "artist")) ?: "未知歌手",
                album = navigate(entry, fields.optString("album", "album")),
                coverUrl = navigate(entry, fields.optString("cover", "cover")),
                qualityLabel = navigate(entry, fields.optString("quality", "quality")),
            )
        }
        if (out.isEmpty()) throw IllegalStateException("搜索结果为空（响应结构与配置不符）")
        out
    }

    override suspend fun resolvePlayUrl(song: SourceSong, quality: String?): ResolvedMedia = withContext(Dispatchers.IO) {
        val api = playApi ?: throw IllegalStateException("该音源未声明 play 接口")
        val body = httpGet(fillTemplate(api.getString("url"), "id" to song.songId))
        val url = navigate(JSONObject(body), api.getString("path"))
            ?: throw IllegalStateException("path '${api.getString("path")}' 未命中播放地址")
        ResolvedMedia(url)
    }

    override suspend fun resolveLyric(song: SourceSong): String? = withContext(Dispatchers.IO) {
        val api = lyricApi ?: return@withContext null
        runCatching {
            val body = httpGet(fillTemplate(api.getString("url"), "id" to song.songId))
            navigate(JSONObject(body), api.getString("path"))
        }.getOrNull()
    }

    override suspend fun resolveCover(song: SourceSong): String? = song.coverUrl

    // ———— 网络与 JSON 导航 ————

    private fun fillTemplate(template: String, vararg params: Pair<String, String>): String {
        var url = template
        params.forEach { (key, value) ->
            url = url.replace("{$key}", URLEncoder.encode(value, "UTF-8"))
        }
        return url
    }

    private fun httpGet(url: String): String = Http.getText(url)

    private fun navigate(root: JSONObject, path: String): String? {
        var node: Any? = root
        for (segment in path.split('.')) {
            node = (node as? JSONObject)?.opt(segment) ?: return null
        }
        return when (node) {
            is String -> node
            is Number, is Boolean -> node.toString()
            else -> null
        }
    }

    private fun navigateArray(root: JSONObject, path: String): org.json.JSONArray? {
        val segments = path.split('.')
        var node: Any? = root
        for (i in 0 until segments.size - 1) {
            node = (node as? JSONObject)?.opt(segments[i]) ?: return null
        }
        return (node as? JSONObject)?.optJSONArray(segments.last())
    }
}
