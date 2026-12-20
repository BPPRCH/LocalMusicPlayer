package com.localmusic.player.ui.main

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.localmusic.player.R
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.localmusic.player.model.PlaybackUiState
import com.localmusic.player.model.Playlist
import com.localmusic.player.ui.components.CreatePlaylistDialog
import com.localmusic.player.ui.components.ErrorDetailDialog
import com.localmusic.player.ui.components.copyToClipboard
import com.localmusic.player.util.ErrorCodes
import com.localmusic.player.ui.components.TrackRow
import com.localmusic.player.ui.navigation.MainTab
import com.localmusic.player.ui.permission.audioPermissionString
import com.localmusic.player.data.local.FavoritesRepository
import com.localmusic.player.data.source.SourceRegistry
import com.localmusic.player.data.source.SourceSearchGroup
import com.localmusic.player.data.source.SourceSong
import com.localmusic.player.data.source.StreamHeadersRegistry
import com.localmusic.player.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import com.localmusic.player.ui.permission.openAppDetails
import com.localmusic.player.ui.player.MiniPlayerBar
import com.localmusic.player.ui.player.QueueModalSheet
import com.localmusic.player.util.DebugLog
import com.localmusic.player.util.PluginError
import com.localmusic.player.viewmodel.LibraryStatus
import com.localmusic.player.viewmodel.LibraryUiState
import com.localmusic.player.viewmodel.LibraryViewModel
import com.localmusic.player.viewmodel.PlayerViewModel
import kotlinx.coroutines.delay

/**
 * 首页（M1 文档 §5.1 / §5.2）：
 * - 顶栏：应用名 + 设置入口 + 顶部 TabRow 三栏（搜索 / 歌单 / 本地音乐，T29 调整）
 * - 「搜索」Tab：搜索框 + 在线/本地合并结果（在线优先，T25）
 * - 「歌单」Tab：歌单列表 + 新建歌单入口（T23）
 * - 「本地音乐」Tab：MediaStore 全量曲目平铺列表 + 播放全部（T29 新增，替代「我的收藏」）
 * - 底部常驻迷你播放条（队列有当前曲目时）
 * 权限请求与 ON_RESUME 生命周期刷新在本页承载，MainActivity 不参与。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    onOpenPlayer: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onOpenDetail: (String, String) -> Unit,
    libraryViewModel: LibraryViewModel = viewModel(),
    playerViewModel: PlayerViewModel = viewModel(),
) {
    val uiState by libraryViewModel.uiState.collectAsState()
    val playbackState by playerViewModel.uiState.collectAsState()
    val queue by playerViewModel.queue.collectAsState()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var showQueueSheet by remember { mutableStateOf(false) }
    var playbackError by remember { mutableStateOf<PluginError?>(null) }

    // T19：歌单列表（反应式），驱动「歌单」Tab（T29 起「我的收藏」Tab 移除，收藏数据仍留在歌单/播放页）
    val playlists by FavoritesRepository.playlists.collectAsState()

    // T23 纠偏：顶部 Tab 选中状态（Scaffold 层单一权威状态；Int 下标便于 rememberSaveable 跨重建保留）
    var selectedTabIndex by rememberSaveable { mutableStateOf(MainTab.ALL.indexOf(MainTab.SearchMusic)) }
    val selectedTab = MainTab.ALL.getOrElse(selectedTabIndex) { MainTab.SearchMusic }

    // T7 本地搜索：输入停止 300ms 后刷新结果（防抖），内存过滤（数据源即 MediaStore 索引投影）
    // T22 修复：搜索状态必须 rememberSaveable（而非 remember），组合实例重建后不清零。
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var debouncedQuery by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(searchQuery) {
        if (searchQuery.isBlank()) {
            debouncedQuery = ""
            return@LaunchedEffect
        }
        delay(300)
        debouncedQuery = searchQuery.trim()
    }
    val searchResults = remember(debouncedQuery, uiState.tracks) {
        if (debouncedQuery.isBlank()) {
            emptyList()
        } else {
            uiState.tracks.filter { track ->
                track.title.contains(debouncedQuery, ignoreCase = true) ||
                    track.artist.contains(debouncedQuery, ignoreCase = true) ||
                    track.album.contains(debouncedQuery, ignoreCase = true)
            }
        }
    }

    // T25：搜索统一——本地结果即时内存过滤，在线结果异步并行查询（常开，无本地/在线切换），
    // 最终在结果列表里合并为「在线在前、本地在后」。在线整轮失败 try-catch 兜底，不影响本地结果展示。
    var onlineGroups by remember { mutableStateOf<List<SourceSearchGroup>>(emptyList()) }
    var onlineSearching by remember { mutableStateOf(false) }
    val installedSources by SourceRegistry.sources.collectAsState()
    val onlineSourceCount = installedSources.count { it.enabled }
    // T30：音源装载完成后记录启用数，定位「无启用音源 → 在线搜索静默失效」这类问题
    LaunchedEffect(Unit) {
        SourceRegistry.load(context)
        val all = SourceRegistry.sources.value
        val enabled = all.filter { it.enabled }
        DebugLog.info(
            "MainScreen",
            "音源装载完成：共 ${all.size} 个，启用 ${enabled.size} 个" +
                if (enabled.isEmpty()) "（在线搜索将跳过，请到「设置 → 音源管理」导入并启用）"
                else "（${enabled.joinToString { it.name }}）",
        )
    }
    LaunchedEffect(debouncedQuery, onlineSourceCount) {
        if (debouncedQuery.isBlank() || onlineSourceCount == 0) {
            onlineGroups = emptyList()
            onlineSearching = false
            if (debouncedQuery.isNotBlank() && onlineSourceCount == 0) {
                // T30：有搜索词但无启用音源——此前静默返回空，用户只见「未找到」，无法定位原因
                DebugLog.warn("MainScreen", "在线搜索未执行：无启用音源（设置 → 音源管理）")
            }
            return@LaunchedEffect
        }
        onlineSearching = true
        DebugLog.info("MainScreen", "开始在线搜索 keyword=$debouncedQuery 启用音源数=$onlineSourceCount")
        try {
            val groups = SourceRegistry.searchAll(context, debouncedQuery)
            onlineGroups = groups
            // T30：逐源落日志（成功条数 / 失败原因），此前错误被折叠进 group.error 从不展示
            groups.forEach { g ->
                if (g.error != null) {
                    DebugLog.error("MainScreen", null, "音源 ${g.source.name} 搜索失败：${g.error}")
                } else {
                    DebugLog.info("MainScreen", "音源 ${g.source.name} 返回 ${g.songs.size} 首")
                }
            }
        } catch (e: Exception) {
            onlineGroups = emptyList()
            DebugLog.warn("MainScreen", "在线搜索失败（本地结果不受影响）：${e.message}")
        } finally {
            onlineSearching = false
        }
    }
    val coroutineScope = rememberCoroutineScope()

    // 运行时权限请求（M1 文档 §3.4）：权限串按版本选择；回调无论授予/拒绝都重建数据流
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { _ ->
        libraryViewModel.refresh()
    }

    // 用户从系统设置改权限后返回：ON_RESUME 重建数据流，授权状态变化总有出路
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                libraryViewModel.refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 12.20V2（清单15）：Tab 左右滑动切换的阈值与累计位移（数组当可变容器，不触发重组）
    val tabSwipeThresholdPx = with(LocalDensity.current) { 72.dp.toPx() }
    val tabDrag = remember { floatArrayOf(0f) }

    Scaffold(
        topBar = {
            MainTopBar(
                selectedIndex = selectedTabIndex,
                onTabSelected = { selectedTabIndex = it },
                onOpenSettings = onOpenSettings,
            )
        },
        bottomBar = {
            val track = playbackState.currentTrack
            if (track != null) {
                MiniPlayerBar(
                    track = track,
                    isPlaying = playbackState.isPlaying,
                    onToggle = playerViewModel::togglePlayPause,
                    onOpen = onOpenPlayer,
                    onOpenQueue = { showQueueSheet = true },
                )
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                // 12.20V2（清单15）：首页内容区左右滑动切 Tab（左滑下一个 / 右滑上一个）。
                // 子级横向滚动（本地音乐 chips 等）先消费时检测自动取消；纵向滚动/手势不受影响。
                .pointerInput(selectedTabIndex) {
                    detectHorizontalDragGestures(
                        onDragStart = { tabDrag[0] = 0f },
                        onHorizontalDrag = { _, dragAmount -> tabDrag[0] += dragAmount },
                        onDragEnd = {
                            val total = tabDrag[0]
                            tabDrag[0] = 0f
                            if (total <= -tabSwipeThresholdPx) {
                                selectedTabIndex = (selectedTabIndex + 1).coerceAtMost(MainTab.ALL.lastIndex)
                            } else if (total >= tabSwipeThresholdPx) {
                                selectedTabIndex = (selectedTabIndex - 1).coerceAtLeast(0)
                            }
                        },
                        onDragCancel = { tabDrag[0] = 0f },
                    )
                },
        ) {
            when (selectedTab) {
                MainTab.LocalMusic -> {
                    LocalMusicTabContent(
                        uiState = uiState,
                        playbackState = playbackState,
                        playerViewModel = playerViewModel,
                        onRequestPermission = { permissionLauncher.launch(audioPermissionString()) },
                        onOpenAppDetails = { openAppDetails(context) },
                        onOpenDetail = onOpenDetail,
                    )
                }
                MainTab.SearchMusic -> {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        placeholder = { Text(text = "搜索歌名 / 歌手 / 专辑") },
                        leadingIcon = {
                            Icon(imageVector = Icons.Filled.Search, contentDescription = null)
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(imageVector = Icons.Filled.Clear, contentDescription = "清空")
                                }
                            }
                        },
                        singleLine = true,
                    )

                    if (debouncedQuery.isBlank()) {
                        // 空查询：未授权 → 授权引导；已授权 → 搜索提示（T25 已移除专辑/歌手/文件夹浏览）
                        if (uiState.status == LibraryStatus.DENIED) {
                            PermissionGuide(
                                onRequest = { permissionLauncher.launch(audioPermissionString()) },
                                onOpenAppDetails = { openAppDetails(context) },
                            )
                        } else {
                            SearchHint()
                        }
                    } else {
                        // T25：合并结果 = 在线（前） + 本地（后），单列表稳定 key 防闪烁
                        val onlineEntries = remember(onlineGroups) {
                            onlineGroups.flatMap { group -> group.songs.map { song -> group to song } }
                        }
                        val hasOnline = onlineEntries.isNotEmpty()
                        val hasLocal = searchResults.isNotEmpty()
                        // T30：汇总在线搜索失败（音源名 → 错误原因），无结果时在列表内明示
                        val onlineErrors = remember(onlineGroups) {
                            onlineGroups.mapNotNull { g -> g.error?.let { g.source.name to it } }
                        }

                        // 12.20V2（清单9）：上滑切歌扩展到「同一搜索词的整条结果序列」——
                        // 顺序 = 在线（前）+ 本地（后），与列表展示一致；在线目标现取流后单首入队播放。
                        val totalCount = onlineEntries.size + searchResults.size
                        // 当前播放曲定位（12.20V2）：优先在线 id 命中；冷启动恢复的队列（QueueSerializer 不存
                        // sourceId/remoteSongId，但保留 remoteUrl）退化为「标题+歌手(+来源名)」匹配在线段；
                        // 本地曲（remoteUrl 为空）按 MediaStore id 命中本地段并偏移在线数量。
                        val currentUnifiedIndex = playbackState.currentTrack?.let { cur ->
                            if (cur.sourceId != null && cur.remoteSongId != null) {
                                onlineEntries.indexOfFirst { (g, s) ->
                                    g.source.id == cur.sourceId && s.songId == cur.remoteSongId
                                }
                            } else if (cur.remoteUrl != null) {
                                onlineEntries.indexOfFirst { (g, s) ->
                                    (cur.sourceLabel == null || cur.sourceLabel == g.source.name) &&
                                        s.title == cur.title && s.artist == cur.artist
                                }
                            } else {
                                val localIdx = searchResults.indexOfFirst { it.id == cur.id }
                                if (localIdx >= 0) onlineEntries.size + localIdx else -1
                            }
                        } ?: -1
                        val playUnifiedAt: (Int) -> Unit = { idx ->
                            if (idx in 0 until totalCount) {
                                if (idx < onlineEntries.size) {
                                    val (g, s) = onlineEntries[idx]
                                    launchPlayOnline(
                                        scope = coroutineScope,
                                        context = context,
                                        group = g,
                                        song = s,
                                        playerViewModel = playerViewModel,
                                        onError = { playbackError = it },
                                    )
                                } else {
                                    playerViewModel.playTracks(searchResults, idx - onlineEntries.size)
                                }
                            }
                        }
                        val onSwipeUp = {
                            DebugLog.info(
                                "SearchSwipe",
                                "onSwipeUp cur=$currentUnifiedIndex total=$totalCount online=${onlineEntries.size} local=${searchResults.size}",
                            )
                            if (currentUnifiedIndex in 0 until totalCount - 1) {
                                playUnifiedAt(currentUnifiedIndex + 1)
                            }
                        }
                        val onSwipeDown = {
                            DebugLog.info(
                                "SearchSwipe",
                                "onSwipeDown cur=$currentUnifiedIndex total=$totalCount",
                            )
                            if (currentUnifiedIndex > 0) {
                                playUnifiedAt(currentUnifiedIndex - 1)
                            }
                        }
                        // 12.20V2（清单9）：边界上滑切歌手势——改用 Final pass 观察指针位移 + LazyListState 边界判断。
                        // 原因：Compose 新版 overscroll 特效会在 NestedScroll.onPostScroll 里消费掉边界剩余量，
                        // 旧 SearchSwipeHandler 的 available.y 恒为 0 → 手势从未触发（仅 T24 局部测试过设计，未实机验到）。
                        // 新写法只观察不消费：拖动方向越过阈值且列表已在对应边界（canScrollForward/Backward=false）→ 切歌一次。
                        val latestSwipeUp = rememberUpdatedState(onSwipeUp)
                        val latestSwipeDown = rememberUpdatedState(onSwipeDown)
                        val searchListState = rememberLazyListState()
                        val searchSwipeThresholdPx = with(LocalDensity.current) { 60.dp.toPx() }

                        LazyColumn(
                            state = searchListState,
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(searchListState) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        var fired = false
                                        while (true) {
                                            val event = awaitPointerEvent(PointerEventPass.Final)
                                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                            if (!change.pressed) break
                                            val dy = change.position.y - down.position.y
                                            if (!fired && dy <= -searchSwipeThresholdPx && !searchListState.canScrollForward) {
                                                fired = true
                                                DebugLog.info(
                                                    "SearchSwipe",
                                                    "手势触发 上滑 dy=$dy threshold=$searchSwipeThresholdPx",
                                                )
                                                latestSwipeUp.value()
                                            } else if (!fired && dy >= searchSwipeThresholdPx && !searchListState.canScrollBackward) {
                                                fired = true
                                                DebugLog.info(
                                                    "SearchSwipe",
                                                    "手势触发 下滑 dy=$dy threshold=$searchSwipeThresholdPx",
                                                )
                                                latestSwipeDown.value()
                                            }
                                        }
                                    }
                                },
                        ) {
                            if (onlineSearching) {
                                item(key = "search-loading") {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 12.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(20.dp))
                                        Spacer(modifier = Modifier.size(8.dp))
                                        Text(
                                            text = "正在搜索在线音乐…",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                            if (hasOnline) {
                                item(key = "search-header-online") {
                                    Text(
                                        text = "在线结果 · ${onlineEntries.size} 首",
                                        style = MaterialTheme.typography.titleSmall,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                    )
                                }
                                items(
                                    items = onlineEntries,
                                    key = { (group, song) -> "online-${group.source.id}-${song.songId}" },
                                ) { (group, song) ->
                                    SourceSongRow(
                                        song = song,
                                        sourceName = group.source.name,
                                        onClick = {
                                            launchPlayOnline(
                                                scope = coroutineScope,
                                                context = context,
                                                group = group,
                                                song = song,
                                                playerViewModel = playerViewModel,
                                                onError = { playbackError = it },
                                            )
                                        },
                                        onAddToQueue = {
                                            // 12.20V1（清单12）：在线结果 + 号 → 取流后追加到播放队列
                                            coroutineScope.launch {
                                                addOnlineSongToQueue(
                                                    context = context,
                                                    group = group,
                                                    song = song,
                                                    playerViewModel = playerViewModel,
                                                )
                                            }
                                        },
                                    )
                                }
                            }
                            if (hasLocal) {
                                item(key = "search-header-local") {
                                    Text(
                                        text = "本地结果 · ${searchResults.size} 首",
                                        style = MaterialTheme.typography.titleSmall,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                    )
                                }
                                itemsIndexed(
                                    searchResults,
                                    key = { _, track -> "local-${track.id}" },
                                ) { index, track ->
                                    TrackRow(
                                        track = track,
                                        playbackState = playbackState,
                                        onClick = { playerViewModel.playTracks(searchResults, index) },
                                        onAddToQueue = { target ->
                                            val already = queue.any { it.id == target.id }
                                            playerViewModel.addToQueue(target)
                                            val message = if (already) {
                                                "已在播放队列中"
                                            } else {
                                                "已加入播放列表：${target.title}"
                                            }
                                            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                                        },
                                    )
                                }
                            }
                            if (!onlineSearching && !hasOnline && onlineErrors.isNotEmpty()) {
                                item(key = "search-online-error") {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                    ) {
                                        Text(
                                            text = "在线搜索失败",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                        onlineErrors.forEach { (sourceName, message) ->
                                            Text(
                                                text = "$sourceName：$message",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Text(
                                            text = "请到「设置 → 调试日志」查看详情，或「设置 → 音源管理」检查音源。",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                            if (!onlineSearching && !hasOnline && !hasLocal && onlineErrors.isEmpty()) {
                                item(key = "search-empty") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 48.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "未找到相关歌曲",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                MainTab.Playlists -> {
                    PlaylistsTabContent(
                        playlists = playlists,
                        onOpenPlaylist = onOpenPlaylist,
                        playerViewModel = playerViewModel,
                    )
                }
            }
        }
    }

    // 播放队列抽屉（T5/T6）：与 MediaController playlist 同源，支持左滑删除与长按拖动排序
    QueueModalSheet(
        visible = showQueueSheet,
        onDismiss = { showQueueSheet = false },
        queue = queue,
        currentId = playbackState.currentTrack?.id,
        onSelect = { index -> playerViewModel.seekToIndex(index) },
        onDelete = { index -> playerViewModel.removeQueueItem(index) },
        onMove = { from, to -> playerViewModel.moveQueueItem(from, to) },
    )

    // T15.1：取链/播放失败 → 持久化错误详情对话框（替代自动消失的 Toast），手动关闭前不消失
    playbackError?.let { error ->
        ErrorDetailDialog(
            error = error,
            onDismiss = { playbackError = null },
        )
    }

    // 12.20V4（清单17 操作逻辑 + P1-2）：彻底失败弹窗提到首页——任意 Tab 下都能看到「重试 / 跳过」。
    // 此前弹窗只在 PlayerScreen 渲染：在本地音乐页「播放全部」连续失败后毫无提示，必须点迷你条进播放页才看见。
    playbackState.fatalError?.let { error ->
        val ctx = LocalContext.current
        val fullText = "错误码：${ErrorCodes.PLAYER_ERROR}（${ErrorCodes.describe(ErrorCodes.PLAYER_ERROR)}）\n" +
            "原因：${error.message}\n连续失败：${error.failedCount} 首"
        AlertDialog(
            onDismissRequest = { /* 零静默失败：必须通过 重试/跳过 关闭 */ },
            title = { Text(text = "播放失败（${ErrorCodes.PLAYER_ERROR}）") },
            text = {
                Column {
                    Text(text = "原因：${error.message}（连续失败 ${error.failedCount} 首，已停止播放）")
                    Spacer(modifier = Modifier.size(8.dp))
                    TextButton(onClick = { copyToClipboard(ctx, fullText) }) {
                        Text(text = "复制详情")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { playerViewModel.retry() }) { Text(text = "重试") }
            },
            dismissButton = {
                TextButton(onClick = { playerViewModel.skipFailed() }) { Text(text = "跳过") }
            },
        )
    }
}

/**
 * T23 纠偏：顶部三栏主导航（TopAppBar + TabRow），替代底部 NavigationBar。
 * - 标题恒为应用名（不随 Tab 变化），右上角保留设置入口；
 * - 三个 Tab 文案走 [MainTab] 的 labelRes（stringResource），无硬编码；
 * - [selectedIndex] / [onTabSelected] 由 MainScreen 顶层状态派生，本组件无自身状态。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainTopBar(
    selectedIndex: Int,
    onTabSelected: (Int) -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column {
        TopAppBar(
            title = { Text(text = stringResource(R.string.app_name)) },
            actions = {
                IconButton(onClick = onOpenSettings) {
                    Icon(imageVector = Icons.Filled.Settings, contentDescription = "设置")
                }
            },
        )
        TabRow(selectedTabIndex = selectedIndex) {
            MainTab.ALL.forEachIndexed { index, tab ->
                Tab(
                    selected = selectedIndex == index,
                    onClick = { onTabSelected(index) },
                    text = { Text(text = stringResource(tab.labelRes)) },
                )
            }
        }
    }
}

/** 本地音乐「歌曲」视图排序键（12.19V3） */
private const val SORT_BY_TITLE = "title"
private const val SORT_BY_ADDED = "added"
private const val SORT_BY_DURATION = "duration"

/** 12.19V3：隐藏 <30 秒短音频（铃声 / 语音条）阈值 */
private const val SHORT_AUDIO_THRESHOLD_MS = 30_000L

/**
 * 「本地音乐」Tab（T29 建立，12.19V3 扩充三件事）：
 * - 视图切换：歌曲（平铺）/ 专辑 / 歌手 / 文件夹（后三者进 [DetailListScreen]，复用 M1 的 DETAIL 路由）；
 * - 歌曲视图：排序（标题 / 添加时间新→旧 / 时长短→长）+ 过滤（隐藏 <30 秒）；
 * - 播放全部 / 点单曲入队均以「当前显示列表」为准（index 对齐，避免排序/过滤后错位）。
 * 分组数据直接用 uiState 的结果（与 DetailListScreen 取组口径一致）；隐藏 <30 秒只作用于歌曲平铺列表。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LocalMusicTabContent(
    uiState: LibraryUiState,
    playbackState: PlaybackUiState,
    playerViewModel: PlayerViewModel,
    onRequestPermission: () -> Unit,
    onOpenAppDetails: () -> Unit,
    onOpenDetail: (String, String) -> Unit,
) {
    val context = LocalContext.current
    when (uiState.status) {
        LibraryStatus.DENIED -> PermissionGuide(
            onRequest = onRequestPermission,
            onOpenAppDetails = onOpenAppDetails,
        )
        LibraryStatus.LOADING -> Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator()
        }
        LibraryStatus.EMPTY -> Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "没有扫描到本地音频文件",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LibraryStatus.READY -> {
            var viewKey by rememberSaveable { mutableStateOf("song") }
            var sortKey by rememberSaveable { mutableStateOf(SORT_BY_TITLE) }
            var hideShort by rememberSaveable { mutableStateOf(false) }
            var sortMenuOpen by remember { mutableStateOf(false) }

            val displayTracks = remember(uiState.tracks, sortKey, hideShort) {
                val base = if (hideShort) {
                    uiState.tracks.filter { it.durationMs >= SHORT_AUDIO_THRESHOLD_MS }
                } else {
                    uiState.tracks
                }
                when (sortKey) {
                    SORT_BY_ADDED -> base.sortedByDescending { it.dateModifiedSec }
                    SORT_BY_DURATION -> base.sortedBy { it.durationMs }
                    else -> base.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
                }
            }
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = {
                            if (displayTracks.isNotEmpty()) playerViewModel.playTracks(displayTracks, 0)
                        },
                        enabled = displayTracks.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(imageVector = Icons.Filled.PlayArrow, contentDescription = null)
                        Spacer(modifier = Modifier.size(4.dp))
                        Text(text = "播放全部")
                    }
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        text = "${displayTracks.size} 首",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // 视图切换：歌曲 / 专辑 / 歌手 / 文件夹
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    listOf("song" to "歌曲", "album" to "专辑", "artist" to "歌手", "folder" to "文件夹")
                        .forEach { (key, label) ->
                            FilterChip(
                                selected = viewKey == key,
                                onClick = { viewKey = key },
                                label = { Text(text = label) },
                            )
                        }
                }
                if (viewKey == "song") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box {
                            val sortLabel = when (sortKey) {
                                SORT_BY_ADDED -> "添加时间"
                                SORT_BY_DURATION -> "时长"
                                else -> "标题"
                            }
                            FilterChip(
                                selected = false,
                                onClick = { sortMenuOpen = true },
                                label = { Text(text = "排序：$sortLabel") },
                            )
                            DropdownMenu(
                                expanded = sortMenuOpen,
                                onDismissRequest = { sortMenuOpen = false },
                            ) {
                                listOf(
                                    SORT_BY_TITLE to "标题",
                                    SORT_BY_ADDED to "添加时间（新→旧）",
                                    SORT_BY_DURATION to "时长（短→长）",
                                ).forEach { (key, label) ->
                                    DropdownMenuItem(
                                        text = { Text(text = if (sortKey == key) "✓ $label" else label) },
                                        onClick = {
                                            sortKey = key
                                            sortMenuOpen = false
                                        },
                                    )
                                }
                            }
                        }
                        FilterChip(
                            selected = hideShort,
                            onClick = { hideShort = !hideShort },
                            label = { Text(text = "隐藏 <30 秒") },
                        )
                    }
                }
                when (viewKey) {
                    "album" -> GroupList(
                        items = uiState.albums.map {
                            Triple(
                                it.name,
                                listOf(it.artist, "${it.trackCount} 首").filter { s -> s.isNotBlank() }
                                    .joinToString(" · "),
                                "album" to it.albumId.toString(),
                            )
                        },
                        emptyText = "没有专辑分组",
                        onOpenDetail = onOpenDetail,
                    )
                    "artist" -> GroupList(
                        items = uiState.artists.map {
                            Triple(it.name, "${it.trackCount} 首", "artist" to it.artistId.toString())
                        },
                        emptyText = "没有歌手分组",
                        onOpenDetail = onOpenDetail,
                    )
                    "folder" -> GroupList(
                        items = uiState.folders.map {
                            Triple(it.displayName, "${it.trackCount} 首 · ${it.dirPath}", "folder" to it.dirPath)
                        },
                        emptyText = "没有文件夹分组",
                        onOpenDetail = onOpenDetail,
                    )
                    else -> if (displayTracks.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (hideShort) "已隐藏全部 <30 秒音频" else "没有扫描到本地音频文件",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            itemsIndexed(displayTracks, key = { _, track -> track.id }) { index, track ->
                                TrackRow(
                                    track = track,
                                    playbackState = playbackState,
                                    onClick = { playerViewModel.playTracks(displayTracks, index) },
                                    onAddToQueue = { target ->
                                        playerViewModel.addToQueue(target)
                                        Toast.makeText(
                                            context,
                                            "已加入播放列表：${target.title}",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 12.19V3：专辑 / 歌手 / 文件夹分组行（点击进 DETAIL 路由：type + key） */
@Composable
private fun GroupList(
    items: List<Triple<String, String, Pair<String, String>>>,
    emptyText: String,
    onOpenDetail: (String, String) -> Unit,
) {
    if (items.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = emptyText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(
            count = items.size,
            key = { index -> "${items[index].third.first}-${items[index].third.second}-$index" },
        ) { index ->
            val (title, subtitle, typeKey) = items[index]
            ListItem(
                headlineContent = { Text(text = title) },
                supportingContent = { Text(text = subtitle, maxLines = 1) },
                modifier = Modifier.clickable { onOpenDetail(typeKey.first, typeKey.second) },
            )
        }
    }
}

/** T23「歌单」Tab：歌单列表（系统收藏置顶 + 用户歌单）+ 新建歌单入口 */
@Composable
private fun PlaylistsTabContent(
    playlists: List<Playlist>,
    onOpenPlaylist: (String) -> Unit,
    playerViewModel: PlayerViewModel,
) {
    val context = LocalContext.current
    var showCreateDialog by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                onClick = { showCreateDialog = true },
                modifier = Modifier.weight(1f),
            ) {
                Icon(imageVector = Icons.Filled.Add, contentDescription = null)
                Spacer(modifier = Modifier.size(4.dp))
                Text(text = "新建歌单")
            }
        }
        if (playlists.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "暂无歌单",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(playlists, key = { it.id }) { playlist ->
                    ListItem(
                        headlineContent = { Text(text = playlist.name) },
                        supportingContent = {
                            Text(
                                text = if (playlist.isSystem) {
                                    "${playlist.tracks.size} 首 · 系统歌单"
                                } else {
                                    "${playlist.tracks.size} 首"
                                },
                            )
                        },
                        leadingContent = {
                            Icon(
                                imageVector = if (playlist.isSystem) {
                                    Icons.Filled.Favorite
                                } else {
                                    Icons.AutoMirrored.Filled.QueueMusic
                                },
                                contentDescription = null,
                                tint = if (playlist.isSystem) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        },
                        trailingContent = {
                            // 12.20V1（清单6）：歌单行「一键播放此歌单」——跳过失效本地曲；空/全失效则提示
                            IconButton(
                                onClick = {
                                    val valid = playlist.tracks.filter {
                                        !FavoritesRepository.isTrackInvalid(it)
                                    }
                                    if (valid.isEmpty()) {
                                        Toast.makeText(
                                            context,
                                            if (playlist.tracks.isEmpty()) "歌单暂无歌曲" else "歌单中的歌曲均已失效",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    } else {
                                        playerViewModel.playTracks(valid, 0)
                                    }
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = "播放此歌单",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        },
                        modifier = Modifier.clickable { onOpenPlaylist(playlist.id) },
                    )
                }
            }
        }
    }

    if (showCreateDialog) {
        CreatePlaylistDialog(
            onCreate = { FavoritesRepository.createPlaylist(it) },
            onCreated = { showCreateDialog = false },
            onDismiss = { showCreateDialog = false },
        )
    }
}

/** T10：在线结果点击 → resolve 播放地址（失败持久化提示）→ 构建在线 Track 单首入队播放 */
private fun launchPlayOnline(
    scope: CoroutineScope,
    context: android.content.Context,
    group: SourceSearchGroup,
    song: SourceSong,
    playerViewModel: PlayerViewModel,
    onError: (PluginError) -> Unit,
) {
    scope.launch {
        try {
            val resolved = SourceRegistry.resolvePlayUrl(context, group.source.id, song)
            // T14.1：登记取流请求头，播放器取流时按 uri 注入（防盗链 Referer/Cookie）
            StreamHeadersRegistry.put(resolved.url, resolved.headers)
            android.util.Log.d(
                "launchPlayOnline",
                "[播放器收到] url=${resolved.url} headers=${resolved.headers}",
            )
            val track = Track(
                id = SourceRegistry.nextOnlineId(),   // 负数 id，与 MediaStore 永不冲突
                title = song.title,
                artist = song.artist,
                artistId = -1L,
                album = song.album ?: "在线音乐",
                albumId = -1L,
                durationMs = 0L,
                path = resolved.url,                   // 在线曲 path 存流地址（无本地路径用途）
                sizeBytes = 0L,
                bitrateKbps = null,
                year = null,
                trackNo = null,
                dateModifiedSec = 0L,
                remoteUrl = resolved.url,
                sourceLabel = group.source.name,
                qualityLabel = resolved.qualityLabel ?: song.qualityLabel,
                coverUrl = song.coverUrl,
                remoteHeaders = resolved.headers,
                sourceId = group.source.id,       // T18 断链重取：定位音源
                remoteSongId = song.songId,       // T18 断链重取：音源原始 id（bvid/aid）
            )
            playerViewModel.playTracks(listOf(track), 0)
            DebugLog.info("launchPlayOnline", "播放已发起：${song.title}（源=${group.source.name}）url=${resolved.url}")
            Toast.makeText(context, "开始播放：${song.title}", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            val err = PluginError.from(e)
            DebugLog.error(
                "launchPlayOnline",
                err.code,
                "获取播放地址失败：${err.message}" + (err.jsStack?.let { "\n$it" } ?: ""),
            )
            android.util.Log.e("launchPlayOnline", "获取播放地址失败", e)
            onError(err)
        }
    }
}

/** 在线搜索结果行（T10）：封面 / 歌名 / 歌手专辑 / 来源音源名 / 音质标签 */
@Composable
private fun SourceSongRow(
    song: SourceSong,
    sourceName: String,
    onClick: () -> Unit,
    onAddToQueue: () -> Unit = {},
) {
    ListItem(
        leadingContent = {
            AsyncImage(
                model = song.coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                placeholder = painterResource(R.drawable.ic_music_placeholder),
                error = painterResource(R.drawable.ic_music_placeholder),
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(6.dp)),
            )
        },
        headlineContent = { Text(text = song.title) },
        supportingContent = {
            Text(text = "${song.artist} · ${song.album ?: "在线音乐"}")
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = sourceName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    song.qualityLabel?.let { quality ->
                        Text(
                            text = quality,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                // 12.20V1（清单12）：每行 + 号 → 加入播放列表（播放队列）
                IconButton(onClick = onAddToQueue) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = "加入播放列表",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** 12.20V1（清单12）：在线搜索结果 + 号 → 取流 → 构建在线 Track 追加到播放队列（不打断当前播放） */
private suspend fun addOnlineSongToQueue(
    context: android.content.Context,
    group: SourceSearchGroup,
    song: SourceSong,
    playerViewModel: PlayerViewModel,
) {
    val already = playerViewModel.queue.value.any {
        it.sourceId == group.source.id && it.remoteSongId == song.songId
    }
    if (already) {
        Toast.makeText(context, "已在播放队列中", Toast.LENGTH_SHORT).show()
        return
    }
    try {
        val resolved = SourceRegistry.resolvePlayUrl(context, group.source.id, song)
        StreamHeadersRegistry.put(resolved.url, resolved.headers)
        val track = Track(
            id = SourceRegistry.nextOnlineId(),
            title = song.title,
            artist = song.artist,
            artistId = -1L,
            album = song.album ?: "在线音乐",
            albumId = -1L,
            durationMs = 0L,
            path = resolved.url,
            sizeBytes = 0L,
            bitrateKbps = null,
            year = null,
            trackNo = null,
            dateModifiedSec = 0L,
            remoteUrl = resolved.url,
            sourceLabel = group.source.name,
            qualityLabel = resolved.qualityLabel ?: song.qualityLabel,
            coverUrl = song.coverUrl,
            remoteHeaders = resolved.headers,
            sourceId = group.source.id,
            remoteSongId = song.songId,
        )
        playerViewModel.addToQueue(track)
        Toast.makeText(context, "已加入播放列表：${song.title}", Toast.LENGTH_SHORT).show()
    } catch (e: Exception) {
        DebugLog.warn("addOnlineSongToQueue", "加入队列取流失败：${e.message?.take(80)}")
        Toast.makeText(context, "加入队列失败：${e.message?.take(40) ?: "取流失败"}", Toast.LENGTH_SHORT).show()
    }
}

/** 权限引导卡（DENIED）：申请按钮 + 系统设置出口，文案明示纯离线 */
@Composable
private fun PermissionGuide(
    onRequest: () -> Unit,
    onOpenAppDetails: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(text = "无法访问音频文件", style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.size(12.dp))
        Text(
            text = "扫描本地音乐需要读取音频文件权限。" +
                "所有数据仅在设备本地处理；仅在你主动搜索 / 点播在线音乐时联网，无账号、无云端。",
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.size(24.dp))
        Button(onClick = onRequest) { Text(text = "授予权限") }
        Spacer(modifier = Modifier.size(8.dp))
        OutlinedButton(onClick = onOpenAppDetails) { Text(text = "前往系统设置") }
    }
}

/** T25：搜索音乐 Tab 空查询提示（已移除专辑/歌手/文件夹浏览，本地音乐仅通过搜索触达） */
@Composable
private fun SearchHint() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.size(96.dp),
        )
        Spacer(modifier = Modifier.size(16.dp))
        Text(text = "搜索本地与在线音乐", style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.size(8.dp))
        Text(
            text = "输入歌名、歌手或专辑，在线结果优先展示",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
