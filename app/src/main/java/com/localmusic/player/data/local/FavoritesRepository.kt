package com.localmusic.player.data.local

import android.content.Context
import com.localmusic.player.model.Playlist
import com.localmusic.player.model.Track
import com.localmusic.player.model.isSameSong
import com.tencent.mmkv.MMKV
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** 歌单管理操作结果（T20）：所有管理操作以结构化结果返回，UI 据此提示，杜绝静默失败 */
sealed interface PlaylistOpResult {
    data class Created(val id: String) : PlaylistOpResult
    object Ok : PlaylistOpResult
    object EmptyName : PlaylistOpResult
    object DuplicateName : PlaylistOpResult
    object NameTooLong : PlaylistOpResult
    object NotFound : PlaylistOpResult
    object IsSystem : PlaylistOpResult
}

/**
 * 收藏 / 歌单仓储（T19 起步，T20 扩展用户歌单 CRUD + 排序）。
 *
 * - 进程内单例，StateFlow 驱动 UI 即时刷新（收藏/加歌单/歌单管理操作无需手动刷新）；
 * - 系统歌单「我的收藏」（id = FAVORITES_ID）首次启动自动创建，不可删除/重命名/排序；
 * - 用户歌单支持新建 / 重命名（≤20 字符、空名/重名校验）/ 删除（仅解除关联）/ 拖拽排序；
 * - 所有写操作在 [lock] 内原子完成，保证 StateFlow 与 MMKV 落盘一致（杜绝数据不一致）；
 * - 曲目同一性用 [Track.isSameSong]：在线曲按 sourceId+remoteSongId，本地曲按 MediaStore id。
 */
object FavoritesRepository {

    const val FAVORITES_ID = "favorites"
    const val FAVORITES_NAME = "我的收藏"
    const val MAX_NAME_LENGTH = 20

    private const val STORE_ID = "playlists_store"
    private const val KEY_PLAYLISTS = "playlists"

    private val _playlists = MutableStateFlow<List<Playlist>>(emptyList())
    val playlists: StateFlow<List<Playlist>> = _playlists.asStateFlow()

    @Volatile
    private var store: MMKV? = null
    private val lock = Any()

    /** 幂等初始化：MMKV.initialize + 装载歌单 + 确保系统收藏歌单存在（MainActivity.onCreate 调用） */
    fun ensureInitialized(context: Context) {
        if (store != null) return
        synchronized(lock) {
            if (store != null) return
            MMKV.initialize(context.applicationContext)
            val kv = MMKV.mmkvWithID(STORE_ID)
            store = kv
            _playlists.value = decodePlaylists(kv.decodeString(KEY_PLAYLISTS))
            ensureFavorite(kv)
        }
    }

    /** 收藏列表（「播放我的收藏」与爱心状态判断共用） */
    fun favoriteTracks(): List<Track> =
        _playlists.value.firstOrNull { it.id == FAVORITES_ID }?.tracks ?: emptyList()

    fun isFavorite(track: Track): Boolean =
        favoriteTracks().any { it.isSameSong(track) }

    /** 切换收藏：已收藏则移除，未收藏则追加；返回切换后是否已收藏 */
    fun toggleFavorite(track: Track): Boolean {
        val kv = store ?: return false
        return synchronized(lock) {
            val now = favoriteTracks()
            val next = if (now.any { it.isSameSong(track) }) {
                now.filterNot { it.isSameSong(track) }
            } else {
                now + track
            }
            setTracks(kv, FAVORITES_ID, next)
            next.any { it.isSameSong(track) }
        }
    }

    fun contains(playlistId: String, track: Track): Boolean =
        playlist(playlistId)?.tracks?.any { it.isSameSong(track) } == true

    /** 加入歌单（歌单不存在或已存在该曲则 no-op 优雅降级） */
    fun addToPlaylist(playlistId: String, track: Track) {
        val kv = store ?: return
        synchronized(lock) {
            val p = playlist(playlistId) ?: return
            if (p.tracks.any { it.isSameSong(track) }) return
            setTracks(kv, playlistId, p.tracks + track)
        }
    }

    fun removeFromPlaylist(playlistId: String, track: Track) {
        val kv = store ?: return
        synchronized(lock) {
            val p = playlist(playlistId) ?: return
            setTracks(kv, playlistId, p.tracks.filterNot { it.isSameSong(track) })
        }
    }

    // ———— T20 用户歌单管理（原子性保证：读改写均在 lock 内）————

    /** 新建歌单：空名 / 超长（>20 字符）/ 重名校验；成功返回新歌单 id */
    fun createPlaylist(name: String): PlaylistOpResult {
        val kv = store ?: return PlaylistOpResult.NotFound
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return PlaylistOpResult.EmptyName
        if (trimmed.length > MAX_NAME_LENGTH) return PlaylistOpResult.NameTooLong
        return synchronized(lock) {
            if (_playlists.value.any { it.name == trimmed }) return@synchronized PlaylistOpResult.DuplicateName
            val id = "playlist_${UUID.randomUUID()}"
            _playlists.value = _playlists.value + Playlist(id = id, name = trimmed, isSystem = false)
            persist(kv)
            PlaylistOpResult.Created(id)
        }
    }

    /** 重命名歌单：空名 / 超长 / 重名 / 系统歌单校验 */
    fun renamePlaylist(id: String, name: String): PlaylistOpResult {
        val kv = store ?: return PlaylistOpResult.NotFound
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return PlaylistOpResult.EmptyName
        if (trimmed.length > MAX_NAME_LENGTH) return PlaylistOpResult.NameTooLong
        return synchronized(lock) {
            val p = playlist(id) ?: return@synchronized PlaylistOpResult.NotFound
            if (p.isSystem) return@synchronized PlaylistOpResult.IsSystem
            if (_playlists.value.any { it.name == trimmed && it.id != id }) {
                return@synchronized PlaylistOpResult.DuplicateName
            }
            _playlists.value = _playlists.value.map { if (it.id == id) it.copy(name = trimmed) else it }
            persist(kv)
            PlaylistOpResult.Ok
        }
    }

    /** 删除歌单：仅解除关联（移除该歌单），不触碰其它歌单（含收藏）中的歌曲元数据；系统歌单不可删 */
    fun deletePlaylist(id: String): PlaylistOpResult {
        val kv = store ?: return PlaylistOpResult.NotFound
        return synchronized(lock) {
            val p = playlist(id) ?: return@synchronized PlaylistOpResult.NotFound
            if (p.isSystem) return@synchronized PlaylistOpResult.IsSystem
            _playlists.value = _playlists.value.filterNot { it.id == id }
            persist(kv)
            PlaylistOpResult.Ok
        }
    }

    /**
     * 用户歌单拖拽排序：from/to 为完整列表下标（含置顶的系统歌单）。
     * 系统歌单恒置顶，不可被拖动、也不可被越过（to < 1 拒绝），保持「系统歌单在最前」不变量。
     * 语义同队列排序：removeAt(from) 后 add(to)。
     */
    fun movePlaylist(from: Int, to: Int): PlaylistOpResult {
        val kv = store ?: return PlaylistOpResult.NotFound
        return synchronized(lock) {
            val list = _playlists.value.toMutableList()
            if (from !in list.indices || to !in list.indices) return@synchronized PlaylistOpResult.NotFound
            if (list[from].isSystem) return@synchronized PlaylistOpResult.IsSystem
            if (to < 1) return@synchronized PlaylistOpResult.IsSystem
            val item = list.removeAt(from)
            list.add(to, item)
            _playlists.value = list
            persist(kv)
            PlaylistOpResult.Ok
        }
    }

    /** 歌单内曲目是否失效：本地曲文件被删（path 不存在）；在线曲恒不判失效（走断链重取） */
    fun isTrackInvalid(track: Track): Boolean {
        if (track.remoteUrl != null) return false
        if (track.path.isEmpty()) return false
        return !File(track.path).exists()
    }

    private fun playlist(id: String): Playlist? =
        _playlists.value.firstOrNull { it.id == id }

    private fun ensureFavorite(kv: MMKV) {
        if (_playlists.value.none { it.id == FAVORITES_ID }) {
            _playlists.value = listOf(
                Playlist(id = FAVORITES_ID, name = FAVORITES_NAME, isSystem = true),
            ) + _playlists.value
            persist(kv)
        }
    }

    /** 写路径唯一入口（须在 lock 内调用）：更新内存态 + 立即落盘，保证二者一致 */
    private fun setTracks(kv: MMKV, playlistId: String, tracks: List<Track>) {
        _playlists.value = _playlists.value.map {
            if (it.id == playlistId) it.copy(tracks = tracks) else it
        }
        persist(kv)
    }

    private fun persist(kv: MMKV) {
        kv.encode(KEY_PLAYLISTS, encodePlaylists(_playlists.value))
    }

    private fun encodePlaylists(list: List<Playlist>): String {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("isSystem", p.isSystem)
                    .put(
                        "tracks",
                        JSONArray().apply { p.tracks.forEach { put(TrackJson.toJson(it)) } },
                    ),
            )
        }
        return arr.toString()
    }

    private fun decodePlaylists(raw: String?): List<Playlist> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val tracksArr = o.optJSONArray("tracks")
                val tracks = buildList {
                    if (tracksArr != null) {
                        for (j in 0 until tracksArr.length()) {
                            val t = tracksArr.optJSONObject(j) ?: continue
                            TrackJson.fromJson(t)?.let { add(it) }
                        }
                    }
                }
                Playlist(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    isSystem = o.optBoolean("isSystem", false),
                    tracks = tracks,
                )
            }
        }.getOrDefault(emptyList())
    }
}
