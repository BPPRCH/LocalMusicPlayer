package com.localmusic.player.data.source

/**
 * 音源框架接口（T10/M3 前置）。
 *
 * 合规边界：App 不内置任何平台接口；所有音源由用户导入/启用。
 * 两种实现形态：
 * - [com.localmusic.player.data.source.JsonConfigSource]：JSON 声明式配置（URL 模板 + 字段路径映射），本轮可执行；
 * - 脚本型（.js）：T10 仅导入与登记，执行引擎后续版本接入，状态明确标注，绝不静默失败。
 */
interface MusicSource {

    /** 唯一标识（导入时生成，音源删除/禁用均按此定位） */
    val id: String

    /** 展示名 */
    val name: String

    /** 版本号（来自音源配置声明） */
    val version: String

    /**
     * 搜索歌曲。失败抛异常（上层并行查询时按源隔离，不影响其他源返回）。
     */
    suspend fun search(keyword: String): List<SourceSong>

    /**
     * 获取播放地址 + 防盗链请求头（T14.1：headers 透传，否则 bilibili 等源的 CDN 会 403）。
     * 返回 [ResolvedMedia]：url 为流地址（http/https，HLS 自动识别），
     * headers 为播放器取流时需附加的请求头（如 Referer/Cookie/User-Agent），无则为空 map。
     * 12.19V5：新增 quality —— MusicFree 音质档位（super / high / standard / low），null = 自动（按源默认降级链）；
     * 不支持档位的源（JSON 配置型）可忽略该参数。
     */
    suspend fun resolvePlayUrl(song: SourceSong, quality: String? = null): ResolvedMedia

    /** 获取歌词（LRC 文本），无歌词返回 null */
    suspend fun resolveLyric(song: SourceSong): String?

    /** 获取封面地址，无则返回 null */
    suspend fun resolveCover(song: SourceSong): String?
}

/** 搜索结果单曲 */
data class SourceSong(
    val songId: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val coverUrl: String? = null,
    val qualityLabel: String? = null,
)

/**
 * 取流结果（T14.1）：播放地址 + 取流请求头。
 * MusicFree 规范 getMediaSource 返回 { url, headers }，headers（如 Referer/Cookie）
 * 是部分 CDN 防盗链的硬性要求，缺失则 403。JSON 配置型源无 headers 概念，传空 map。
 */
data class ResolvedMedia(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    /** 实际码率/音质标签（如 "192kbps" / "Hi-Res 无损"），供播放页与日志展示；无则 null */
    val qualityLabel: String? = null,
)

/** 音源类型（T8 定义，T10 明确）：
 * - JSON_CONFIG 配置型：JSON 声明搜索/播放/歌词接口，本轮可执行；
 * - SCRIPT_JS 脚本型：需 JS 执行引擎（选定 QuickJS，计划见 SourceRegistry），当前导入登记、暂不可用。
 * 两类均来自用户导入（本地文件或 URL），“自定义本地音源”即导入后的实例。
 * 不同类型导入失败文案不同：配置型报“音源格式不正确：原因”，脚本型登记成功但标注暂不可用。
 */
enum class SourceType { JSON_CONFIG, SCRIPT_JS }

/** 已安装音源（持久化实体） */
data class InstalledSource(
    val id: String,
    val name: String,
    val version: String,
    val type: SourceType,
    val enabled: Boolean,
    /** JSON_CONFIG：完整配置 JSON；SCRIPT_PENDING：原始脚本内容存文件，此处存文件名 */
    val payload: String,
    /** 脚本文件的内部存储名（SCRIPT_PENDING 用） */
    val scriptFileName: String? = null,
)
