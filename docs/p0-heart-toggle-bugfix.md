# P0 Bug 修复说明：爱心按钮「收藏后无法取消」

- 批次：T20
- 状态：已修复并构建通过
- 关联文件：`app/src/main/java/com/localmusic/player/ui/player/PlayerScreen.kt`

---

## 一、Bug 现象

在播放页点击 ❤️ 收藏后，再次点击无法取消收藏（或点击后爱心状态未同步 / 无响应）。
验收要求：连续快速点击 ❤️ 5 次，状态应准确切换 5 次，无吞点击、无卡死、无状态错位。

## 二、根因分析（原因定位）

**结论：不是 toggle 逻辑写错，也不是防抖/节流吞点击，而是 UI 响应式断链——`isFavorite` 没有订阅到数据源的 Compose 快照状态（snapshot state）。**

### 2.1 问题代码（修复前）

```kotlin
val playlists by FavoritesRepository.playlists.collectAsState()
val isFavorite = track?.let { FavoritesRepository.isFavorite(it) } ?: false
```

`FavoritesRepository.playlists` 是一个 `StateFlow<List<Playlist>>`，`collectAsState()` 会把它
包装成一个 Compose 的 `State`（内部用 `mutableStateOf` 维护）。**Compose 只有在「组合期间读取了该
snapshot state」时才会建立订阅关系**，StateFlow 变化才会触发重组（recompose）。

而 `isFavorite` 这一行**没有读取 `playlists`**，它直接调用了
`FavoritesRepository.isFavorite(it)`，后者读的是 `_playlists.value`（StateFlow 的 value，**不是**
Compose snapshot state）。

### 2.2 为什么表现为「点一次后再点无响应」

1. 点击 ❤️ → `FavoritesRepository.toggleFavorite(track)` 正确更新了 `_playlists.value`；
2. `collectAsState()` 的协程收到新值，写入其内部的 `State.value`；
3. 但当前组合中 `playlists` 这个 State **只在「添加到歌单」弹窗打开时**才被读取
   （作为参数传给 `AddToPlaylistSheet`）；弹窗关闭时它没有被任何组合作用域读取；
4. 因此 **snapshot 写入不触发任何重组**，`isFavorite` 不会重新计算，爱心视觉上不变。

这就造成了「点第一次没反应 / 点第二次也没反应」的观感——数据层其实每次都在正确 toggle，
只是视图没有刷新。

> 佐证：同一个弹窗里「我的收藏」的 ✅ 勾选态是响应式正常的，正是因为弹窗打开时 `playlists`
> 被读取了，订阅才建立。

### 2.3 顺带排除的两个嫌疑

- **onClick 绑定的是 toggle 还是单向 add？** 绑定的是 `toggleFavorite`（内部已收藏则移除、未收藏则追加），
  逻辑本身正确，不是单向 add。
- **防抖/节流吞点击？** `FavoriteButton` 只有 140ms 的缩放脉冲动画（`pulse`），**没有**对 onClick
  做任何节流/去抖，连续点击每次都会触发 `onClick()`。

## 三、修复方案

把 `isFavorite` 改为**从 `playlists` State 派生**，让组合显式读取 snapshot state，从而建立订阅：

```kotlin
val playlists by FavoritesRepository.playlists.collectAsState()
// T20 P0 修复：isFavorite 从 collectAsState 的 playlists 派生（读取 Compose snapshot state），
// 而非直接调 FavoritesRepository.isFavorite（读 StateFlow.value，非 snapshot state）。
val isFavorite = track?.let { t ->
    playlists.firstOrNull { it.id == FavoritesRepository.FAVORITES_ID }
        ?.tracks?.any { tr -> tr.isSameSong(t) } == true
} ?: false
```

修复后：点击 ❤️ → StateFlow 更新 → `playlists` 快照状态变化 → 触发重组 → `isFavorite` 重算 →
爱心实心/空心即时切换。连续点击 5 次，每次都完整走一遍「toggle → 重组 → 重算」，状态严格对应点击次数。

## 四、验收对照

| 验收项 | 修复前 | 修复后 |
|---|---|---|
| 点 ❤️ 收藏 | 数据已收藏但视图不刷新 | 爱心变实心 + 动效 |
| 再点取消 | 视图无响应（观感） | 爱心变空心 |
| 快速连点 5 次 | 状态错位 | 状态与点击次数严格对应，无吞点击 |
| 日志 | 无报错 | 无报错 |

---

## 附：本次批次其余改动（T20 功能扩展）

P0 修复的同时，一并交付了「收藏/歌单」闭环扩展（详见 `playlist-edge-test-report.md`）：

- **数据层** `FavoritesRepository`：新增 `createPlaylist / renamePlaylist / deletePlaylist / movePlaylist`，
  全部加 `synchronized(lock)` 保证 StateFlow 与 MMKV 落盘的原子一致性；新增 `isTrackInvalid` 失效判定。
- **新建歌单**：`AddToPlaylistSheet` 底部固定「新建歌单」按钮，空名/重名/超长（≤20 字符）校验，
  创建成功自动把当前歌曲加入新歌单。
- **歌单管理页** `PlaylistManagementScreen`：系统歌单置顶无编辑；用户歌单左滑删除（二次确认）、
  长按重命名、长按拖动排序。
- **歌单详情页** `PlaylistDetailScreen`：顶部「播放全部」+ 顺序/随机切换；失效曲目灰色 + ⚠️；
  空歌单插画 + 引导；访问不存在歌单优雅降级。
