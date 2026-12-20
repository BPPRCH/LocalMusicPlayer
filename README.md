# LocalMusicPlayer

一个 **本地优先** 的 Android 音乐播放器：本地曲库、歌单收藏、均衡器、后台播放、睡眠定时与倍速一应俱全；在线搜索与播放为可选项 —— 由用户自行导入 MusicFree 风格的 JS 音源插件（QuickJS 执行），不绑定任何在线音乐平台账号。

- **作者**：Hugo Raine
- **当前版本**：`12.20V4`（versionCode 10）
- **最低系统**：Android 8.0（API 26），目标 API 34
- **技术栈**：Kotlin · Jetpack Compose (Material 3) · Media3 (ExoPlayer) · QuickJS · MMKV · DataStore · Coil
- **许可证**：[GPL-3.0](LICENSE)

| 本地音乐 | 正在播放 | 搜索（聚合音源） | 音质 / 换源 |
|---|---|---|---|
| ![本地音乐](docs/screenshots/local-library.png) | ![播放页](docs/screenshots/player.png) | ![搜索](docs/screenshots/search.png) | ![音质与音源](docs/screenshots/quality-source.png) |

> 截图中的曲目/音源为测试样本。

## 功能

**本地音乐**
- MediaStore 扫描本地音频，支持 **歌曲 / 专辑 / 歌手 / 文件夹** 四种浏览视图
- 排序（标题 / 添加时间 / 时长）、隐藏 30 秒以下的铃声/语音条、曲目行显示码率角标
- 全部歌曲一键播放；`+` 号加入当前播放队列

**播放**
- Media3 ExoPlayer 前台服务，通知栏 / 锁屏 / 耳机媒体按键控制
- 随机、单曲循环、列表循环；睡眠定时器；0.5x–2.0x 倍速（跨曲保持）
- 播放队列查看、切歌；致命失败弹窗（重试 / 跳过 / 复制错误详情）

**歌单与收藏**
- 收藏与歌单基于 MMKV 持久化；新建、重命名（长按）、删除、加入歌单
- 「我的收藏」置顶；每个歌单支持一键「播放此歌单」

**均衡器**
- 系统 Equalizer：关闭 / 预设 / 自定义 1、2（逐段调节，实时生效并持久化）

**在线搜索（可选，用户自备音源）**
- 设置 →「音源管理」：导入本地 `.js` 插件、URL 导入、导入 MusicFree 订阅源（plugins.json）、JSON 配置型音源
- 多音源聚合搜索结果；点击在线曲目播放，`+` 号加入队列
- 搜索结果列表上滑 / 下滑切到下一首 / 上一首
- 播放页「音质」弹窗：手动指定 super / high / standard / low 或自动降级链；可「换源」到其它已启用音源的同名曲
- 在线曲歌词 / 封面按插件能力自动获取，失败时优雅降级

**设置**
- 后台播放开关（关闭后切后台 / 锁屏即暂停）
- 电池优化白名单入口、通知权限、全文件访问权限引导
- 调试日志页（长按版本号区域进入），便于定位音源/播放问题

## 构建

环境要求：JDK 17、Android SDK（Platform 36，Build-Tools 按 AGP 版本），建议直接使用仓库自带的 Gradle Wrapper（8.11.1）。

```bash
# Windows
gradlew.bat :app:assembleDebug
# macOS / Linux
./gradlew :app:assembleDebug
```

产物：`app/build/outputs/apk/debug/app-debug.apk`（debug 签名，可直接安装到 Android 8.0+ 设备）。

运行单元测试：

```bash
gradlew.bat :app:testDebugUnitTest
```

> 仓库不含正式签名密钥。若需分发 Release 包，请自建 keystore 并在 `app/build.gradle.kts` 配置 `signingConfigs.release`，勿将 `.jks` / 密码提交进仓库。

## 权限与用途

| 权限 | 用途 |
|---|---|
| `READ_MEDIA_AUDIO` / `READ_EXTERNAL_STORAGE`（≤API 32） | 扫描本机音频文件（MediaStore） |
| `INTERNET` | 仅在用户导入音源并主动搜索 / 在线播放时访问网络 |
| `MANAGE_EXTERNAL_STORAGE` | 读取歌曲同目录的 `.lrc` 歌词文件（不在 MediaStore 内） |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_MEDIA_PLAYBACK` / `WAKE_LOCK` | 锁屏与后台播放（前台媒体服务） |
| `POST_NOTIFICATIONS` | 显示媒体播放通知（API 33+） |
| `MODIFY_AUDIO_SETTINGS` | 均衡器音效 |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | 申请电池优化白名单，减少后台播放被厂商系统清理 |

## 项目结构

```
app/src/main/java/com/localmusic/player/
  data/         本地存储（AppPreferences / Favorites / Playlist / SourceRegistry）、
                仓库（PlayerRepositoryImpl）、音源（JsonConfigSource / MusicFree 插件桥接）、音频（均衡器）
  model/        数据模型（Track / Playlist / PlaybackUiState 等）
  service/      PlaybackService（Media3 MediaSessionService）
  viewmodel/    PlayerViewModel / LibraryViewModel
  ui/           Compose 界面（main / player / playlist / settings / sources / navigation / components）
  util/         调试日志与错误码
app/src/main/assets/
  musicfree-runtime.js         QuickJS 可加载的插件运行时（由 tools/musicfree-bundle 打包）
  plugins/bilibili.js          内置示例插件（未混淆版，供导入体验，见「合规与免责声明」）
app/src/test/                 单元测试（TrackGrouper 等 26 条）
tools/musicfree-bundle/       生成 musicfree-runtime.js 的打包脚本（node_modules 不入库）
docs/                         开发文档、版本记录（VERSION_LOG.md）、发布计划
```

## 合规与免责声明

- 本应用**不提供任何在线音乐内容**，也**不内置任何在线音乐平台的账号体系与接口**；在线搜索/播放能力完全来自使用者自行导入的第三方音源插件。
- 仓库内 `app/src/main/assets/plugins/bilibili.js` 仅作为「MusicFree 插件格式」的示例，方便用户无需额外寻找插件即可体验插件导入与播放链路。使用者应自行确认所导入音源及内容的合法性与平台条款，**因使用第三方音源产生的任何纠纷与作者无关**；如不同意，可删除该示例文件并仅使用本地播放功能。
- 本软件按 GPL-3.0「按原样」提供，不附带任何担保。

## 致谢

- [Media3](https://github.com/androidx/media)、[Jetpack Compose](https://developer.android.com/jetpack/compose)、[MMKV](https://github.com/Tencent/MMKV)、[QuickJS-Android](https://github.com/taoweiji/quickjs-android)、[Coil](https://coil-kt.github.io/coil/) 等开源项目
- 音源插件格式参考 MusicFree 插件生态；`musicfree-runtime.js` 由 `tools/musicfree-bundle` 基于 axios / cheerio / crypto-js / big-integer 等 npm 依赖打包，仅用于兼容该格式插件。

## 许可证

[GPL-3.0](LICENSE)
