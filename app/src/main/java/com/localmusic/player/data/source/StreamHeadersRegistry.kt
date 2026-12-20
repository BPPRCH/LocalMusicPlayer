package com.localmusic.player.data.source

import android.net.Uri
import java.util.concurrent.ConcurrentHashMap

/**
 * 取流请求头注册表（T14.1）：UI 侧 resolve 出播放地址 + headers 后登记，
 * 播放器侧（PlaybackService 的 MediaSource.Factory）按 uri 查询并注入。
 *
 * 为什么需要它：Media3 的 MediaItem 没有携带任意 HTTP 头的通道，
 * 防盗链头（Referer/Cookie）必须在 DataSource 层注入。UI 与播放服务同进程，
 * 用进程内单例即可桥接。
 *
 * 匹配策略：先按完整 URL 精确匹配；未命中再按 host 兜底（覆盖 HLS m3u8 的
 * 分片请求——分片 URL 与主 URL 不同，但同 host 的 referer 通常一致）。
 * headers 时效性短（播放地址本身也会过期），故设软上限，超限整体清空。
 */
object StreamHeadersRegistry {

    private const val MAX_ENTRIES = 512

    private val byUrl = ConcurrentHashMap<String, Map<String, String>>()
    private val byHost = ConcurrentHashMap<String, Map<String, String>>()

    /**
     * 登记某播放地址的取流请求头（headers 为空则忽略）。
     * 注入前清洗：过滤掉连接层/传输层头（accept-encoding/host/connection/
     * content-length/transfer-encoding），这些由网络栈自行管理，透传会破坏播放
     * （如 br 压缩 ExoPlayer 无法解压、host 与连接目标冲突）。
     */
    fun put(url: String, headers: Map<String, String>) {
        val clean = sanitize(headers)
        if (clean.isEmpty()) return
        if (byUrl.size >= MAX_ENTRIES) {
            byUrl.clear()
            byHost.clear()
        }
        byUrl[url] = clean
        runCatching { Uri.parse(url).host }.getOrNull()?.let { host -> byHost[host] = clean }
    }

    /** 按 uri 查询取流请求头：精确 URL 优先，host 兜底；无登记返回空 map */
    fun get(uri: Uri): Map<String, String> {
        byUrl[uri.toString()]?.let { return it }
        return uri.host?.let { byHost[it] } ?: emptyMap()
    }

    /** 清洗请求头：丢弃连接层/传输层头，其余原样保留（key 统一小写） */
    private fun sanitize(headers: Map<String, String>): Map<String, String> {
        val blocked = setOf(
            "accept-encoding", "host", "connection", "content-length",
            "transfer-encoding", "content-type", "content-range",
        )
        val out = HashMap<String, String>(headers.size)
        headers.forEach { (k, v) ->
            val key = k.trim().lowercase()
            if (key.isNotEmpty() && key !in blocked) out[key] = v
        }
        return out
    }
}
