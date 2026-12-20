package com.localmusic.player.data.local

import com.localmusic.player.model.Track
import org.json.JSONArray
import org.json.JSONObject

/**
 * Track 全字段 JSON 序列化（T19 收藏/歌单）。
 *
 * 与 [QueueSerializer] 的区别：本序列化覆盖在线曲全字段（remoteHeaders / sourceId / remoteSongId），
 * 保证收藏的在线曲重启后可完整重建——含断链重取所需的 sourceId+remoteSongId 与防盗链头。
 * 采用 org.json（Android SDK 内置，零新增依赖）。
 */
object TrackJson {

    fun toJson(t: Track): JSONObject = JSONObject().apply {
        put("id", t.id)
        put("title", t.title)
        put("artist", t.artist)
        put("artistId", t.artistId)
        put("album", t.album)
        put("albumId", t.albumId)
        put("durationMs", t.durationMs)
        put("path", t.path)
        put("sizeBytes", t.sizeBytes)
        t.bitrateKbps?.let { put("bitrateKbps", it) }
        t.year?.let { put("year", it) }
        t.trackNo?.let { put("trackNo", it) }
        put("dateModifiedSec", t.dateModifiedSec)
        t.artists?.let { put("artists", it) }
        t.remoteUrl?.let { put("remoteUrl", it) }
        t.sourceLabel?.let { put("sourceLabel", it) }
        t.qualityLabel?.let { put("qualityLabel", it) }
        t.coverUrl?.let { put("coverUrl", it) }
        t.remoteHeaders?.let { headers ->
            put(
                "remoteHeaders",
                JSONArray().apply {
                    headers.forEach { (k, v) -> put(JSONObject().put("k", k).put("v", v)) }
                },
            )
        }
        t.sourceId?.let { put("sourceId", it) }
        t.remoteSongId?.let { put("remoteSongId", it) }
    }

    fun fromJson(o: JSONObject): Track? = runCatching {
        val headers = o.optJSONArray("remoteHeaders")?.let { arr ->
            buildMap {
                for (i in 0 until arr.length()) {
                    val e = arr.optJSONObject(i) ?: continue
                    put(e.optString("k"), e.optString("v"))
                }
            }.takeIf { it.isNotEmpty() }
        }
        Track(
            id = o.getLong("id"),
            title = o.optString("title"),
            artist = o.optString("artist"),
            artistId = o.optLong("artistId"),
            album = o.optString("album"),
            albumId = o.optLong("albumId"),
            durationMs = o.optLong("durationMs"),
            path = o.optString("path"),
            sizeBytes = o.optLong("sizeBytes"),
            bitrateKbps = if (o.has("bitrateKbps")) o.getInt("bitrateKbps") else null,
            year = if (o.has("year")) o.getInt("year") else null,
            trackNo = if (o.has("trackNo")) o.getInt("trackNo") else null,
            dateModifiedSec = o.optLong("dateModifiedSec"),
            artists = o.optString("artists").takeIf { it.isNotEmpty() },
            remoteUrl = o.optString("remoteUrl").takeIf { it.isNotEmpty() },
            sourceLabel = o.optString("sourceLabel").takeIf { it.isNotEmpty() },
            qualityLabel = o.optString("qualityLabel").takeIf { it.isNotEmpty() },
            coverUrl = o.optString("coverUrl").takeIf { it.isNotEmpty() },
            remoteHeaders = headers,
            sourceId = o.optString("sourceId").takeIf { it.isNotEmpty() },
            remoteSongId = o.optString("remoteSongId").takeIf { it.isNotEmpty() },
        )
    }.getOrNull()
}
