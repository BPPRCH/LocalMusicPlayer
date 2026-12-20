# T4 Smoke Report (v1.0)

> **Date:** 2026-10-24 ｜ **Runner:** `.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest`（wrapper 四件套首次实战）
> **Result: PASS** ｜ **Target device:** Android 16 (API 36) 真机

## Verdict

- **BUILD SUCCESSFUL** in 48s（增量；`gradlew.bat` wrapper 链路首验通过）
- **APK:** `app/build/outputs/apk/debug/app-debug.apk` — **21,453,715 bytes**（T3 的 14.6MB → 21.4MB，增量来自 `material-icons-extended`，T4 修改原因已在清单声明）
- **Unit tests:** 17/17 PASS（failures=0 errors=0）
- **Warnings（全部非阻塞）**：TITLE_KEY deprecated ×3（M1 保留决策）；`ArrowBack` → AutoMirrored 建议 ×3、`LocalLifecycleOwner` 迁移建议 ×1（T5 后统一处理）

## T4 deliverables（新增 7 / 修改 2 / 删 1）

| 功能 | 文件 |
|---|---|
| 分版本权限工具 + 系统设置跳转 | `ui/permission/AudioPermission.kt` |
| 首页：四态内容区 + 三视图切换 + 权限卡 + 空态 | `ui/main/MainScreen.kt` |
| 组内曲目（点击=整组入队播放） | `ui/main/DetailListScreen.kt` |
| 曲目行（当前播放高亮）+ 时长格式化 | `ui/components/TrackRow.kt` |
| 播放页：封面/进度 Slider/五键控制/循环随机 | `ui/player/PlayerScreen.kt` |
| 迷你播放条 | `ui/player/MiniPlayerBar.kt` |
| 设置页：重扫媒体库 + 电池白名单 | `ui/settings/SettingsScreen.kt` |
| 导航接线 + detail 路由 LongType→StringType | `ui/navigation/AppNavHost.kt`（修改原因：文件夹视图 key=目录路径，无数字 ID） |
| 图标依赖 | `app/build.gradle.kts` + toml（修改原因：Pause/SkipNext 等在 extended 集） |
| 占位骨架屏 | `ui/screens/PlaceholderScreens.kt`（删除） |

## 权限合规（Android 16 真机三条修正的验证结论）

三条指令**验证后确认现有实现已全部合规，零代码改动**（证据见会话 grep 输出）：

1. Manifest：`READ_EXTERNAL_STORAGE` 已带 `maxSdkVersion="32"`（T1 落盘）；API 36 设备上该权限不存在于应用权限表
2. 运行时：请求侧 `audioPermissionString()` 与判定侧 `hasAudioPermission()` 同规则分叉——API 36 只出现 `READ_MEDIA_AUDIO`
3. 访问链：索引=ContentResolver 查分卷 collection URI；播放=`content://media/external/audio/media/{id}`；封面=`albumart` URI；**全工程源码零 `/storage/emulated` 硬路径**（`Track.path` 仅用于文件夹分组展示，无 IO）

## Known behavior notes

- 歌手视图详情页曲目 = 全库按 artistId 过滤（ArtistGroup 无 tracks 成员，T2 冻结形状）
- fatalError 对话框无"直接关闭"路径——必须选 重试/跳过（零静默失败设计）
- 队尾单曲失败会立即触发 fatal 报错（无下一首可跳），符合文档 §4.4
