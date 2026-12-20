package com.localmusic.player.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.media3.common.Player
import androidx.lifecycle.viewModelScope
import com.localmusic.player.data.local.LrcLoader
import com.localmusic.player.data.local.LrcParser
import com.localmusic.player.data.local.LyricLine
import com.localmusic.player.data.source.SourceRegistry
import com.localmusic.player.data.source.SourceSong
import com.localmusic.player.data.source.StreamHeadersRegistry
import com.localmusic.player.data.repository.PlayerRepository
import com.localmusic.player.data.repository.PlayerRepositoryImpl
import com.localmusic.player.model.PlaybackUiState
import com.localmusic.player.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 12.19V4：倍速预设档位（点一次升一档，到底回绕）；默认 1.0x */
private val SPEED_PRESETS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

/** 歌词加载状态（T7） */
enum class LyricsStatus { LOADING, LOADED, NOT_FOUND }

data class LyricsUiState(
    val status: LyricsStatus = LyricsStatus.NOT_FOUND,
    val lines: List<LyricLine> = emptyList(),
)

/**
 * 播放状态层（M1 §4.2）。T7 新增：歌词加载（切歌驱动 IO 读取 .lrc）、睡眠定时器（到期暂停）。
 * 生命周期：构造即创建 PlayerRepositoryImpl（连接 PlaybackService），onCleared 释放。
 */
class PlayerViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: PlayerRepository = PlayerRepositoryImpl(application)

    /** 播放态（含 M1 兜底的 fatalError，UI 消费为对话框/提示后本地 dismiss） */
    val uiState: StateFlow<PlaybackUiState> = repository.playbackState

    /** 当前播放队列顺序视图（T5 队列抽屉数据源，与 MediaController playlist 同源同步） */
    val queue: StateFlow<List<Track>> = repository.queue

    /** 歌词状态（T7）：切歌驱动重新加载，status 驱动占位/面板 */
    private val _lyrics = MutableStateFlow(LyricsUiState())
    val lyrics: StateFlow<LyricsUiState> = _lyrics.asStateFlow()

    /** 睡眠定时器到期时间戳（null = 未启用，T8：UI 层仅记录用于倒计时显示，暂停由 Service 执行） */
    private val _sleepEndAtMs = MutableStateFlow<Long?>(null)
    val sleepEndAtMs: StateFlow<Long?> = _sleepEndAtMs.asStateFlow()

    /** 12.19V4：当前倍速（UI 显示「倍速 1.0x」；实际变速由 ExoPlayer PlaybackParameters 执行） */
    private val _playbackSpeed = MutableStateFlow(1.0f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    /** 12.19V5：切音质 / 换源进行中（防重复触发，UI 置灰） */
    private val _mediaSwitching = MutableStateFlow(false)
    val mediaSwitching: StateFlow<Boolean> = _mediaSwitching.asStateFlow()

    /** 12.19V5：切音质 / 换源结果消息（UI 一次性 Toast 后调 clearSwitchMessage 清空） */
    private val _switchMessage = MutableStateFlow<String?>(null)
    val switchMessage: StateFlow<String?> = _switchMessage.asStateFlow()

    fun clearSwitchMessage() {
        _switchMessage.value = null
    }

    /**
     * 12.19V5（功能项 6）：手动音质——按选定档位（super/high/standard/low；null=自动降级链）重取当前在线曲的流地址，
     * 原位替换当前条目并保持进度。所选档位取不到时由 MusicFreePluginSource 的链兜底，Toast 如实报命中的档位。
     */
    fun switchQuality(quality: String?) {
        val track = repository.playbackState.value.currentTrack ?: return
        val sourceId = track.sourceId
        val songId = track.remoteSongId
        if (sourceId == null || songId == null) {
            _switchMessage.value = "本地曲目不支持切换音质（仅在线曲可用）"
            return
        }
        if (_mediaSwitching.value) return
        _mediaSwitching.value = true
        viewModelScope.launch {
            try {
                val song = track.toSourceSong(songId)
                val resolved = withContext(Dispatchers.IO) {
                    SourceRegistry.resolvePlayUrl(getApplication(), sourceId, song, quality)
                }
                StreamHeadersRegistry.put(resolved.url, resolved.headers)
                repository.replaceCurrentMedia(
                    track.copy(
                        remoteUrl = resolved.url,
                        remoteHeaders = resolved.headers,
                        qualityLabel = resolved.qualityLabel ?: track.qualityLabel,
                        path = resolved.url,
                    ),
                )
                _switchMessage.value =
                    "音质切换完成：请求 ${quality ?: "自动"} → 命中 ${resolved.qualityLabel ?: "未知码率"}"
            } catch (e: Exception) {
                _switchMessage.value = "音质切换失败：${e.message?.take(80) ?: e.javaClass.simpleName}"
            } finally {
                _mediaSwitching.value = false
            }
        }
    }

    /**
     * 12.19V5（功能项 6）：手动换源——在目标已启用音源上按「歌名 歌手」搜索同名曲，取流后原位替换当前条目。
     * 选曲规则：仅认归一化标题完全一致（忽略空白/标点/大小写）；找不到则如实提示未找到同名曲。
     */
    fun switchSource(targetSourceId: String) {
        val track = repository.playbackState.value.currentTrack ?: return
        val originalSourceId = track.sourceId
        if (originalSourceId == null || track.remoteSongId == null) {
            _switchMessage.value = "本地曲目不支持换源（仅在线曲可用）"
            return
        }
        if (targetSourceId == originalSourceId) return
        if (_mediaSwitching.value) return
        _mediaSwitching.value = true
        viewModelScope.launch {
            try {
                val keyword = listOf(track.title, track.artist).filter { it.isNotBlank() }.joinToString(" ")
                val groups = withContext(Dispatchers.IO) {
                    SourceRegistry.searchAll(getApplication(), keyword)
                }
                val targetName = SourceRegistry.sources.value.firstOrNull { it.id == targetSourceId }?.name ?: "目标音源"
                val group = groups.firstOrNull { it.source.id == targetSourceId }
                val err = group?.error
                if (group == null || err != null) {
                    _switchMessage.value = "换源失败：$targetName 搜索出错${if (err != null) "（$err）" else ""}"
                    return@launch
                }
                // 只认「归一化标题完全一致」（去掉空白/标点、忽略大小写）；不做子串匹配——
                // 否则 "Love Stage!!" 会被 "LOVE" 这类短标题错配成另一首歌
                val norm = { s: String -> s.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "") }
                val candidates = group.songs
                val hit = candidates.firstOrNull { norm(it.title) == norm(track.title) }
                if (hit == null) {
                    _switchMessage.value = "换源失败：$targetName 未找到同名曲（搜到 ${candidates.size} 条）"
                    return@launch
                }
                val resolved = withContext(Dispatchers.IO) {
                    SourceRegistry.resolvePlayUrl(getApplication(), targetSourceId, hit, null)
                }
                StreamHeadersRegistry.put(resolved.url, resolved.headers)
                repository.replaceCurrentMedia(
                    track.copy(
                        sourceId = targetSourceId,
                        remoteSongId = hit.songId,
                        sourceLabel = targetName,
                        title = hit.title,
                        artist = hit.artist,
                        album = hit.album ?: "在线音乐",
                        coverUrl = hit.coverUrl ?: track.coverUrl,
                        remoteUrl = resolved.url,
                        remoteHeaders = resolved.headers,
                        qualityLabel = resolved.qualityLabel ?: hit.qualityLabel,
                        path = resolved.url,
                        bitrateKbps = null,
                    ),
                )
                _switchMessage.value = "已换源：$targetName · ${hit.title}（${resolved.qualityLabel ?: "未知码率"}）"
            } catch (e: Exception) {
                _switchMessage.value = "换源失败：${e.message?.take(80) ?: e.javaClass.simpleName}"
            } finally {
                _mediaSwitching.value = false
            }
        }
    }

    private fun Track.toSourceSong(songId: String): SourceSong = SourceSong(
        songId = songId,
        title = title,
        artist = artist,
        album = album.takeIf { it.isNotBlank() && it != "在线音乐" },
        coverUrl = coverUrl,
    )

    /**
     * 重试 / 跳过所需的上一次播放请求。
     * PlayerRepository 接口已冻结（无 retry 方法），重试语义在 VM 层用冻结方法组合实现：
     * retry = 同队列同起点重播；skip = 直接 next()（无下一首时由 Impl 兜底逻辑兜住）。
     */
    private var lastRequest: Pair<List<Track>, Int>? = null

    init {
        // 歌词随切歌加载：collectLatest 保证快速切歌时取消旧文件读取
        viewModelScope.launch {
            repository.playbackState
                .map { it.currentTrack?.id }
                .distinctUntilChanged()
                .collectLatest { id ->
                    if (id == null) {
                        _lyrics.value = LyricsUiState()
                        return@collectLatest
                    }
                    _lyrics.value = LyricsUiState(status = LyricsStatus.LOADING)
                    val track = repository.playbackState.value.currentTrack
                    val lines = track?.let { t ->
                        if (t.sourceId != null && t.remoteSongId != null) {
                            // T18：在线曲歌词 fallback——走音源 getLyric（LRC 文本 → LyricLine）
                            loadOnlineLyric(t)
                        } else {
                            // 本地曲：读同目录 .lrc（T12 自动补全已写同名 .lrc，直接读即可）
                            withContext(Dispatchers.IO) { LrcLoader.load(t) }
                        }
                    } ?: emptyList()
                    _lyrics.value = if (lines.isEmpty()) {
                        LyricsUiState(status = LyricsStatus.NOT_FOUND)
                    } else {
                        LyricsUiState(status = LyricsStatus.LOADED, lines = lines)
                    }
                }
        }
    }

    /**
     * T18：在线曲歌词 fallback——调音源 getLyric 拿 LRC 文本，解析为 [LyricLine]。
     * 失败/无歌词返回空列表（UI 显示「暂无歌词」，不报错不阻塞播放）。
     */
    private suspend fun loadOnlineLyric(track: Track): List<LyricLine> {
        val sourceId = track.sourceId ?: return emptyList()
        val songId = track.remoteSongId ?: return emptyList()
        return try {
            val song = SourceSong(
                songId = songId,
                title = track.title,
                artist = track.artist,
                album = track.album,
                coverUrl = track.coverUrl,
            )
            val lrc = SourceRegistry.resolveLyric(getApplication(), sourceId, song)
            if (lrc.isNullOrBlank()) emptyList() else LrcParser.parse(lrc)
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** 播放入口：整个视图入队（M1 文档 §5.2），保证上下曲连续 */
    fun playTracks(tracks: List<Track>, startIndex: Int) {
        lastRequest = tracks to startIndex
        repository.playTracks(tracks, startIndex)
    }

    /** 彻底失败后的「重试」：同队列从头请求，Impl 清 fatalError */
    fun retry() {
        val (tracks, index) = lastRequest ?: return
        repository.playTracks(tracks, index)
    }

    /**
     * 致命失败弹窗的「跳过」（12.19V2，Hugo 拍板方案 A）：
     * - 队列里还有下一首可跳（非队尾，或列表循环可回绕，或随机模式下仍有其它曲）→ 交给队列真实位置 next()；
     * - 已在队尾且无下一首 → 调仓库清错停播并关弹窗。
     * 原实现只调 next()，队尾时是 no-op，fatalError 永远清不掉 → 弹窗卡死。
     */
    fun skipFailed() {
        val state = repository.playbackState.value
        val current = state.currentTrack
        val queue = repository.queue.value
        val index = if (current == null) -1 else queue.indexOfLast { it.id == current.id }
        val canAdvance = index >= 0 && (
            index < queue.lastIndex ||
                state.repeatMode == Player.REPEAT_MODE_ALL ||
                (state.shuffleOn && queue.size > 1)
            )
        if (canAdvance) repository.next() else repository.dismissFatalError()
    }

    fun togglePlayPause() = repository.togglePlayPause()

    fun seekTo(ms: Long) = repository.seekTo(ms)

    fun next() = repository.next()

    fun previous() = repository.previous()

    fun setRepeatMode(mode: Int) = repository.setRepeatMode(mode)

    fun toggleShuffle(on: Boolean) = repository.toggleShuffle(on)

    /**
     * 12.19V4：切换倍速（1.0 → 1.25 → 1.5 → 2.0 → 0.5 → 0.75 → 1.0）。
     * 只存 VM 内存态（不跨进程持久化）；播放器侧 PlaybackParameters 跨曲目保持。
     */
    fun cyclePlaybackSpeed() {
        val current = _playbackSpeed.value
        val idx = SPEED_PRESETS.indexOfFirst { kotlin.math.abs(it - current) < 0.001f }.coerceAtLeast(0)
        val next = SPEED_PRESETS[(idx + 1) % SPEED_PRESETS.size]
        _playbackSpeed.value = next
        repository.setPlaybackSpeed(next)
    }

    /** 追加单曲到队列末尾（T5） */
    fun addToQueue(track: Track) = repository.addToQueue(track)

    /** 队列抽屉切歌：跳转到指定位置并播放（T5） */
    fun seekToIndex(index: Int) = repository.seekToIndex(index)

    /** 移除队列内指定位置的曲目（T6 左滑删除） */
    fun removeQueueItem(index: Int) = repository.removeQueueItem(index)

    /** 队列内 from→to 重排（T6 长按拖动提交） */
    fun moveQueueItem(from: Int, to: Int) = repository.moveQueueItem(from, to)

    /** 启动睡眠定时器（T8）：UI 记录到期时间供倒计时显示，实际暂停由 PlaybackService 执行 */
    fun startSleepTimer(minutes: Int) {
        _sleepEndAtMs.value = System.currentTimeMillis() + minutes * 60_000L
        repository.startSleepTimer(minutes)
    }

    fun cancelSleepTimer() {
        _sleepEndAtMs.value = null
        repository.cancelSleepTimer()
    }

    override fun onCleared() {
        repository.release()
        super.onCleared()
    }
}
