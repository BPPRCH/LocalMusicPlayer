package com.localmusic.player.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 错误码表（T15.1 引入）：把「插件执行 / 取链 / 播放」链路的所有失败归类为稳定、可读的
 * 错误码，供日志页与错误对话框显示「原始码 + 可读描述」。用户看到原始码即可对照本表理解。
 *
 * 编码规则：AT = Audio Track（音源取链/播放域）。第一位 = 大类，后两位 = 细分：
 *   0 = 取链 / 播放   1 = 插件加载   2 = 搜索   3 = 网络   4 = 导入   9 = 未知
 */
object ErrorCodes {

    // —— 取链 / 播放（0）——
    const val PLUGIN_EXEC_FAILED = "AT-0-1"       // 插件执行抛异常（脚本内部报错）
    const val GET_MEDIA_SOURCE_NULL = "AT-0-2"    // getMediaSource 返回 null/undefined
    const val PROMISE_TIMEOUT = "AT-0-3"          // Promise 超时（10 秒）
    const val PLAY_URL_EMPTY = "AT-0-4"           // 未取到播放地址（url 为空）
    const val MEDIA_SOURCE_BAD_JSON = "AT-0-5"    // getMediaSource 返回格式非法
    const val PLAYER_ERROR = "AT-0-6"             // 播放器取流失败（Media3 错误）

    // —— 插件加载（1）——
    const val SCRIPT_LOAD_FAILED = "AT-1-1"       // 插件脚本加载失败
    const val MISSING_GET_MEDIA_SOURCE = "AT-1-2" // 插件未实现 getMediaSource
    const val MISSING_SEARCH = "AT-1-3"           // 插件未实现 search
    const val MISSING_GET_LYRIC = "AT-1-4"        // 插件未实现 getLyric
    const val MODULE_NOT_FOUND = "AT-1-5"         // 依赖模块未找到（require 失败）

    // —— 搜索（2）——
    const val SEARCH_FAILED = "AT-2-1"            // 搜索执行失败
    const val SEARCH_PARSE_FAILED = "AT-2-2"      // 搜索结果解析失败

    // —— 网络（3）——
    const val NET_UNKNOWN_HOST = "AT-3-1"         // 无法解析主机
    const val NET_TIMEOUT = "AT-3-2"              // 连接超时
    const val NET_CONN_REFUSED = "AT-3-3"         // 连接被拒绝
    const val NET_HTTP_ERROR = "AT-3-4"           // 服务器返回 HTTP 错误
    const val NET_CLEARTEXT_BLOCKED = "AT-3-5"    // 明文 HTTP 被拦截

    // —— 导入（4）——
    const val IMPORT_BAD_FORMAT = "AT-4-1"        // 音源格式不正确
    const val SUBSCRIPTION_DOWNLOAD_FAILED = "AT-4-2" // 订阅源下载失败
    const val IMPORT_HTML_PAGE = "AT-4-3"         // 地址返回网页而非音源文件

    // —— 未知 ——
    const val UNKNOWN = "AT-9-9"

    /** 错误码 → 可读描述 对照表（日志页显示原始码 + 描述用） */
    private val TABLE: Map<String, String> = mapOf(
        PLUGIN_EXEC_FAILED to "插件执行失败（脚本内部抛出异常）",
        GET_MEDIA_SOURCE_NULL to "getMediaSource 返回 null/undefined",
        PROMISE_TIMEOUT to "Promise 超时（10 秒）",
        PLAY_URL_EMPTY to "未取到播放地址（url 为空）",
        MEDIA_SOURCE_BAD_JSON to "getMediaSource 返回格式非法（非 JSON）",
        PLAYER_ERROR to "播放器取流失败（Media3 解码/网络错误）",
        SCRIPT_LOAD_FAILED to "插件脚本加载失败",
        MISSING_GET_MEDIA_SOURCE to "插件未实现 getMediaSource",
        MISSING_SEARCH to "插件未实现 search",
        MISSING_GET_LYRIC to "插件未实现 getLyric",
        MODULE_NOT_FOUND to "依赖模块未找到（require 失败）",
        SEARCH_FAILED to "搜索执行失败",
        SEARCH_PARSE_FAILED to "搜索结果解析失败",
        NET_UNKNOWN_HOST to "无法解析主机（检查网络与域名）",
        NET_TIMEOUT to "连接超时",
        NET_CONN_REFUSED to "连接被拒绝（服务器不可达）",
        NET_HTTP_ERROR to "服务器返回 HTTP 错误",
        NET_CLEARTEXT_BLOCKED to "明文 HTTP 被系统策略拦截",
        IMPORT_BAD_FORMAT to "音源格式不正确",
        SUBSCRIPTION_DOWNLOAD_FAILED to "订阅源下载失败",
        IMPORT_HTML_PAGE to "地址返回网页而非音源文件",
        UNKNOWN to "未知错误",
    )

    /** 全部错误码（调试日志页展示完整对照表用） */
    val all: List<Pair<String, String>> = TABLE.entries.map { it.key to it.value }

    /** 查描述；未知码回退 UNKNOWN 描述 */
    fun describe(code: String?): String = TABLE[code] ?: TABLE[UNKNOWN]!!

    /** 按异常 message 智能归类（网络/导入类错误无法在抛出处带码时兜底用） */
    fun classify(e: Throwable): String {
        val msg = e.message ?: ""
        return when {
            msg.contains("无法解析主机") -> NET_UNKNOWN_HOST
            msg.contains("连接超时") -> NET_TIMEOUT
            msg.contains("连接被拒绝") -> NET_CONN_REFUSED
            msg.contains("明文 HTTP") -> NET_CLEARTEXT_BLOCKED
            msg.contains("HTTP") -> NET_HTTP_ERROR
            else -> UNKNOWN
        }
    }
}

/** 带错误码的异常（插件/取链链路抛出，UI 层据此展示错误码 + 描述 + JS 堆栈） */
class PluginErrorException(
    val code: String,
    message: String,
    val jsStack: String? = null,
    cause: Throwable? = null,
) : Exception(message, cause)

/** 面向 UI 的结构化错误（错误对话框 / 日志页消费） */
data class PluginError(
    val code: String,
    val description: String,
    val message: String,
    val jsStack: String?,
    val timestampMs: Long,
) {
    val formattedTime: String get() = formatTimestamp(timestampMs)

    /** 复制到剪贴板的完整文本 */
    fun fullText(): String = buildString {
        appendLine("错误码：$code（$description）")
        appendLine("发生时间：$formattedTime")
        appendLine("异常信息：$message")
        if (!jsStack.isNullOrBlank()) {
            appendLine("JS 堆栈：")
            append(jsStack)
        }
    }.trimEnd()

    companion object {
        /** 从任意异常转为结构化错误：优先取 PluginErrorException 的码与 JS 堆栈，否则智能归类 */
        fun from(e: Throwable): PluginError {
            val coded = e as? PluginErrorException
            val code = coded?.code ?: ErrorCodes.classify(e)
            return PluginError(
                code = code,
                description = ErrorCodes.describe(code),
                message = e.message ?: e.javaClass.simpleName,
                jsStack = coded?.jsStack,
                timestampMs = System.currentTimeMillis(),
            )
        }
    }
}

/** 统一时间戳格式（日志页 / 错误对话框共用） */
fun formatTimestamp(ms: Long): String = synchronized(TIME_FORMAT_LOCK) {
    TIME_FORMATTER.format(Date(ms))
}

private val TIME_FORMAT_LOCK = Any()
private val TIME_FORMATTER = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault())
