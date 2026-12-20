package com.localmusic.player.util

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 调试日志（T15.1 引入）：进程内环形缓冲，记录最近 [MAX_EVENTS] 条「插件相关事件」
 * （加载 / 搜索 / getMediaSource 调用 / 播放 / 错误），供「设置 → 调试日志」页展示、
 * 一键复制与导出。每条含时间戳 + 模块 + 级别 + 错误码（可空）+ 详情。
 *
 * 同时镜像到 android.util.Log（logcat tag = "DebugLog/<module>"），真机验收仍可 logcat 取证。
 * 仅内存态、不落盘；进程重启即清空（错误码对照表见 [ErrorCodes]）。
 */
object DebugLog {

    const val MAX_EVENTS = 50

    enum class Level(val label: String) {
        INFO("INFO"), WARN("WARN"), ERROR("ERROR")
    }

    /** 单条日志事件 */
    data class Event(
        val timestampMs: Long,
        val module: String,
        val level: Level,
        val code: String?,
        val detail: String,
    ) {
        val formattedTime: String get() = formatTimestamp(timestampMs)

        /** 单行文本（复制/导出用） */
        fun line(): String = buildString {
            append(formattedTime)
            append(" [").append(level.label).append("] [").append(module).append("] ")
            if (!code.isNullOrBlank()) append(code).append("(").append(ErrorCodes.describe(code)).append(") ")
            append(detail)
        }
    }

    private val buffer = ArrayDeque<Event>()
    private val _events = MutableStateFlow<List<Event>>(emptyList())
    val events: StateFlow<List<Event>> = _events.asStateFlow()

    /** 记录一条事件（线程安全） */
    @Synchronized
    fun log(level: Level, module: String, code: String? = null, detail: String) {
        val event = Event(System.currentTimeMillis(), module, level, code, detail)
        buffer.addLast(event)
        while (buffer.size > MAX_EVENTS) buffer.removeFirst()
        _events.value = buffer.toList()

        // 镜像到 logcat（真机验收取证）
        val tag = "DebugLog/$module"
        val msg = if (code != null) "[$code] $detail" else detail
        when (level) {
            Level.INFO -> Log.i(tag, msg)
            Level.WARN -> Log.w(tag, msg)
            Level.ERROR -> Log.e(tag, msg)
        }
    }

    fun info(module: String, detail: String) = log(Level.INFO, module, null, detail)
    fun warn(module: String, detail: String) = log(Level.WARN, module, null, detail)
    fun error(module: String, code: String?, detail: String) = log(Level.ERROR, module, code, detail)

    /** 清空（调试日志页手动触发） */
    @Synchronized
    fun clear() {
        buffer.clear()
        _events.value = emptyList()
    }

    /** 导出全部事件为纯文本（每行一条，含错误码描述） */
    @Synchronized
    fun exportText(): String {
        if (buffer.isEmpty()) return "（暂无日志）"
        return buildString {
            appendLine("LocalMusicPlayer 调试日志 · 共 ${buffer.size} 条")
            appendLine("导出时间：${formatTimestamp(System.currentTimeMillis())}")
            appendLine("----------------------------------------")
            buffer.forEach { appendLine(it.line()) }
        }.trimEnd()
    }
}
