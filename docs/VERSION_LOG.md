# LocalMusicPlayer · 版本记录（VERSION_LOG）

> 维护规则（2026-12-19 Hugo 定）：**每次改代码都要在这里实时追加一条**，不攒。
> 文件名与路径用英文（工程约定），内容中文。

## 一、版本号规则

- 格式：`M.DD Vn`（月.日 + 当天第 n 次改版）。例：12 月 19 日第 1 次改版 = **12.19V1**，第 2 次 = **12.19V2**，以此类推；跨天从 V1 重新计。
- 版本号写进两处：`app/build.gradle.kts` 的 `versionName`（`versionCode` 每次 +1）；本文件「版本流水」。
- 每次改版的固定动作：改代码 → 构建 → `adb install -r` 覆盖安装（保留数据）→ 复测 → 更新本文件 → 给 Hugo 报：APK 路径 / 时间 / 字节数 + 改动说明 + 复测结果。

## 二、构建 / 安装 / 测试环境

| 项 | 值 |
|---|---|
| 工程 | `E:\LocalMusicPlayer` |
| 构建 | `cd /e/LocalMusicPlayer && cmd //c "gradlew.bat :app:assembleDebug :app:testDebugUnitTest --console=plain"` |
| APK 输出 | `E:\LocalMusicPlayer\app\build\outputs\apk\debug\app-debug.apk` |
| 模拟器 | 桌面快捷方式「模拟安卓设备（测试1）」→ MuMu，Android 15 / 22041211A |
| adb | `C:\Android\Sdk\platform-tools\adb.exe -s 127.0.0.1:16416`（7555 / 5557 / emulator-5556 同一台设备） |
| 测试曲 | `/sdcard/Music/` 下 3 首：bgm_ch1_classroom_daily.mp3、bgm_ch1_corridor.mp3、bgm_ch1_recall.mp3（入库用 `content call --uri content://media --method scan_file --arg /sdcard/Music/<file>`） |
| 注意 | Git Bash 调 adb 先 `export MSYS_NO_PATHCONV=1`，本地路径写 `E:/...`；**不要**在模拟器里开 airplane-mode 断网（MuMu 会退出掉 adb，2026-12-19 实测） |

## 三、版本流水（新的在最上面）

### 12.20V4 — 2026-12-20 15:20（versionCode 10）· 清单 17（操作逻辑）+ 过时文案

- **APK**：`app-debug.apk` **29,989,025 字节**（15:20:10 构建，安装 15:20:25 `Success`）；单测 26/26 PASS
- **改了什么**
  | 文件 | 改动 | 原因 |
  |---|---|---|
  | `ui/main/MainScreen.kt` | 新增致命失败 `AlertDialog`（标题「播放失败（AT-0-6）」+ 原因/连续失败数 + 复制详情 + 重试/跳过）挂在首页任意 Tab；`PermissionGuide` 文案「本应用不联网、无账号」→「所有数据仅在设备本地处理；仅在你主动搜索 / 点播在线音乐时联网，无账号、无云端。」 | 清单 17 操作逻辑 + P1-2（原弹窗只在 PlayerScreen 渲染，本地音乐页「播放全部」连续失败后无任何提示）；文案与在线功能一致 |
  | `app/build.gradle.kts` | `versionCode` 9→10，`versionName` → `12.20V4` | 版本号规则 |
- **复测（模拟器）**：`dumpsys package` → versionName=12.20V4 / versionCode=10；本地音乐 Tab 删除 3 首 mp3（不扫描）后点「播放全部」→ **首页直接弹「播放失败（AT-0-6）· 连续失败 2 首…」**（`acc/89_v4_main_fatal.png`）→ 点「跳过」→ 弹窗消失（uiautomator 计数 0）；随后 3 首 mp3 推回并 `scan_file` 恢复（MediaStore 3 条）。结论：PASS
- **遗留**：见下方「四、已知问题」；清单总表见 `docs/CHECKLIST_20261220.md`

### 12.20V3 — 2026-12-20 15:17（versionCode 9）· 清单 11 / 13 / 14

- **APK**：`app-debug.apk` **29,989,662 字节**（15:17:29 构建，安装 15:17:32 `Success`）；单测 26/26 PASS
- **改了什么**
  | 文件 | 改动 | 原因 |
  |---|---|---|
  | `data/local/AppPreferences.kt` | 新增 `backgroundPlayKey` + `backgroundPlayFlow`（默认 true）+ `saveBackgroundPlay` | 清单 11 后台播放开关 |
  | `ui/settings/SettingsScreen.kt` | ① 新增「播放」分组：**后台播放 Switch** + 电池优化白名单条目（文案随状态变化：未加入/已加入）；② `ignoringBattery` / `allFilesGranted` 改 `mutableStateOf` + `ON_RESUME` 重查；③ 自定义均衡器首次打开先 `beginCustomEdit` 初始化；④ 新增 `openBatteryWhitelistSettings()`（NEW_TASK + 请求弹窗 → 回退白名单列表页 → 再失败 Toast 手动路径）；⑤ 新增 `Toast` 等导入 | 清单 11 / 13 / 14 |
  | `AndroidManifest.xml` | 新增 `<uses-permission android:name="android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" />` | 清单 13 根因：缺此声明时系统忽略 `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` → 点按钮没反应 |
  | `ui/navigation/AppNavHost.kt` | 收集 `backgroundPlayFlow`；`ON_STOP` 且开关关闭时若在播放则 `togglePlayPause()` 暂停 | 清单 11 开关行为 |
  | `data/audio/EqualizerManager.kt` | `setCustomBand` 槽位为空时自动初始化（原 `?: return` 导致自定义 1/2 首次拖滑块无反应）；`attach` 初始化失败打 `DebugLog.warn("EqualizerManager", …)`（原静默 return 无法定位） | 清单 14 |
  | `app/build.gradle.kts` | `versionCode` 8→9，`versionName` → `12.20V3` | 版本号规则 |
- **复测（模拟器）**
  - `dumpsys package` → versionName=12.20V3 / versionCode=9 ✅
  - **清单 13 PASS**：设置页点「电池优化白名单」→ 系统弹出 `RequestIgnoreBatteryOptimizations`「要允许应用一直在后台运行吗？」（拒绝/允许）→ 点「允许」→ 返回设置页文案自动刷新为「已加入白名单：系统更少限制后台播放（点击可进系统设置调整）」
  - **清单 11 PASS**：后台播放开关默认 `checked=true`；关掉后播本地曲（PLAYING 4.3s）→ 按 Home → `PAUSED(2)`（position 7.3s 停住）；重新开启后播本地曲 → Home → 仍 `PLAYING(3)`（4.2s→7.2s 继续走）
  - **清单 14 部分**：MuMu 模拟器中 `Equalizer` 效果器可用频段为 0 → 打开「自定义1 编辑」仍显示「均衡器尚未就绪：先播放一首音乐再进入编辑」（无异常日志），滑块无法在本机验证；代码修复（槽位初始化 + 失败日志）待真机复核
- **遗留**：后台播放开关只在 Activity ON_STOP 时暂停（切后台/锁屏/回桌面）；未做常驻通知控制改造

### 12.20V2 — 2026-12-20 15:10（versionCode 8）· 清单 15 / 9

- **APK**：`app-debug.apk` **30,125,898 字节**（15:10:23 构建；最终安装为 15:10 后 `Success`）；单测 26/26 PASS
- **改了什么**
  | 文件 | 改动 | 原因 |
  |---|---|---|
  | `ui/main/MainScreen.kt` | ① 内容 Column 加 `pointerInput(selectedTabIndex)` + `detectHorizontalDragGestures`：横向累计位移过 72dp 阈值 → 左滑下一 Tab / 右滑上一 Tab（`tabDrag` 用 FloatArray 持有避免重组）；② 搜索上滑切歌扩到「在线 + 本地」合并序列（`onlineEntries + searchResults`，当前曲定位：在线按 `sourceId+remoteSongId` → 冷启动恢复队列退化为「标题+歌手(+来源名)」→ 本地按 id 偏移）；③ **替换旧 `SearchSwipeHandler`**：改用 `pointerInput` + `PointerEventPass.Final` 观察指针位移 + `LazyListState.canScrollForward/Backward` 边界判断（不消费事件；`SearchSwipe` DebugLog 留痕）；④ `onAddToQueue` 系列随 V1 保留 | 清单 15 左右滑切 Tab；清单 9 上滑切下一曲。**根因发现**：T24 的 `SearchSwipeHandler` 依赖 `NestedScrollConnection.onPostScroll` 的 `available.y`，Compose 新版 overscroll 特效会在边界先消费剩余量 → `available` 恒为 0，旧手势实际从未触发过 |
  | `app/build.gradle.kts` | `versionCode` 7→8，`versionName` → `12.20V2` | 版本号规则 |
- **复测（模拟器）**
  - `dumpsys package` → versionName=12.20V2 / versionCode=8 ✅
  - **清单 15 PASS**：首页 `搜索` → 左滑 → `歌单` → 左滑 → `本地音乐` → 右滑 → `歌单`（节点文本逐步核对）
  - **清单 9 PASS（在线）**：搜 `love` → 点第 1 条在线曲（Endless Love…PDFworld）→ 滚到列表底 → 上滑一次：DebugLog `手势触发 上滑 dy=-165.6 threshold=120` → `onSwipeUp cur=5 total=48 online=48 local=0` → 播放切到 `【中英】百听不厌的R&B经典-《Love》-Keyshia Cole`（`播放已发起` + 媒体会话 metadata 变为 gelato11/BV1jmYPzkE2N）
  - 调试过程：首次测试 `cur=-1` 因冷启动恢复队列（QueueSerializer 不存 sourceId/remoteSongId）→ 已补「标题+歌手+来源名」兜底定位
- **遗留**：在线结果上滑每次会重新取流（单曲进队），未做结果级缓存

### 12.20V1 — 2026-12-20 14:58（versionCode 7）· 清单 6 / 12

- **APK**：`app-debug.apk` **29,972,597 字节**（14:58:05 构建，安装 14:58:37 `Success`）；单测 26/26 PASS
- **改了什么**
  | 文件 | 改动 | 原因 |
  |---|---|---|
  | `ui/main/MainScreen.kt` | ① `PlaylistsTabContent` 接收 `playerViewModel`，歌单行 `trailingContent` 加播放图标按钮（`contentDescription="播放此歌单"`）：过滤 `FavoritesRepository.isTrackInvalid`，空→Toast「歌单暂无歌曲」，全失效→「歌单中的歌曲均已失效」，否则 `playTracks(valid, 0)`；② `SourceSongRow` 增加 `onAddToQueue`：右侧「来源/码率列 + 加入播放列表 + 号」；新增 `suspend fun addOnlineSongToQueue(...)`（去重判 `sourceId+remoteSongId` → 取流 → 构建在线 Track → `addToQueue`，不打断当前播放；失败 Toast/DebugLog） | 清单 6 歌单一行一键播放；清单 12 搜索结果每行 + 号加入播放列表 |
  | `app/build.gradle.kts` | `versionCode` 6→7，`versionName` → `12.20V1` | 版本号规则 |
- **复测（模拟器）**
  - `dumpsys package` → versionName=12.20V1 / versionCode=7 ✅
  - **清单 6 PASS**：歌单 Tab 三行均出现播放图标 `[796,*]`；点 TestA（0 首）→ Toast「歌单暂无歌曲」；点「我的收藏」（1 首在线曲）→ `playTracks 请求：共 1 首`（该曲存的是旧签名 URL，点播后 403，属老问题非按钮问题）
  - **清单 12 PASS**：搜 `love` → 在线结果每行出现 + 号（可见 6 行 6 个）；点第 1 行 + 号 → 打开播放队列显示「播放队列 · 2 首」：原当前曲 + 新追加 `PDFworld`（首行 `Endless Love…`）
- **遗留**：在线结果 + 号取流依赖网络，弱网时会 Toast 失败；无「添加到歌单」快捷入口（+ 号语义=加入播放队列，与本地行一致）

### 12.19V5 — 2026-12-19 22:19（versionCode 6）· 功能项 6（手动音质 / 换源）

- **先核查（改代码前，Hugo 问「6 到底能不能切音质、是不是只能 B 站」）**
  - **改前不能手动切音质**：`resolvePlayUrl` 固定 `QUALITY_CHAIN=[super, standard, low]` 依次试、取第一个非空；bilibili 插件 `super=audios[len-1]`（最高轨）→ 永远最高档（实测 192kbps），没有入口选 low/high/standard；猫耳FM 无 super → 自动降到 standard。
  - **改前只有 bilibili 一个源**（`source_store` 仅 bilibili）→「只能 B 站搜」属实。
  - **其他音源实测**：`导入 MusicFree 订阅源`（官方 gitee plugins.json）返回 12 个插件：Audiomack / 歌词网 / 歌词千寻 / Navidrome / suno / udio / 猫耳FM / 快手 / 音悦台 / Youtube / bilibili / WebDAV —— **没有**网易云/QQ/酷狗/酷我（官方源已不含）。导入 **猫耳FM v0.1.4**、**快手 v0.0.2** 成功（QuickJS 加载成功，hasSearch/hasMediaSource=true）。搜 `love`：猫耳FM 29 条 + 快手 0 条 + bilibili 19 条 → 在线结果 **48 首**合并展示；点猫耳FM「LOVE」→ PLAYING（自动链 super 空 → standard 命中）。**结论：多源可用，不是只能 B 站。**
- **APK**：`app-debug.apk` **29,956,213 字节**（22:19:00 构建，22:19:06 安装 `Success`）；单测 26/26 PASS
- **改了什么**
  | 文件 | 改动 | 原因 |
  |---|---|---|
  | `data/source/MusicSource.kt` | `resolvePlayUrl(song, quality: String? = null)` | 手动音质通道 |
  | `data/source/js/MusicFreePluginSource.kt` | 按 `quality` 把指定档位置顶再拼默认链兜底（`listOf(q) + QUALITY_CHAIN.filter{it!=q}`）；循环变量改 `tier`；新增日志「手动音质请求 指定=… 尝试链=[…]」 | 手动音质 |
  | `data/source/JsonConfigSource.kt`、`data/source/SourceRegistry.kt` | 签名跟随 / `resolvePlayUrl(context, sourceId, song, quality = null)` 透传 | 接口一致 |
  | `PlayerRepository.kt` / `PlayerRepositoryImpl.kt` | 新增 `replaceCurrentMedia(updated)`：`replaceMediaItem(同下标)` + `seekTo(原进度)` + `prepare/play`；更新 `queueById`；清 `consecutiveErrors/resolveRetries/fatalError` | 换流后原位替换、进度保持 |
  | `viewmodel/PlayerViewModel.kt` | 新增 `mediaSwitching` / `switchMessage` / `clearSwitchMessage()`；`switchQuality(q)`（在线曲才可；resolve → `StreamHeadersRegistry.put` → `replaceCurrentMedia` → Toast「请求 x → 命中 y」）；`switchSource(targetId)`（`searchAll(title + " " + artist)` → **归一化标题完全一致**才换 → resolve → 重建 Track 原位替换；失败如实 Toast）；`Track.toSourceSong` | 功能 6 |
  | `ui/player/PlayerScreen.kt` | 在线曲操作行新增「音质 `<label>`」按钮（本地曲不显示）；新增 `QualitySourceDialog`：「音质（当前音源）」5 档（自动/super/high/standard/low）+「换源（其它已启用音源）」列表 + 切换中提示 | 功能 6 UI |
  | `app/build.gradle.kts` | `versionCode` 5→6，`versionName` → `12.19V5` | 版本号规则 |
- **复测（模拟器）**
  - `dumpsys package`：versionName=12.19V5 / versionCode=6 / lastUpdateTime=22:19:06 ✅
  - **手动音质 PASS**：bilibili『【Hi-Res无损】再听潮汐，心起涟漪』PLAYING 中开弹窗（当前：bilibili · 192kbps）→ 点 `low · 最低（省流）` → 日志「手动音质请求 指定=low 尝试链=[low, super, standard]」→「命中 quality=low 码率=64kbps」→ 保持 PLAYING（position 49.3s 连续，进度未丢）→ 按钮变「音质 64kbps」；再选 `super` →「命中 quality=super 码率=192kbps」→ 按钮「音质 192kbps」（`acc/61_v5_quality_dialog.png`、`acc/63_v5_dialog2.png`、`acc/64_v5_after_low2.png`、`acc/65_v5_after_super.png`）
  - **换源（弹窗 / 失败反馈）PASS**：弹窗换源列表正确排除当前源（当前 bilibili → 列 猫耳FM / 快手；当前 猫耳FM → 列 bilibili / 快手）；点猫耳FM 后按钮显示「切换中…」，因关键词 `L O V E 摇币猫` 猫耳FM 0 条 → Toast「换源失败：猫耳FM 未找到同名曲（搜到 0 条）」；Keyshia Cole 那首猫耳FM 4 条无同名 → Toast「换源失败：猫耳FM 未找到同名曲（搜到 4 条）」（`acc/70_v5_switch2_toast.png`）
  - **换源成功路径未实测到**：现有 3 个源曲库标题交叉后本机没碰到归一化同名样本（bilibili 20 条无 `norm==love`；猫耳FM 对 `L O V E 摇币猫` 返回 0 条）。成功分支与音质切换共用 `replaceCurrentMedia`（已实测），但 `switchSource` 命中→取流→替换整链路仍标「待同名样本复验」
  - **观察（非 V5 引入）**：测试中多首 bilibili 在线曲在本机网络下 2004 `BAD_HTTP_STATUS` / 2001 网络失败并触发 T18 反复重取（同一曲 3–4 次），仅部分曲可稳定播放；疑 CDN 可达性/版权限制
  - **设备数据变化**：模拟器应用内已导入「猫耳FM」「快手」两个音源（来自官方订阅源，设置→音源管理可见）
- **遗留**：见「四、已知问题」新增 P2-3 / P2-4

### 12.19V4 — 2026-12-19 22:12（versionCode 5）· 功能项 8（倍速）

- **APK**：`app-debug.apk` **29,939,829 字节**（22:12:32 构建，22:12:47 安装 `Success`；与 V3 同字节数为 zip 对齐巧合，`dumpsys` 实测 versionName=12.19V4）；单测 26/26 PASS
- **改了什么**
  | 文件 | 改动 | 原因 |
  |---|---|---|
  | `PlayerRepository.kt` / `PlayerRepositoryImpl.kt` | 新增 `setPlaybackSpeed(speed: Float)` → `controller.setPlaybackParameters(PlaybackParameters(speed.coerceIn(0.5f, 2.0f)))` | 功能 8；PlaybackParameters 跨曲目保持 |
  | `viewmodel/PlayerViewModel.kt` | `SPEED_PRESETS=[0.5,0.75,1.0,1.25,1.5,2.0]`；`playbackSpeed` StateFlow；`cyclePlaybackSpeed()`（1.0→1.25→1.5→2.0→0.5→0.75→1.0） | 功能 8 |
  | `ui/player/PlayerScreen.kt` | 收藏行中部加「倍速 1.0x」TextButton（非 1.0x 时主色高亮）；`formatSpeedLabel()` | 功能 8 UI |
  | `app/build.gradle.kts` | `versionCode` 4→5，`versionName` → `12.19V4` | 版本号规则 |
- **复测（模拟器）**：播放页显示「倍速 1.0x」；PLAYING 中连点：`dumpsys media_session` 实测 `speed=1.0 → 1.25 → 1.5`（位置同步推进）；曲终后继续点标签依次 2.0x → 0.5x → 0.75x → 1.0x 循环，回 1.0x 灰字（`acc/57_v4_player.png`、`acc/58_v4_speed.png`）；无崩溃日志。结论：**PASS**

### 12.19V3 — 2026-12-19 22:06（versionCode 4）· 功能项 1+2+3

- **APK**：`app-debug.apk` **29,939,829 字节**（22:06:08 构建，22:06:32 安装 `Success`）
- **单测**：26/26 PASS
- **改了什么**
  | 文件 | 改动 | 原因 |
  |---|---|---|
  | `ui/main/MainScreen.kt` | 新增入参 `onOpenDetail: (String, String) -> Unit`；`LocalMusicTabContent` 重写：视图 FilterChip「歌曲 / 专辑 / 歌手 / 文件夹」+ 歌曲视图「排序」下拉（标题 / 添加时间新→旧 / 时长短→长）+「隐藏 <30 秒」FilterChip；`播放全部` 与单曲点击改用 `displayTracks`（排序/过滤后的当前显示列表，index 对齐）；新增 `GroupList` 分组行组件 | 功能项 **1** 恢复本地浏览 + **2** 排序与过滤 |
  | `ui/navigation/AppNavHost.kt` | `MainScreen(...)` 补 `onOpenDetail = { type, key -> navController.navigate(Routes.detail(type, key)) }` | 1 的路由接线（复用既有 `DetailListScreen` 与 DETAIL 路由，无新页面） |
  | `ui/components/TrackRow.kt` | `supportingContent` 改为 Row：歌手 + 音质角标；新增 `internal fun audioQualityBadge(track)`：在线曲取 `qualityLabel`；本地曲按扩展名标 FLAC/WAV/APE/ALAC/AIFF 并拼码率，普通格式只显 `NNNkbps`，都没有返回 null | 功能项 **3** 无损 / 码率角标 |
  | `app/build.gradle.kts` | `versionCode` 3→4，`versionName` → `12.19V3` | 版本号规则 |
- **复测（模拟器）**
  - `dumpsys package`：versionName=12.19V3 / versionCode=4 / lastUpdateTime=22:06:32 ✅
  - 本地音乐 Tab：视图 chips 齐（歌曲/专辑/歌手/文件夹）、`排序：标题`、`隐藏 <30 秒`；三首角标实测 `192kbps` / `256kbps` / `192kbps` ✅（`acc/51_v3_local2.png`）
  - 歌手视图：未知歌手 1 首 / こおろぎ 1 首 / しゃろう 1 首；点「こおろぎ」进 DetailListScreen，曲目行含 `192kbps` 角标 ✅（`acc/52_v3_artist.png`、`acc/53_v3_detail_artist.png`）
  - 专辑视图：`未知专辑 / こおろぎ · 3 首`（三首均无 album 标签 → 归「未知专辑」符合 Grouper 规则）✅（`acc/55_v3_album.png`）
  - 排序菜单：`✓ 标题` / `添加时间（新→旧）` / `时长（短→长）`；选时长后标签变 `排序：时长`，选添加时间后变 `排序：添加时间` ✅（`acc/56_v3_sortmenu.png`；3 首样本在三种排序下顺序恰好相同，未观察到顺序变化）
  - **未实测**：① 无 FLAC/APE 样本 → 无损扩展名角标路径仅代码核对；② 3 首均 >30 秒 → 「隐藏 <30 秒」实际过滤效果未做样本实测（UI 开关正常、列表不变符合预期）
  - 结论：**PASS（核心路径）**

### 12.19V2 — 2026-12-19 21:12（versionCode 3）

- **APK**：`app-debug.apk` **29,923,445 字节**（与 V1 同字节数属 zip 对齐巧合，内容不同：安装后 `dumpsys` 实测 versionName=12.19V2 / versionCode=3），构建 21:11:59，安装 21:12:11（`Success`）
- **单测**：26/26 PASS（LrcParserTest 7 + TrackGrouperTest 19）
- **改了什么**
  | 文件 | 改动 | 原因 |
  |---|---|---|
  | `data/repository/PlayerRepository.kt` | 新增接口方法 `dismissFatalError()`（接口扩展，已报告） | P1-A：队尾无下一首可跳时「跳过」要能清错停播；原冻结接口没有清 fatalError / 停播的入口 |
  | `data/repository/PlayerRepositoryImpl.kt` | 实现 `dismissFatalError()`：`consecutiveErrors = 0` → `controller.stop()` → `fatalError = null, isPlaying = false` | 同上；用 `stop()` 退到 IDLE 并归零位置，用户可再点列表或播放键重播 |
  | `viewmodel/PlayerViewModel.kt` | `skipFailed()` 改为方案 A：有下一首可跳（非队尾 / `REPEAT_MODE_ALL` / 随机且曲数>1）→ `repository.next()`；否则 → `repository.dismissFatalError()`。新增 `import androidx.media3.common.Player` | P1-A。原实现只调 `next()`，队尾时是 no-op，fatalError 清不掉 → 弹窗卡死（基线验收实测） |
  | `ui/components/TrackRow.kt` | 时长：`durationMs > 0 ? formatDuration(...) : "--:--"` | P2-2。`TrackJson` 本来就有 `durationMs`，问题在源头：在线搜索结果 `SourceSong` 不带时长 → `Track(durationMs=0)`；歌单详情/搜索结果不再误显 `0:00` |
  | `ui/settings/SettingsScreen.kt` | 关于区文案「LocalMusicPlayer · M1 · 纯离线运行：无网络、无云端、无账号」→「LocalMusicPlayer · 本地无损为根 · 在线搜索按需启用 · 无账号、无云端」 | P2-1 文案与在线功能矛盾 |
  | `app/build.gradle.kts` | `versionCode` 2→3，`versionName` → `12.19V2` | 版本号规则 |
- **复测（模拟器，装后）**
  - `dumpsys package`：versionName=12.19V2 / versionCode=3 / lastUpdateTime=2026-12-19 21:12:11 ✅
  - **P2-2 PASS**：歌单「2」详情页该在线曲时长节点实测为 `--:--`（原 `0:00`）
  - **P2-1 PASS**：设置页滚到底，节点实测新文案已生效
  - **P1-A 已复测 PASS（21:54–21:58 补跑）**：`rm /sdcard/Music/bgm_ch1_*.mp3`（不扫描，列表仍 3 首）→ 点「播放全部」→ logcat 3 条 `AT-0-6 errorCode=2005 ERROR_CODE_IO_FILE_NOT_FOUND` → 点迷你条进播放页见弹窗「播放失败（AT-0-6）· 连续失败 3 首，已停止播放」→ 点「跳过」→ 弹窗消失、界面回到 0:00/0:00 暂停态、`logcat` 新增错误 0 条（`acc/40_v2_fatal.png`、`acc/41_v2_player_dialog.png`、`acc/42_v2_after_skip.png`）。`dumpsys media_session` 仍报告 `state=ERROR(7)`（Media3 保留上次 error），但 UI 层 `fatalError` 已清、可再次点播。测试后 3 首 mp3 已推回并 `scan_file` 重新入库。
  - **复测插曲与根因**：模拟器 adb 掉线是因为 `airplane_mode_on` 被留在 1（关网后 adb 桥不可用）。通过 `MuMuManager.exe sh -v 1 -c "cmd connectivity airplane-mode disable"` 关掉飞行模式后 `adb connect 127.0.0.1:16416` 立即恢复；`MuMuManager.exe sh -v 1 -c "<cmd>"` 可作为 adb 不可用时的备用通道（实例 index=1）。
- **P1-A 待跑复测步骤**：① 启动应用进「本地音乐」Tab（确认 3 首在列）；② `rm /sdcard/Music/bgm_ch1_*.mp3`（不触发扫描，列表仍 3 首）→ 点「播放全部」；③ 3 首依次失败 → 弹「播放失败」且提示「连续失败 3 首」；④ 点「跳过」→ 预期：弹窗关闭、`dumpsys media_session` 不再是 ERROR、进度归 0、无新增「播放器错误」日志；⑤ 把 3 首推回 `/sdcard/Music/` 并 `content call ... scan_file` 恢复。
- **环境教训**：MuMu 上**不要**用 `cmd connectivity airplane-mode` / 断网类命令造失败场景（会让模拟器退出并掉 adb）。需要失败样本时用「已入索引的文件被删（不扫描）」或损坏音频文件。

### 12.19V1 — 2026-12-19 21:03（versionCode 2）

- **APK**：`app-debug.apk` **29,923,445 字节**，构建 21:03，安装 21:03:05（`Success`）
- **单测**：26/26 PASS（LrcParserTest 7 + TrackGrouperTest 19，failures=0 errors=0）
- **改了什么**
  | 文件 | 改动 | 原因 |
  |---|---|---|
  | `app/src/main/java/com/localmusic/player/service/PlaybackService.kt` | 新增 `import androidx.media3.datasource.DefaultDataSource`；`DefaultMediaSourceFactory(...)` 的入参由 `HeaderAwareDataSourceFactory(httpDataSourceFactory)` 改为 `DefaultDataSource.Factory(this, HeaderAwareDataSourceFactory(httpDataSourceFactory))` | **修 P0：本地曲全部播放失败**。把自定义 `DataSource.Factory` 传给 `DefaultMediaSourceFactory` 后，框架不再自动外包 `DefaultDataSource`，本地曲的 `content://` URI 直接落到 `DefaultHttpDataSource`，抛 `MalformedURLException: unknown protocol: content`（连续 3 首失败 → 弹「播放失败 AT-0-6」）。外包一层后 `content://` / `file://` 走本地通道，http(s) 仍走带防盗链请求头的 HTTP 源。该问题由 T14.1 引入（10-31 构建），此前未在真机验过本地曲。 |
  | `app/build.gradle.kts` | `versionCode` 1→2；`versionName` `0.1.0` → `12.19V1` | 按新的日期版本号规则 |
- **改动规模**：PlaybackService.kt 新增 1 行 import + 数据源工厂外包 1 处（含 4 行原因注释）；build.gradle.kts 2 行
- **复测（模拟器）**
  - 安装后 `dumpsys package`：versionName=12.19V1 / versionCode=2
  - 本地音乐 Tab → 3 首列表正常 → 点第 1 首 `bgm_ch1_classroom_daily`：`PlaybackState state=PLAYING(3)`，position 4.8s → 7.9s 持续推进，buffered 87.2s，metadata=bgm_ch1_classroom_daily / こおろぎ，logcat 无异常、无 `unknown protocol: content`
  - 截图：`acc/32_local_play_after_fix.png`（首行蓝色高亮 + 迷你条暂停图标）
  - 结论：**PASS**
- **遗留（待排期）**：见「四、已知问题」

### 基线（未改代码）— 版本 0.1.0 / versionCode 1

- APK 30,672,411 字节（2026-10-31 23:45 构建）；模拟器内安装时间 10-31 23:59:55
- 验收日期 2026-12-19 20:46–21:00，adb 直连模拟器操作 + screencap 留图（`E:\WorkBuddy\2026-12-19-20-24-58\acc\` 01–31）

**通过项**

| # | 用例 | 结果 | 证据 |
|---|---|---|---|
| 1 | 应用冷启动进首页（搜索 Tab，搜索框为空态） | PASS | `01_home.png` |
| 2 | 本地音乐 Tab：3 首入库并显示 标题/歌手/时长 | PASS（1:36 / 2:03 / 2:45） | `02_local.png` |
| 3 | 点本地曲播放 | **FAIL（P0）** | `03_playing.png`、`04_player.png`；logcat `unknown protocol: content` |
| 4 | 连续失败 3 首后的致命弹窗（AT-0-6 / 重试 / 跳过） | 弹窗正常；点「重试」能重放一次；点「跳过」后弹窗仍在（队尾 skip 无效，见 P1） | `04_player.png`、`06_search_bgm.png`、`07_after_skip.png` |
| 5 | 搜索「bgm」：在线结果 20 首（bilibili）+ 本地结果 2 首，在线在前、本地在后 | PASS | `08_search_bgm.png`、`09_search_bottom.png` |
| 6 | 点在线搜索结果播放 | PASS：PLAYING，position 推进，192kbps 取流成功；曲终自动停止（0:16/0:16） | `10_online_play.png`、`16_player_online.png`；DebugLog 见 getMediaSource 返回 url |
| 7 | 歌单 Tab：我的收藏 / 2 / TestA 列表 + 新建歌单 | PASS | `11_playlists.png`、`14_created.png` |
| 8 | 新建歌单重名拦截（输入 TestA 已存在） | PASS：红字「歌单名已存在」，弹窗不关闭 | `15_dup_name.png` |
| 9 | 收藏爱心连点 5 次（P0 回归） | PASS：开→关→开→关→开；每次点击 MMKV `playlists_store` 落盘一致（tracks 空 ↔ 有） | `22_heart_on1.png`、`23_heart_5taps.png`；`files/mmkv/playlists_store` |
| 10 | 添加到歌单弹层（我的收藏已勾选 + 系统歌单不可删） | PASS；点中「2」加入成功，计数 0→1 首 | `24_add_sheet.png`、`25_sheet_after_add.png`、`26_pl_counts.png` |
| 11 | 歌单详情页 → 播放全部（歌单里是持久化的在线曲） | PASS：PLAYING，metadata 正确 | `27_pl_detail.png`、`28_pl_playall.png` |
| 12 | 设置页：条目齐全、上滑可滚到底（T28 滚动修复） | PASS | `29_settings.png`、`30_settings_bottom.png` |
| 13 | 长按「关于/高级」版本区域进调试日志 | PASS：播放成功率 50%（11/11）、条目、错误码表、导出/清空 | `31_debuglog.png` |
| 14 | 模拟器意外重启后数据保留 | PASS：歌单 2 / TestA、我的收藏 1 首均在（MMKV 持久化） | `18_after_reboot_pl.png` |

**测试备注**

- 模拟器默认音频库为空，本地播放相关用例是靠 push 3 首 mp3 + MediaStore scan_file 造的数据。
- 测试中途（约 20:53）MuMu 模拟器进程自行退出一次；重新双击快捷方式启动约 25s 后 adb 恢复（新 PID），应用数据无损。原因未查（非应用崩溃：应用进程日志无 FATAL）。
- `adb shell input text` 只能输 ASCII，歌单名用 TestA；中文输入未在模拟器验。

## 四、已知问题 / 待排期（按优先级）

| 编号 | 级别 | 问题 | 状态 / 建议 |
|---|---|---|---|
| P0-1 | P0 | 本地曲 `content://` 被送进 `DefaultHttpDataSource` → 全部播放失败 | **12.19V1 已修**，复测 PASS |
| P1-1 | P1 | 致命弹窗「跳过」在全部失败后点了没反应/弹窗不消失（队列 3 首全失败时，点跳过未退出弹窗） | **12.19V2 已修，21:54 模拟器实测 PASS**（方案 A：有下一首 → `next()`；队尾 → `dismissFatalError()` 清错 stop 关弹窗） |
| P1-2 | P1 | 致命弹窗只在 PlayerScreen 渲染：在「本地音乐 / 搜索」页点「播放全部」连续失败时，首页不弹任何提示，必须点开播放页才看到弹窗 | **12.20V4 已修**：MainScreen 也挂致命失败弹窗（12-20 实测本地音乐页直接弹「播放失败 AT-0-6」） |
| P2-3 | P2 | 手动选的音质不会被 T18 断链重取记住：重取调用 `resolvePlayUrl` 不带 quality → 回到默认链（super 最高档） | 12.19V5 测试时发现；**待排期**（候选：按 trackId 记住手动档位，重取时透传） |
| P2-4 | 观察 | 部分 bilibili 在线曲在模拟器网络下 2004/2001 失败且 T18 反复重取（同一曲 3–4 次），且重取成功后会重置重试计数 → 可能循环 | 疑 CDN 可达性 / 版权限制；**待查**（重取上限失效属逻辑隐患） |
| P2-5 | 功能待验 | 「换源」成功路径（命中同名 → 取流 → 替换）在本机 3 个源（bilibili / 猫耳FM / 快手）曲库中未找到归一化同名样本 | 失败路径与弹窗已实测；成功路径待样本复验，或后续加「手动从候选列表挑」|
| P2-1 | P2 | 设置页「关于/高级」文案「LocalMusicPlayer · M1 · 纯离线运行：无网络、无云端、无账号」与现状（在线搜索 / 在线播放 / 导入音源）矛盾 | **12.19V2 已修**，模拟器节点实测 PASS |
| P2-2 | P2 | 在线曲加入歌单后，歌单详情页该曲时长显示 0:00 | **12.19V2 已修**：源头是无时长（SourceSong 无 duration）→ 显示 `--:--`；模拟器节点实测 PASS |
| P3-1 | P3 | bilibili 插件未实现 `getLyric` → 歌词请求报 AT-0-1 | 已优雅降级不崩；属插件能力边界，可接受 |
| OBS-1 | 观察 | MuMu 测试中途自行退出一次（20:53 前后） | 原因未查；非应用崩溃（应用日志无 FATAL）。可能宿主机 8GB 内存吃紧 |
| OBS-2 | 观察 | `adb shell cmd connectivity airplane-mode enable` 后 MuMu 退出、重启 2 次 adb 均 offline（16416 LISTENING、TCP 通、handshake 失败；`MuMuManager info -v 1` 报未运行） | 21:25 时点仍 offline。恢复办法待试：重启 MuMu 服务/MuMuManager、或待其自愈；确认前模拟器侧只能做静态检查 |
