package com.localmusic.player.data.local

import android.Manifest
import android.database.ContentObserver
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.localmusic.player.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/**
 * MediaStore 索引数据源（M1 技术设计文档 §3）。不引 Room（决策 D1），结果驻内存。
 *
 * 对外唯一数据出口：[observeAllTracks] 冷流 ——
 * - collect 时注册 ContentObserver 并触发一次全量查询；
 * - MediaStore 变更经 500ms 防抖后全量重查（量级预估与权衡见 T2 交付说明）；
 * - 取消 collect 时注销 observer，无泄漏；
 * - 全量查询在 IO 线程执行（flowOn）；
 * - 未授权时发出空列表，不抛异常（崩溃零容忍，Denied 态由 ViewModel 区分展示）。
 *
 * 首次查询同样经过防抖通道（统一实现，代价固定 +500ms；冷启动验收预算 2s 内足够）。
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class MediaStoreDataSource(private val context: Context) {

    fun observeAllTracks(): Flow<List<Track>> =
        callbackFlow {
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean, uri: Uri?) {
                    trySend(Unit)
                }
            }
            registerObservers(observer)
            trySend(Unit)
            awaitClose { context.contentResolver.unregisterContentObserver(observer) }
        }
            .debounce(DEBOUNCE_MS)
            .map { queryAllTracks() }
            .flowOn(Dispatchers.IO)

    /**
     * 分版本注册（Hugo 指定注意点）：API 29+ 按 [MediaStore.getExternalVolumeNames]
     * 逐卷注册分卷 collection URI；API 26-28 无分卷概念，只注册 EXTERNAL_CONTENT_URI，
     * 不在低版本注册不存在的 Uri（会导致永远收不到变更）。
     */
    private fun registerObservers(observer: ContentObserver) {
        val resolver = context.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.getExternalVolumeNames(context).forEach { volume ->
                resolver.registerContentObserver(
                    MediaStore.Audio.Media.getContentUri(volume),
                    /* notifyForDescendants = */ true,
                    observer,
                )
            }
        } else {
            resolver.registerContentObserver(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                /* notifyForDescendants = */ true,
                observer,
            )
        }
    }

    /** 全量查询：过滤 is_music=1 且时长 >10s（排除铃声），TITLE_KEY 系统拼音序。
     *  多艺人列说明：公共 SDK 无 ARTISTS 常量（Media/AudioColumns 均无），不做字面量硬查
     *  （无此列设备会抛 IllegalArgumentException）；Track.artists 恒 null，见 Track 注释 */
    private fun queryAllTracks(): List<Track> {
        if (!hasAudioPermission(context)) return emptyList()
        val resolver = context.contentResolver
        val rows = ArrayList<Row>()
        for (uri in collectionUris()) {
            resolver.query(uri, BASE_PROJECTION, SELECTION, /* selectionArgs = */ null, SORT_ORDER)
                ?.use { cursor -> rows.addAll(cursor.readRows()) }
        }
        // 多卷并集后统一按 TITLE_KEY 重排（单卷时 SQL 已排，此处幂等）
        return rows.sortedWith(compareBy { it.titleKey }).map { it.track }
    }

    private fun collectionUris(): List<Uri> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.getExternalVolumeNames(context)
                .map { MediaStore.Audio.Media.getContentUri(it) }
        } else {
            listOf(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)
        }

    private fun Cursor.readRows(): List<Row> {
        val cId = getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
        val cTitle = getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
        val cTitleKey = getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE_KEY)
        val cArtist = getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
        val cArtistId = getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST_ID)
        val cAlbum = getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
        val cAlbumId = getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
        val cDuration = getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
        val cData = getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
        val cSize = getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
        val cBitrate = getColumnIndexOrThrow(MediaStore.Audio.Media.BITRATE)
        val cYear = getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
        val cTrack = getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
        val cModified = getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)

        val rows = ArrayList<Row>(count)
        while (moveToNext()) {
            val bitrateKbps = if (isNull(cBitrate)) null else getInt(cBitrate) / 1000 // bps -> kbps
            val year = if (isNull(cYear)) null else getInt(cYear)
            val trackNo = if (isNull(cTrack)) null else getInt(cTrack)
            rows += Row(
                track = Track(
                    id = getLong(cId),
                    title = getString(cTitle).orEmpty(),
                    artist = getString(cArtist).orEmpty(),
                    artistId = getLong(cArtistId),
                    album = getString(cAlbum).orEmpty(),
                    albumId = getLong(cAlbumId),
                    durationMs = getLong(cDuration),
                    path = getString(cData).orEmpty(),
                    sizeBytes = getLong(cSize),
                    bitrateKbps = bitrateKbps,
                    year = year,
                    trackNo = trackNo,
                    dateModifiedSec = getLong(cModified),
                    artists = null,   // 公共 SDK 无多艺人列，恒 null；\u0000 拆分逻辑在 TrackGrouper 预留
                ),
                titleKey = getString(cTitleKey).orEmpty(),
            )
        }
        return rows
    }

    /** 行中转：携带 TITLE_KEY 供多卷并集后的内存排序，不外泄 */
    private data class Row(val track: Track, val titleKey: String)

    companion object {

        private const val DEBOUNCE_MS = 500L
        private const val MIN_DURATION_MS = 10_000L

        /** M1 文档 §3.1 projection：含本地化排序键 TITLE_KEY；不含采样率/位深（决策 D6） */
        private val BASE_PROJECTION = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.TITLE_KEY,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ARTIST_ID,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.BITRATE,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.DATE_MODIFIED,
        )

        private val SELECTION =
            "${MediaStore.Audio.Media.IS_MUSIC}=1 AND ${MediaStore.Audio.Media.DURATION}>$MIN_DURATION_MS"

        private const val SORT_ORDER = "${MediaStore.Audio.Media.TITLE_KEY} ASC"

        /**
         * 分版本权限判定：API 33+ 检查 READ_MEDIA_AUDIO，API 26-32 检查
         * READ_EXTERNAL_STORAGE。调用方拿 false 时走 Denied 空态，不请求不崩溃。
         */
        fun hasAudioPermission(context: Context): Boolean {
            val permission =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Manifest.permission.READ_MEDIA_AUDIO
                } else {
                    Manifest.permission.READ_EXTERNAL_STORAGE
                }
            return ContextCompat.checkSelfPermission(context, permission) ==
                PackageManager.PERMISSION_GRANTED
        }
    }
}
