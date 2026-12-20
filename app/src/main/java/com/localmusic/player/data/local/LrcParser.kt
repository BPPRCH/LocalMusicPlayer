package com.localmusic.player.data.local

import com.localmusic.player.model.Track
import java.io.File

/** 单行歌词：时间戳 + 文本 */
data class LyricLine(val timeMs: Long, val text: String)

/**
 * .lrc 歌词文件加载（T7）：同目录、同名（扩展名 .lrc）。
 * 需要所有文件访问权限（MANAGE_EXTERNAL_STORAGE，设置页引导授权）；
 * 无权限或文件缺失返回空列表（UI 显示「暂无歌词」）。
 */
object LrcLoader {

    fun load(track: Track): List<LyricLine> {
        val lrcPath = track.path.substringBeforeLast('.') + ".lrc"
        val file = File(lrcPath)
        if (!file.exists() || !file.canRead()) return emptyList()
        return runCatching { LrcParser.parse(file.readText()) }.getOrDefault(emptyList())
    }
}

/**
 * LRC 歌词解析（纯函数，可单测）。
 * 支持 [mm:ss]、[mm:ss.xx]、[mm:ss.xxx]、多时间戳一行；无时间戳行（[ti:] 等元数据）过滤；
 * 输出按时间升序。
 */
object LrcParser {

    private val TIME_REGEX = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")

    fun parse(raw: String): List<LyricLine> {
        val lines = mutableListOf<LyricLine>()
        raw.lines().forEach { rawLine ->
            val matches = TIME_REGEX.findAll(rawLine).toList()
            if (matches.isEmpty()) return@forEach
            val text = rawLine.substringAfterLast(']').trim()
            if (text.isEmpty()) return@forEach
            matches.forEach { match ->
                val minutes = match.groupValues[1].toLong()
                val seconds = match.groupValues[2].toLong()
                val fraction = match.groupValues[3]
                val fractionMs = when (fraction.length) {
                    0 -> 0L
                    1 -> fraction.toLong() * 100
                    2 -> fraction.toLong() * 10
                    else -> fraction.take(3).toLong()
                }
                lines += LyricLine(
                    timeMs = minutes * 60_000 + seconds * 1000 + fractionMs,
                    text = text,
                )
            }
        }
        return lines.sortedBy { it.timeMs }
    }

    /** 当前应高亮的行（最后一个 timeMs <= positionMs 的行），无匹配返回 -1 */
    fun currentLineIndex(lines: List<LyricLine>, positionMs: Long): Int {
        var index = -1
        for (i in lines.indices) {
            if (lines[i].timeMs <= positionMs) index = i else break
        }
        return index
    }
}
