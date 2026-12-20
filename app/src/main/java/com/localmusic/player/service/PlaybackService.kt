package com.localmusic.player.service

import android.content.Intent
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.localmusic.player.data.source.HeaderAwareDataSourceFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 播放服务（M1 文档 §4.1 + T8 睡眠定时器 Service 化）。
 *
 * 睡眠定时器（T8）：定时逻辑在 Service 进程内执行（session 自定义命令驱动），
 * 与 UI 页面生命周期完全解耦——UI 销毁不影响到期暂停，重复选择覆盖旧任务。
 * 解码 / 焦点 / becomingNoisy / 通知 / 锁屏控件仍由 Media3 框架托管。
 */
class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null

    /** Service 级作用域：存活至 onDestroy，独立于任何 UI 页面 */
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var sleepJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        // T14.1：取流走自定义数据源——按 uri 注入防盗链请求头（Referer/Cookie），
        // 否则 bilibili 等源的 CDN 会 403。DefaultMediaSourceFactory 仍自动识别 HLS/渐进式。
        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(
                "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36",
            )
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(8_000)
            .setReadTimeoutMs(8_000)
        // 12.19V1 修复：传入自定义 DataSource.Factory 后，DefaultMediaSourceFactory 不再自动
        // 包 DefaultDataSource，本地曲的 content:// URI 会直接落到 DefaultHttpDataSource 上，
        // 抛 MalformedURLException: unknown protocol: content（本地播放全部失败）。
        // 显式外包 DefaultDataSource.Factory：content:// / file:// / asset:// 走本地通道，
        // http(s) 才落到带防盗链请求头的 HeaderAwareDataSourceFactory。
        val mediaSourceFactory = DefaultMediaSourceFactory(
            DefaultDataSource.Factory(this, HeaderAwareDataSourceFactory(httpDataSourceFactory)),
        )
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
        mediaSession = MediaSession.Builder(this, player)
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                ): MediaSession.ConnectionResult {
                    // 自定义命令需在连接时声明可用，否则 controller 侧发送会被拒绝；
                    // playerCommands 给 ALL（播放控制全放行），sessionCommands 追加睡眠定时命令
                    val sessionCommands =
                        MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                            .add(SessionCommand(COMMAND_START_SLEEP_TIMER, Bundle.EMPTY))
                            .add(SessionCommand(COMMAND_CANCEL_SLEEP_TIMER, Bundle.EMPTY))
                            .build()
                    return MediaSession.ConnectionResult.accept(
                        sessionCommands,
                        Player.Commands.Builder().addAllCommands().build(),
                    )
                }

                override fun onCustomCommand(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    customCommand: SessionCommand,
                    args: Bundle,
                ): ListenableFuture<SessionResult> {
                    when (customCommand.customAction) {
                        COMMAND_START_SLEEP_TIMER -> {
                            val minutes = args.getInt(KEY_MINUTES, 0)
                            sleepJob?.cancel()   // 重新选择覆盖旧任务，不叠加
                            if (minutes > 0) {
                                sleepJob = serviceScope.launch {
                                    delay(minutes * 60_000L)
                                    session.player.pause()   // Service 统一控制播放器
                                }
                            }
                        }
                        COMMAND_CANCEL_SLEEP_TIMER -> sleepJob?.cancel()
                    }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
            })
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    /**
     * 用户从最近任务划掉 App：非播放态（idle 或空队列）直接停服务，
     * 播放中则保持（框架托管的前台服务继续）——MediaSessionService 官方模板行为。
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        sleepJob?.cancel()
        serviceScope.cancel()
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }

    companion object {
        const val COMMAND_START_SLEEP_TIMER = "com.localmusic.player.START_SLEEP_TIMER"
        const val COMMAND_CANCEL_SLEEP_TIMER = "com.localmusic.player.CANCEL_SLEEP_TIMER"
        const val KEY_MINUTES = "minutes"
    }
}
