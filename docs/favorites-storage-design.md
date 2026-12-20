# 收藏 / 歌单存储方案说明（T19）

> 交付批次：T19「收藏 + 加入歌单」核心交互闭环
> 工程：`E:\LocalMusicPlayer`
> 日期：2026-10-25

## 一、结论

- 存储引擎：**MMKV**（`com.tencent:mmkv:1.3.16`）。
- 存储形态：**单 Key 结构化 JSON**（歌单数组，每首歌全字段 JSON），**非 SharedPreferences 碎片**。
- 数据落盘位置（运行后自动生成）：
  - 文件：`/data/data/com.localmusic.player/files/mmkv/playlists_store`
  - 系统歌单「我的收藏」首次启动自动创建，`id` 固定为 `favorites`，不可删除/重命名。

## 二、选型对比

| 维度 | SharedPreferences | SQLite | MMKV（本方案） |
| --- | --- | --- | --- |
| 存列表数据 | 需手写序列化/反序列化，无结构约束 | 需建表/SQL | 键值直存，无 schema 负担 |
| 性能 | 慢（全量 XML 解析） | 中 | 快（mmap 内存映射，零拷贝） |
| 跨进程 | 无 | 支持 | 支持（可选多进程模式） |
| 本阶段诉求 | ❌ 明确禁止存列表 | 可行但偏重 | ✅ 轻量、结构化、快 |

选择 MMKV 的理由：本阶段只有「系统收藏歌单 + 若干歌单」的轻量结构化数据，无复杂关系查询，MMKV 单 Key JSON 足够且读写快、无 SQL 开销。后续若扩展「新建/重命名/多歌单检索」需要复杂查询，可平滑迁移 SQLite。

## 三、数据模型

### 1. Playlist（歌单）

```kotlin
data class Playlist(
    val id: String,          // 系统收藏歌单固定 "favorites"
    val name: String,        // "我的收藏"
    val isSystem: Boolean,   // true = 不可删除/重命名
    val tracks: List<Track>, // 自包含曲目列表
)
```

### 2. Track 全字段 JSON（`TrackJson.kt`）

序列化覆盖 **全部字段**，包括在线曲专属字段：

| 字段 | 说明 |
| --- | --- |
| `remoteUrl` | 流地址（持久化后 URL 可能过期，靠 T18 断链重取兜底） |
| `remoteHeaders` | 防盗链请求头（k/v 数组） |
| `sourceId` + `remoteSongId` | **关键**：断链重取时定位音源并重建 SourceSong |
| `coverUrl` / `qualityLabel` / `sourceLabel` | 展示与音质标注 |

> 与既有 `QueueSerializer` 的区别：QueueSerializer 只序列化到 `coverUrl`（18 字段），**不含** `remoteHeaders / sourceId / remoteSongId`。收藏若用它，在线曲重启后无法断链重取、也丢防盗链头，故新增 `TrackJson` 全字段序列化。

### 3. 持久化 JSON 结构（MMKV Key = `playlists`）

```json
[
  {
    "id": "favorites",
    "name": "我的收藏",
    "isSystem": true,
    "tracks": [
      {
        "id": -123456, "title": "晴天", "artist": "周杰伦",
        "remoteUrl": "https://...", "sourceId": "bilibili-xxx",
        "remoteSongId": "BV1xx...", "remoteHeaders": [{"k":"referer","v":"https://..."}],
        ...
      }
    ]
  }
]
```

## 四、关键设计决策

1. **曲目同一性**（`Track.isSameSong`）
   - 在线曲：按 `sourceId + remoteSongId`（跨会话稳定；每次搜索结果经 `nextOnlineId()` 生成的负 id 不固定）。
   - 本地曲：按 MediaStore `id`。
   - 避免「同一首在线歌，重新搜索后 id 变了 → 收藏判定失效」的坑。

2. **系统歌单自动创建 + 优雅降级**
   - `ensureInitialized` 在 `MainActivity.onCreate` 最早执行（先于任何 UI）。
   - 不存在 `favorites` 时自动补建并落盘。
   - 访问不存在歌单（`addToPlaylist`/`removeFromPlaylist`）为 **no-op**，不崩溃。

3. **即时刷新**
   - `FavoritesRepository` 持 `StateFlow<List<Playlist>>`，任何增删改即 `emit`，UI `collectAsState()` 自动重绘，无需手动刷新。

4. **播放我的收藏**
   - 空收藏 → Toast「暂无收藏歌曲」，不崩溃。
   - 非空 → 先把在线曲的 `remoteHeaders` 重新登记进 `StreamHeadersRegistry`（取流防盗链头），再 `playTracks(favorites, 0)` 自动播放第一首。
   - 在线曲 URL 若过期，走 T18 `handlePlaybackError → retryResolveOnline` 断链重取续播。

## 五、验收对照

| 验收步骤 | 实现落点 |
| --- | --- |
| 1. 点❤️收藏 | `FavoriteButton` 实心/空心 + 缩放脉冲 + 颜色渐变 |
| 2. 重启后爱心保持 | MMKV 持久化 + `isFavorite` 反应式读取 |
| 3/4. 加歌单勾选/取消 | `AddToPlaylistSheet` ✅ 状态 + `FavoritesRepository` 增删，爱心随收藏歌单同步 |
| 5. 播放我的收藏 | `PlayFavoritesCard` → `playTracks(favorites, 0)` |
| 6. 空收藏 Toast | `favoriteTracks.isEmpty()` 分支 |
| 7. 结构化存储 | MMKV 单 Key JSON（非 SP 碎片） |

## 六、本阶段边界（不在范围内）

- 不提供「新建 / 删除 / 重命名歌单」。
- 不提供真正的离线缓存（断网可播），仅「链接过期自动重取续播」——离线缓存单独开批。
