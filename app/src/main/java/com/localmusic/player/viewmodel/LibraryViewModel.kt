package com.localmusic.player.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.localmusic.player.data.enrich.MetadataEnricher
import com.localmusic.player.data.local.MediaStoreDataSource
import com.localmusic.player.data.local.TrackGrouper
import com.localmusic.player.model.AlbumGroup
import com.localmusic.player.model.ArtistGroup
import com.localmusic.player.model.FolderGroup
import com.localmusic.player.model.Track
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 本地 Tab 三视图切换（M1 文档 §5.2）；M2 的搜索 Tab 在 UI 层追加，不影响此枚举 */
enum class LibraryView { ALBUM, ARTIST, FOLDER }

/**
 * 媒体库状态：
 * - [LibraryStatus.DENIED]：未授权（UI 据此展示授权引导卡片，M1 文档 §3.3）
 * - [LibraryStatus.EMPTY]：已授权但 MediaStore 无满足条件的音频
 */
enum class LibraryStatus { LOADING, READY, EMPTY, DENIED }

/**
 * 本地媒体库 UI 状态。分组算法在 TrackGrouper（data 层纯函数），
 * 本类只做状态包装。
 * 分页决策：不引 Paging3 —— LazyColumn 惰性组合覆盖千~万首渲染；
 * 全量列表驻内存，量级预估见 T2 交付说明。
 */
data class LibraryUiState(
    val status: LibraryStatus = LibraryStatus.LOADING,
    val tracks: List<Track> = emptyList(),
    val albums: List<AlbumGroup> = emptyList(),
    val artists: List<ArtistGroup> = emptyList(),
    val folders: List<FolderGroup> = emptyList(),
    val selectedView: LibraryView = LibraryView.ALBUM,
)

/**
 * 本地媒体库 ViewModel（M1 文档 §3.3）。
 * T2 只做索引状态层；播放入口（playTracks）在 T3 经 PlayerRepository 接入，本类不碰播放。
 */
class LibraryViewModel(application: Application) : AndroidViewModel(application) {

    private val dataSource = MediaStoreDataSource(application)

    private val _uiState = MutableStateFlow(LibraryUiState())
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    private var observeJob: Job? = null

    init {
        refresh()
    }

    /**
     * 重建数据流：权限状态变化（用户从系统设置授权后返回）时由 UI 在 onResume 调用。
     * cancel 旧 collect 会触发 DataSource 的 awaitClose 注销旧 observer，无泄漏。
     */
    fun refresh() {
        observeJob?.cancel()
        observeJob = viewModelScope.launch {
            dataSource.observeAllTracks().collect { tracks ->
                val denied = !MediaStoreDataSource.hasAudioPermission(getApplication())
                _uiState.update { current ->
                    if (denied) {
                        current.copy(
                            status = LibraryStatus.DENIED,
                            tracks = emptyList(),
                            albums = emptyList(),
                            artists = emptyList(),
                            folders = emptyList(),
                        )
                    } else {
                        current.copy(
                            status = if (tracks.isEmpty()) LibraryStatus.EMPTY else LibraryStatus.READY,
                            tracks = tracks,
                            albums = TrackGrouper.byAlbum(tracks),
                            artists = TrackGrouper.byArtist(tracks),
                            folders = TrackGrouper.byFolder(tracks),
                        )
                    }
                }
                // T12 自动补全封面/歌词（设置开关默认关；single-flight，失败静默跳过）
                if (!denied && tracks.isNotEmpty()) {
                    MetadataEnricher.enqueue(getApplication(), tracks)
                }
            }
        }
    }

    fun selectView(view: LibraryView) {
        _uiState.update { it.copy(selectedView = view) }
    }
}
