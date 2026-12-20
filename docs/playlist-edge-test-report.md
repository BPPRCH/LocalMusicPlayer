# 边界情况测试报告：收藏 / 歌单闭环（T20）

- 批次：T20
- 状态：构建通过，待 MuMu 模拟器实操验收
- 关联文件：
  - `data/local/FavoritesRepository.kt`（数据层）
  - `ui/components/AddToPlaylistSheet.kt`（新建歌单）
  - `ui/playlist/PlaylistManagementScreen.kt`（歌单管理页）
  - `ui/playlist/PlaylistDetailScreen.kt`（歌单详情页）
  - `ui/player/PlayerScreen.kt`（P0 修复 + 接入）
  - `ui/settings/SettingsScreen.kt` + `ui/navigation/AppNavHost.kt`（入口与路由）

---

## 一、功能范围与实现落点

| 功能 | 实现 |
|---|---|
| 收藏 toggle | 爱心按钮 `isFavorite` 从 `playlists` State 派生（P0 修复），`toggleFavorite` 原子切换 |
| 新建歌单 | 弹窗底部「新建歌单」→ 输入框 → 校验 → 自动加入当前歌曲 |
| 歌单管理 | 独立入口（设置页「歌单管理」），系统歌单置顶，用户歌单增删改排序 |
| 播放全部 | 歌单详情页顶部按钮 + 顺序/随机切换，跳过失效曲目 |

## 二、边界情况清单与处理

| # | 边界情况 | 处理方式 | 结果 |
|---|---|---|---|
| 1 | 空歌单名 | `trim()` 后为空 → 返回 `EmptyName`，提示「歌单名不能为空」 | 不创建 |
| 2 | 重名歌单 | `createPlaylist`/`renamePlaylist` 内比对 `name`（排除自身）→ `DuplicateName` | 不创建/不改名 |
| 3 | 歌单名超长（>20 字符） | `MAX_NAME_LENGTH = 20`，超长 → `NameTooLong` | 提示「歌单名最长 20 字符」 |
| 4 | 删除歌单 | 仅从歌单列表移除该歌单，**不触碰其它歌单（含「我的收藏」）中的歌曲**；系统歌单拒绝删除 | 歌曲元数据保留 |
| 5 | 删除含 100 首歌的歌单 | 删除走 `Dispatchers.IO` 异步执行，避免主线程卡死 | UI 不卡 |
| 6 | 歌曲从本地缓存清除 | `isTrackInvalid`：本地曲 `path` 文件不存在 → 失效 | 条目灰显 + ⚠️，点击提示「音源已失效」 |
| 7 | 空歌单 | 详情页显示空状态插画 + 引导文案「在播放页点添加到歌单」 | 不崩溃 |
| 8 | 访问不存在的歌单 | 详情页 `playlist == null` → 显示「歌单不存在或已删除」，优雅降级 | 不崩溃 |
| 9 | 拖拽越过系统歌单 | `movePlaylist` 拒绝 `to < 1`，系统歌单恒置顶 | 保持不变量 |
| 10 | 并发/原子性 | 所有写操作在 `synchronized(lock)` 内「读改写 + 落盘」一次完成 | StateFlow 与 MMKV 一致 |
| 11 | 在线曲失效判定 | `remoteUrl != null` 恒不判失效，走 T18 断链重取 | 不误判 |
| 12 | 播放全部（全部失效） | `validTracks` 为空 → 提示「歌单中的歌曲均已失效」 | 不崩溃 |

## 三、验收步骤对照表（MuMu 实操）

| 步骤 | 预期结果 | 代码落点 | 状态 |
|---|---|---|---|
| 1. 点 ❤️ 收藏，再点取消 | 状态准确切换，动效流畅，日志无报错 | P0 修复：`isFavorite` 从 `playlists` 派生 | ✅ 就绪 |
| 2. 快速连点 ❤️ 5 次 | 状态与点击次数严格对应，无吞点击 | 无节流/去抖，每次点击完整 toggle+重组 | ✅ 就绪 |
| 3. 新建歌单「A」并添加歌曲 | 创建成功，歌曲自动加入 | `onCreatePlaylist` 创建后 `addToPlaylist` | ✅ 就绪 |
| 4. 新建同名歌单「A」 | 提示「歌单名已存在」，创建失败 | `DuplicateName` | ✅ 就绪 |
| 5. 左滑删除歌单「A」 | 二次确认，确认后消失，歌曲仍在收藏 | `SwipeToDismissBox` + `AlertDialog` + `deletePlaylist` | ✅ 就绪 |
| 6. 长按重命名歌单 | 输入新名保存成功 | 长按无位移松手 → `renamePlaylist` | ✅ 就绪 |
| 7. 拖拽调整歌单顺序 | 即时生效，重启后保持 | `movePlaylist` + MMKV 持久化 | ✅ 就绪 |
| 8. 删除本地音频文件 | 条目变灰 + ⚠️，点击提示失效 | `isTrackInvalid` + `InvalidTrackRow` | ✅ 就绪 |
| 9. 进入空歌单 | 空状态插画 + 引导文案 | `EmptyPlaylistState` | ✅ 就绪 |
| 10. 歌单详情页「播放全部」 | 按顺序/随机正常播放 | `toggleShuffle` + `playTracks` | ✅ 就绪 |

## 四、关键约束遵守情况

- **P0 未修复前不提交其他功能**：本批先定位并修复 P0（响应式断链），再扩展功能，构建通过。
- **管理操作原子性**：`createPlaylist / renamePlaylist / deletePlaylist / movePlaylist / toggleFavorite /
  addToPlaylist / removeFromPlaylist` 全部在 `synchronized(lock)` 内完成「内存态更新 + MMKV 落盘」。
- **禁用 SharedPreferences 存列表**：沿用 T19 的 MMKV 单 Key 结构化 JSON（`playlists_store`）。
- **系统歌单不可删除/重命名/排序**：`FAVORITES_ID = "favorites"`，所有写路径对 `isSystem` 短路拒绝。

## 五、需人工补做（我无法代劳）

- **模拟器录屏**：无连接设备，需你装 APK 后在 MuMu 按上述 10 步录制，前两步（P0）特写演示。
- **真机/模拟器实操**：重点验证 ① 连点 ❤️ 5 次状态严格对应；② 删除歌单后「我的收藏」中歌曲仍在；
  ③ 重启后歌单顺序保持；④ 删本地音频后条目灰显。
