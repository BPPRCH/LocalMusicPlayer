package com.localmusic.player.data.repository

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.localmusic.player.data.audio.EqualizerManager
import com.localmusic.player.data.local.AppPreferences
import com.localmusic.player.data.source.SourceRegistry
import com.localmusic.player.data.source.SourceSong
import com.localmusic.player.data.source.StreamHeadersRegistry
import com.localmusic.player.model.PlaybackError
import com.localmusic.player.model.PlaybackUiState
import com.localmusic.player.model.Track
import com.localmusic.player.service.PlaybackService
import com.localmusic.player.util.DebugLog
import com.localmusic.player.util.ErrorCodes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.google.common.util.concurrent.ListenableFuture

/**
 * PlayerRepository 的 MediaController 实现（M1 技术设计文档 §4.2）。
 * UI 层只认 PlayerRepository 接口，不触碰 ExoPlayer / MediaController ——
 * 这是 M3 聚合源叠加与 Windows 复用的隔离前提。
 *
 * 生命周期与连接时机（详见 T3 交付清单）：
 * - 构造即 buildAsync 发起连接（异步非阻塞），连接完成前收到 playTracks 会挂起为 pending 请求；
 * - 内部自建 scope（Main.immediate）承载状态同步与进度轮询，release() 时整体取消；
 * - 连接持有者进程内单例（当前由 PlayerViewModel 创建，onCleared 时 release）。
 */
internal class PlayerRepositoryImpl(context: Context) : PlayerRepository {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _playbackState = MutableStateFlow(PlaybackUiState())
    override val playbackState: StateFlow<PlaybackUiState> = _playbackState.asStateFlow()

    private val _queue = MutableStateFlow<List<Track>>(emptyList())
    override val queue: StateFlow<List<Track>> = _queue.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null

    /** 当前队列的 Track 索引：mediaId -> Track，曲目切换时恢复模型对象用 */
    private var queueById: Map<Long, Track> = emptyMap()

    /** 连接完成前收到的播放请求，连接成功后补执行 */
    private var pendingPlay: Pair<List<Track>, Int>? = null

    private var consecutiveErrors = 0
    private var progressPollingJob: Job? = null

    /** T18 断链重取：track id -> 已重试次数，上限防死循环 */
    private val resolveRetries = HashMap<Long, Int>()

    /** T18 播放成功统计去重：上次已计成功的 track id（避免缓冲抖动重复计数） */
    private var lastSuccessTrackId: Long? = null

    init {
        connect()
    }

    private fun connect() {
        val token = SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
        val future = MediaController.Builder(appContext, token).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                val c = try {
                    future.get()
                } catch (e: Exception) {
                    // 连接失败零容忍：可观测（日志）但不崩溃；后续操作按无 controller 静默忽略
                    Log.w(TAG, "MediaController connect failed", e)
                    null
                }
                if (c != null) {
                    controller = c
                    c.addListener(playerListener)
                    syncFrom(c)
                    startProgressPolling()
                    // T7 冷启动恢复：DataStore 里的队列/位置/模式，无声还原一次
                    scope.launch { restorePersisted() }
                    pendingPlay?.let { (tracks, index) -> playTracks(tracks, index) }
                    pendingPlay = null
                }
            },
            ContextCompat.getMainExecutor(appContext),
        )
    }

    override fun playTracks(tracks: List<Track>, startIndex: Int) {
        if (tracks.isEmpty()) return
        // T22 防御性日志：所有播放入口统一记录，便于日志页定位「播放是否触发额外事件」
        DebugLog.info(
            "PlayerRepository",
            "playTracks 请求：共 ${tracks.size} 首，起点 $startIndex，首曲=${tracks.firstOrNull()?.title}",
        )
        val c = controller
        if (c == null) {
            // 连接未完成：缓存为首查 pending，连接回调里补执行（首播竞态兜底）
            pendingPlay = tracks to startIndex
            return
        }
        queueById = tracks.associateBy { it.id }
        consecutiveErrors = 0
        c.setMediaItems(tracks.map { it.toMediaItem() })
        c.seekToDefaultPosition(startIndex.coerceIn(0, tracks.lastIndex))
        c.prepare()
        c.play()
        _playbackState.update { it.copy(fatalError = null) }
    }

    override fun togglePlayPause() {
        val c = controller ?: return
        if (c.isPlaying) c.pause() else c.play()
    }

    override fun seekTo(ms: Long) {
        controller?.seekTo(ms.coerceAtLeast(0))
    }

    override fun next() {
        controller?.takeIf { it.hasNextMediaItem() }?.seekToNextMediaItem()
    }

    override fun previous() {
        controller?.takeIf { it.hasPreviousMediaItem() }?.seekToPreviousMediaItem()
    }

    override fun setRepeatMode(mode: Int) {
        controller?.repeatMode = mode
    }

    override fun toggleShuffle(on: Boolean) {
        controller?.shuffleModeEnabled = on
    }

    // 12.19V4：倍速（0.5x–2.0x 由 VM 预设档位给出；PlaybackParameters 跨曲目保持）
    override fun setPlaybackSpeed(speed: Float) {
        controller?.setPlaybackParameters(PlaybackParameters(speed.coerceIn(0.5f, 2.0f)))
    }

    // 12.19V5：切源 / 换音质后原位替换当前条目——保持队列下标与进度，立即播放
    override fun replaceCurrentMedia(updated: Track) {
        val c = controller ?: return
        val index = c.currentMediaItemIndex
        if (index < 0 || index >= c.mediaItemCount) return
        val positionMs = c.currentPosition.coerceAtLeast(0L)
        queueById = queueById + (updated.id to updated)
        consecutiveErrors = 0
        resolveRetries.remove(updated.id)
        c.replaceMediaItem(index, updated.toMediaItem())
        c.seekTo(index, positionMs)
        c.prepare()
        c.play()
        _playbackState.update { it.copy(fatalError = null) }
    }

    override fun addToQueue(track: Track) {
        val c = controller ?: return
        // 队列内歌曲 id 唯一（产品决策 2026-10-25）：重复追加静默忽略，
        // UI 层依据 queue 状态给出「已在播放队列中」反馈
        if (queueById.containsKey(track.id)) return
        // registry 收录新曲目，TIMELINE_CHANGED 事件到达后 refreshQueue 反查出顺序视图
        queueById = queueById + (track.id to track)
        c.addMediaItems(listOf(track.toMediaItem()))
    }

    override fun seekToIndex(index: Int) {
        val c = controller ?: return
        if (index in 0 until c.mediaItemCount) {
            c.seekToDefaultPosition(index)
            c.play()   // 队列抽屉切歌语义：跳转即播放
        }
    }

    override fun removeQueueItem(index: Int) {
        val c = controller ?: return
        if (index in 0 until c.mediaItemCount) {
            // 移除当前播放曲时 Media3 自动过渡到相邻曲，无需手动 seek
            c.removeMediaItem(index)
        }
    }

    override fun moveQueueItem(from: Int, to: Int) {
        val c = controller ?: return
        if (from in 0 until c.mediaItemCount &&
            to in 0 until c.mediaItemCount && from != to
        ) {
            c.moveMediaItem(from, to)
        }
    }

    override fun startSleepTimer(minutes: Int) {
        val c = controller ?: return
        // 定时执行在 PlaybackService（serviceScope），UI 进程死活无关
        val args = Bundle().apply { putInt(PlaybackService.KEY_MINUTES, minutes) }
        c.sendCustomCommand(
            SessionCommand(PlaybackService.COMMAND_START_SLEEP_TIMER, Bundle.EMPTY),
            args,
        )
    }

    override fun cancelSleepTimer() {
        val c = controller ?: return
        c.sendCustomCommand(
            SessionCommand(PlaybackService.COMMAND_CANCEL_SLEEP_TIMER, Bundle.EMPTY),
            Bundle.EMPTY,
        )
    }

    override fun release() {
        progressPollingJob?.cancel()
        scope.cancel()
        controller?.release()
        controller = null
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        pendingPlay = null
    }

    override fun restoreQueue(tracks: List<Track>, startIndex: Int, positionMs: Long) {
        val c = controller ?: return
        if (tracks.isEmpty()) return
        queueById = tracks.associateBy { it.id }
        c.setMediaItems(tracks.map { it.toMediaItem() })
        c.seekTo(startIndex.coerceIn(0, tracks.lastIndex), positionMs.coerceAtLeast(0))
        c.prepare()
        // 恢复不 play：还原界面状态，等待用户手动播放
        _playbackState.update { it.copy(fatalError = null) }
        refreshQueue(c)
    }

    // 12.19V2（Hugo 拍板 A）：致命失败弹窗「跳过」但已无下一首可跳时——清错、停播、关弹窗。
    // 用 stop() 而非 pause()：把播放器退回 IDLE 并归零当前曲位置，避免停在错误进度；
    // 用户随后在列表点歌（playTracks）或再点播放键即可重新起播。
    override fun dismissFatalError() {
        consecutiveErrors = 0
        controller?.stop()
        _playbackState.update { it.copy(isPlaying = false, fatalError = null) }
    }

    // ———— T7 持久化 ————

    private var restoreDone = false
    private var saveTick = 0

    private suspend fun restorePersisted() {
        if (restoreDone) return
        val saved = AppPreferences.loadPlaybackOnce(appContext)
        // T8：自定义槽位数据先装载（attach 可能已触发），完成后重应用保证自定义参数生效
        EqualizerManager.loadCustomPresets(appContext)
        EqualizerManager.reapplyCurrent()
        if (saved.queue.isEmpty()) return
        restoreQueue(saved.queue, saved.startIndex, saved.positionMs)
        controller?.let { c ->
            c.repeatMode = saved.repeatMode
            c.shuffleModeEnabled = saved.shuffleOn
        }
        restoreDone = true
    }

    /** 节流保存：换曲/暂停强制，播放中每 10 个轮询周期（5s）一次 */
    private fun savePlaybackThrottled(force: Boolean) {
        val c = controller ?: return
        saveTick++
        if (!force && saveTick % 10 != 0) return
        val tracks = _queue.value
        if (tracks.isEmpty()) return
        val index = c.currentMediaItemIndex
        val position = c.currentPosition
        val repeat = c.repeatMode
        val shuffle = c.shuffleModeEnabled
        scope.launch {
            AppPreferences.savePlayback(appContext, tracks, index, position, repeat, shuffle)
        }
    }

    // ———————— 内部：状态同步 ————————

    /**
     * 统一入口：Media3 批量事件一次全量同步，避免多回调交叉更新。
     * UI 的进度刷新不依赖此路径（另有 500ms 轮询）。
     */
    private val playerListener = object : Player.Listener {

        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(
                    Player.EVENT_PLAYBACK_STATE_CHANGED,
                    Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_PLAY_WHEN_READY_CHANGED,
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_REPEAT_MODE_CHANGED,
                    Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                )
            ) {
                // 成功就绪即清零失败连击（M1 兜底：连续计数只统计连续失败）
                if (events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) &&
                    player.playbackState == Player.STATE_READY
                ) {
                    consecutiveErrors = 0
                    // T18 播放成功统计：新曲目进入 READY 且正在播放时计一次成功（按 track 去重）
                    val trackId = player.currentMediaItem?.mediaId?.toLongOrNull()
                    if (player.isPlaying && trackId != null && trackId != lastSuccessTrackId) {
                        lastSuccessTrackId = trackId
                        scope.launch { AppPreferences.recordPlaySuccess(appContext) }
                    }
                }
                syncFrom(player)
                // 队列视图跟随真实 timeline（setMediaItems / addMediaItems 统一入口）
                if (events.contains(Player.EVENT_TIMELINE_CHANGED)) {
                    refreshQueue(player)
                }
                // T7 持久化：换曲/暂停强制保存，其余靠轮询节流
                if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION) ||
                    events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED)
                ) {
                    savePlaybackThrottled(force = true)
                }
            }
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            // T7 均衡器：sessionId 就绪后绑定（预设名从 DataStore 恢复）
            scope.launch {
                val preset = AppPreferences.eqPresetFlow(appContext).first()
                EqualizerManager.attach(audioSessionId, preset)
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            handlePlaybackError(error)
        }
    }

    /**
     * M1 简化兜底（文档 §4.4）：
     * 单曲错误 → 计数 +1，有下一首则自动跳过（prepare+play）；
     * 连续 3 首 → 停止并置 fatalError（用户可见报错，UI 层消费）；
     * 队尾单曲失败 → 无处可跳，等同彻底失败，立即报错。
     *
     * T18：在线曲（sourceId 非空）失败优先走「断链重取」——链接过期/断网时重新取链续播，
     * 而非直接跳过；重取仍失败再回落原兜底。
     */
    private fun handlePlaybackError(error: PlaybackException) {
        DebugLog.error(
            "PlayerRepository",
            ErrorCodes.PLAYER_ERROR,
            "播放器错误 errorCode=${error.errorCode} name=${error.errorCodeName} message=${error.message}",
        )
        val c = controller ?: return
        val currentTrack = c.currentMediaItem?.mediaId?.toLongOrNull()?.let { queueById[it] }
        if (currentTrack?.sourceId != null && currentTrack.remoteSongId != null &&
            resolveRetries.getOrDefault(currentTrack.id, 0) < MAX_RESOLVE_RETRIES
        ) {
            retryResolveOnline(currentTrack, error)
            return
        }
        advanceOnError(c, error)
    }

    /** 原 M1 兜底：连续失败计数 → 跳过下一首 / 彻底失败报错 */
    private fun advanceOnError(c: MediaController, error: PlaybackException) {
        consecutiveErrors++
        if (consecutiveErrors >= MAX_CONSECUTIVE_ERRORS || !c.hasNextMediaItem()) {
            c.pause()
            _playbackState.update {
                it.copy(
                    isPlaying = false,
                    fatalError = PlaybackError(
                        message = error.errorCodeName,
                        failedCount = consecutiveErrors,
                    ),
                )
            }
            // T18 播放失败统计
            scope.launch { AppPreferences.recordPlayFailure(appContext) }
            return
        }
        c.seekToNextMediaItem()
        c.prepare()
        c.play()
    }

    /** T18：在线曲断链重取——重新 resolve 播放地址，替换 MediaItem 后从断点续播（有重试上限） */
    private fun retryResolveOnline(track: Track, error: PlaybackException) {
        val c = controller ?: return
        val index = c.currentMediaItemIndex
        val positionMs = c.currentPosition
        resolveRetries[track.id] = resolveRetries.getOrDefault(track.id, 0) + 1
        val attempt = resolveRetries[track.id]!!
        DebugLog.warn(
            "PlayerRepository",
            "在线曲播放失败，重新取链（第 $attempt 次）：${track.title}（${error.errorCodeName}）",
        )
        scope.launch {
            try {
                val song = SourceSong(
                    songId = track.remoteSongId!!,
                    title = track.title,
                    artist = track.artist,
                    album = track.album,
                    coverUrl = track.coverUrl,
                )
                val resolved = SourceRegistry.resolvePlayUrl(appContext, track.sourceId!!, song)
                StreamHeadersRegistry.put(resolved.url, resolved.headers)
                val newTrack = track.copy(
                    remoteUrl = resolved.url,
                    remoteHeaders = resolved.headers,
                    qualityLabel = resolved.qualityLabel ?: track.qualityLabel,
                )
                queueById = queueById + (track.id to newTrack)
                c.replaceMediaItem(index, newTrack.toMediaItem())
                c.seekTo(index, positionMs)
                c.prepare()
                c.play()
                consecutiveErrors = 0
                resolveRetries.remove(track.id)
                DebugLog.info(
                    "PlayerRepository",
                    "重新取链成功，断点续播 positionMs=$positionMs 码率=${resolved.qualityLabel ?: "未知"}",
                )
            } catch (e: Exception) {
                DebugLog.error("PlayerRepository", ErrorCodes.PLAYER_ERROR, "重新取链失败：${e.message}")
                advanceOnError(c, error)
            }
        }
    }

    private fun syncFrom(player: Player) {
        val mediaId = player.currentMediaItem?.mediaId
        val currentTrack = mediaId?.toLongOrNull()?.let { queueById[it] }
        _playbackState.update {
            it.copy(
                currentTrack = currentTrack,
                isPlaying = player.isPlaying,
                positionMs = player.currentPosition.coerceAtLeast(0),
                durationMs = player.duration.takeIf { d -> d > 0 } ?: 0L,
                repeatMode = player.repeatMode,
                shuffleOn = player.shuffleModeEnabled,
                isBuffering = player.playbackState == Player.STATE_BUFFERING,   // T10 在线流缓冲态
            )
        }
    }

    /** 从真实 timeline 重建顺序队列视图；registry 外的条目（不应出现）跳过 */
    private fun refreshQueue(player: Player) {
        val items = ArrayList<Track>(player.mediaItemCount)
        for (i in 0 until player.mediaItemCount) {
            val track = player.getMediaItemAt(i).mediaId
                ?.toLongOrNull()?.let { queueById[it] }
            if (track != null) items.add(track)
        }
        _queue.value = items
    }

    /**
     * 进度轮询（500ms）：接口冻结的 playbackState 不含实时 position 查询方法，
     * 文档原定「UI 层轮询」因此下沉到 Impl 内部——语义等价（UI 仍纯 collect，无双向绑定），
     * 播放器未就绪时 duration 为 TIME_UNSET，保持原值不闪烁。
     */
    private fun startProgressPolling() {
        progressPollingJob?.cancel()
        progressPollingJob = scope.launch {
            while (isActive) {
                val c = controller
                if (c != null) {
                    _playbackState.update {
                        it.copy(
                            positionMs = c.currentPosition.coerceAtLeast(0),
                            durationMs = c.duration.takeIf { d -> d > 0 } ?: 0L,
                        )
                    }
                    savePlaybackThrottled(force = false)
                }
                delay(PROGRESS_INTERVAL_MS)
            }
        }
    }

    // ———————— 模型转换 ————————

    /** 曲目 -> MediaItem：本地走 MediaStore URI；在线曲（remoteUrl 非空）直接用流地址（HLS 自动识别） */
    private fun Track.toMediaItem(): MediaItem {
        val remoteUrlValue = remoteUrl
        val playUri: Uri = if (remoteUrlValue != null) {
            Uri.parse(remoteUrlValue)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI.buildUpon()
                .appendPath(id.toString()).build()
        }
        val artworkUri: Uri? = if (remoteUrlValue != null) {
            coverUrl?.let { Uri.parse(it) }
        } else {
            Uri.parse("content://media/external/audio/albumart/$albumId")
        }
        return MediaItem.Builder()
            .setMediaId(id.toString())
            .setUri(playUri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .setAlbumTitle(album)
                    .setArtworkUri(artworkUri)
                    .build(),
            )
            .build()
    }

    companion object {
        private const val TAG = "PlayerRepositoryImpl"
        private const val PROGRESS_INTERVAL_MS = 500L
        private const val MAX_CONSECUTIVE_ERRORS = 3
        private const val MAX_RESOLVE_RETRIES = 2
    }
}
