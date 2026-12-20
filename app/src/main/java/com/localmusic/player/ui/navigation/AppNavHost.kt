package com.localmusic.player.ui.navigation

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.lifecycle.viewmodel.compose.viewModel
import com.localmusic.player.data.local.AppPreferences
import com.localmusic.player.ui.main.DetailListScreen
import com.localmusic.player.ui.main.MainScreen
import com.localmusic.player.ui.player.PlayerScreen
import com.localmusic.player.ui.playlist.PlaylistDetailScreen
import com.localmusic.player.ui.playlist.PlaylistManagementScreen
import com.localmusic.player.ui.settings.DebugLogScreen
import com.localmusic.player.ui.settings.SettingsScreen
import com.localmusic.player.ui.sources.SourcesScreen
import com.localmusic.player.viewmodel.LibraryViewModel
import com.localmusic.player.viewmodel.PlayerViewModel

/**
 * 路由表（M1 文档 §5.1）。T4 接真实页面，占位屏移除。
 * - M1 仅注册「本地」单 Tab（决策 D5），搜索 Tab 待 M2 扩展，导航层不变。
 * - DETAIL 的 key 由 LongType 改 StringType（T4 修改原因：文件夹视图以目录路径为 key，
 *   无数字 ID；album/artist 传数字串，folder 传 URL 编码后的路径，接收侧 Uri.decode 还原）。
 */
object Routes {
    const val MAIN = "main"
    const val DETAIL = "detail/{type}/{key}"          // type: album|artist|folder
    const val PLAYER = "player"
    const val SETTINGS = "settings"
    const val SOURCES = "sources"                     // T10 音源管理
    const val DEBUG_LOG = "debug_log"                 // T15.1 调试日志
    const val PLAYLISTS = "playlists"                 // T20 歌单管理页
    const val PLAYLIST_DETAIL = "playlist/{id}"       // T20 歌单详情页

    fun detail(type: String, key: String): String = "detail/$type/${Uri.encode(key)}"
    fun playlistDetail(id: String): String = "playlist/${Uri.encode(id)}"
}

@Composable
fun AppNavHost() {
    val navController = rememberNavController()

    // 活动级作用域（T4 修复）：viewModel() 在 NavHost 外调用即绑定 Activity，
    // Main/Detail/Player/Settings 四页共享同一 LibraryViewModel / PlayerViewModel
    // → 同一 PlayerRepositoryImpl / MediaController / queueById。
    // 此前各 backstack entry 各持一份实例，命令能到 service 但状态映射（currentTrack 等）
    // 各自为政，导致播放页“未在播放”、迷你条不显示。
    val libraryViewModel: LibraryViewModel = viewModel()
    val playerViewModel: PlayerViewModel = viewModel()

    // 12.20V3（清单11）：后台播放开关——关闭时 Activity 进入 STOPPED（切后台/锁屏/回桌面）即暂停播放
    val appContext = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val backgroundPlay by AppPreferences.backgroundPlayFlow(appContext).collectAsState(initial = true)
    val latestBackgroundPlay = rememberUpdatedState(backgroundPlay)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && !latestBackgroundPlay.value) {
                if (playerViewModel.uiState.value.isPlaying) {
                    playerViewModel.togglePlayPause()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    NavHost(navController = navController, startDestination = Routes.MAIN) {
        composable(Routes.MAIN) {
            MainScreen(
                onOpenPlayer = { navController.navigate(Routes.PLAYER) },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                onOpenPlaylist = { id -> navController.navigate(Routes.playlistDetail(id)) },
                // 12.19V3：本地音乐 Tab 恢复「专辑/歌手/文件夹」浏览 → 复用 M1 的 DETAIL 路由
                onOpenDetail = { type, key -> navController.navigate(Routes.detail(type, key)) },
                libraryViewModel = libraryViewModel,
                playerViewModel = playerViewModel,
            )
        }
        composable(
            route = Routes.DETAIL,
            arguments = listOf(
                navArgument("type") { type = NavType.StringType },
                navArgument("key") { type = NavType.StringType },
            ),
        ) { entry ->
            DetailListScreen(
                type = entry.arguments?.getString("type").orEmpty(),
                key = Uri.decode(entry.arguments?.getString("key").orEmpty()),
                onBack = { navController.popBackStack() },
                onOpenPlayer = { navController.navigate(Routes.PLAYER) },
                libraryViewModel = libraryViewModel,
                playerViewModel = playerViewModel,
            )
        }
        composable(Routes.PLAYER) {
            PlayerScreen(
                onBack = { navController.popBackStack() },
                playerViewModel = playerViewModel,
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenSources = { navController.navigate(Routes.SOURCES) },
                onOpenDebugLog = { navController.navigate(Routes.DEBUG_LOG) },
                onOpenPlaylists = { navController.navigate(Routes.PLAYLISTS) },
                libraryViewModel = libraryViewModel,
            )
        }
        composable(Routes.SOURCES) {
            SourcesScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.DEBUG_LOG) {
            DebugLogScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.PLAYLISTS) {
            PlaylistManagementScreen(
                onBack = { navController.popBackStack() },
                onOpenPlaylist = { id -> navController.navigate(Routes.playlistDetail(id)) },
            )
        }
        composable(
            route = Routes.PLAYLIST_DETAIL,
            arguments = listOf(
                navArgument("id") { type = NavType.StringType },
            ),
        ) { entry ->
            PlaylistDetailScreen(
                playlistId = Uri.decode(entry.arguments?.getString("id").orEmpty()),
                onBack = { navController.popBackStack() },
                onOpenPlayer = { navController.navigate(Routes.PLAYER) },
                playerViewModel = playerViewModel,
            )
        }
    }
}
