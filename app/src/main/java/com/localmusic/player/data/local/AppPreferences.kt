package com.localmusic.player.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.localmusic.player.model.Track
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.playerDataStore by preferencesDataStore(name = "player_prefs")

/**
 * 播放持久化（T7）：Preferences DataStore。
 * - 保存：队列顺序（序列化 Track 列表）、上次曲目/位置、播放模式、EQ 预设
 * - 读取：Flow 响应式 + 一次性快照（冷启动恢复）
 * 序列化格式见 [QueueSerializer]，字段分隔 \u0001、条目分隔 \u0002（媒体元数据不含控制字符）。
 */
object AppPreferences {

    private val KEY_QUEUE = stringPreferencesKey("last_queue")
    private val KEY_LAST_INDEX = intPreferencesKey("last_index")
    private val KEY_LAST_POSITION = longPreferencesKey("last_position_ms")
    private val KEY_REPEAT_MODE = intPreferencesKey("repeat_mode")
    private val KEY_SHUFFLE = booleanPreferencesKey("shuffle")
    private val KEY_EQ_PRESET = stringPreferencesKey("eq_preset")

    data class PersistedPlayback(
        val queue: List<Track> = emptyList(),
        val startIndex: Int = 0,
        val positionMs: Long = 0L,
        val repeatMode: Int = 0,
        val shuffleOn: Boolean = false,
    )

    fun queueFlow(context: Context): Flow<PersistedPlayback> =
        context.playerDataStore.data.map { prefs ->
            val tracks = QueueSerializer.decode(prefs[KEY_QUEUE].orEmpty())
            PersistedPlayback(
                queue = tracks,
                startIndex = prefs[KEY_LAST_INDEX] ?: 0,
                positionMs = prefs[KEY_LAST_POSITION] ?: 0L,
                repeatMode = prefs[KEY_REPEAT_MODE] ?: 0,
                shuffleOn = prefs[KEY_SHUFFLE] ?: false,
            )
        }

    suspend fun savePlayback(
        context: Context,
        tracks: List<Track>,
        currentIndex: Int,
        positionMs: Long,
        repeatMode: Int,
        shuffleOn: Boolean,
    ) {
        context.playerDataStore.edit { prefs ->
            prefs[KEY_QUEUE] = QueueSerializer.encode(tracks)
            prefs[KEY_LAST_INDEX] = currentIndex
            prefs[KEY_LAST_POSITION] = positionMs
            prefs[KEY_REPEAT_MODE] = repeatMode
            prefs[KEY_SHUFFLE] = shuffleOn
        }
    }

    suspend fun loadPlaybackOnce(context: Context): PersistedPlayback =
        queueFlow(context).first()

    const val DEFAULT_EQ_PRESET = "关闭"

    fun eqPresetFlow(context: Context): Flow<String> =
        context.playerDataStore.data.map { prefs -> prefs[KEY_EQ_PRESET] ?: DEFAULT_EQ_PRESET }

    suspend fun saveEqPreset(context: Context, name: String) {
        context.playerDataStore.edit { prefs -> prefs[KEY_EQ_PRESET] = name }
    }

    // T8 自定义 1/2 频段数据（逗号分隔 millibels）
    private fun customKey(slot: String) =
        stringPreferencesKey("eq_custom_" + if (slot == "自定义2") "2" else "1")

    suspend fun saveCustomBands(context: Context, slot: String, gains: IntArray) {
        context.playerDataStore.edit { prefs ->
            prefs[customKey(slot)] = gains.joinToString(",")
        }
    }

    suspend fun loadCustomBands(context: Context, slot: String): IntArray? =
        context.playerDataStore.data.map { prefs ->
            prefs[customKey(slot)]?.split(",")?.mapNotNull { part -> part.toIntOrNull() }?.toIntArray()
        }.first()

    // T10 搜索模式记忆（local / online）
    const val SEARCH_MODE_LOCAL = "local"
    const val SEARCH_MODE_ONLINE = "online"

    suspend fun saveSearchMode(context: Context, mode: String) {
        context.playerDataStore.edit { prefs -> prefs[searchModeKey] = mode }
    }

    suspend fun loadSearchModeOnce(context: Context): String =
        context.playerDataStore.data.map { prefs -> prefs[searchModeKey] ?: SEARCH_MODE_LOCAL }.first()

    private val searchModeKey = stringPreferencesKey("search_mode")

    // T12 自动补全封面/歌词开关（默认关：联网需用户显式开启）
    private val enrichKey = booleanPreferencesKey("enrich_enabled")

    fun enrichEnabledFlow(context: Context): Flow<Boolean> =
        context.playerDataStore.data.map { prefs -> prefs[enrichKey] ?: false }

    suspend fun enrichEnabledOnce(context: Context): Boolean =
        enrichEnabledFlow(context).first()

    suspend fun saveEnrichEnabled(context: Context, enabled: Boolean) {
        context.playerDataStore.edit { prefs -> prefs[enrichKey] = enabled }
    }

    // T18 播放成功率本地统计（持久化：成功/失败计数，日志页展示）
    private val KEY_PLAY_SUCCESS = intPreferencesKey("play_success")
    private val KEY_PLAY_FAIL = intPreferencesKey("play_fail")

    data class PlayStats(val success: Int, val fail: Int) {
        val total: Int get() = success + fail
        val successRatePercent: Int get() = if (total == 0) 100 else success * 100 / total
    }

    fun playStatsFlow(context: Context): Flow<PlayStats> =
        context.playerDataStore.data.map { prefs ->
            PlayStats(
                success = prefs[KEY_PLAY_SUCCESS] ?: 0,
                fail = prefs[KEY_PLAY_FAIL] ?: 0,
            )
        }

    suspend fun recordPlaySuccess(context: Context) {
        context.playerDataStore.edit { prefs ->
            prefs[KEY_PLAY_SUCCESS] = (prefs[KEY_PLAY_SUCCESS] ?: 0) + 1
        }
    }

    suspend fun recordPlayFailure(context: Context) {
        context.playerDataStore.edit { prefs ->
            prefs[KEY_PLAY_FAIL] = (prefs[KEY_PLAY_FAIL] ?: 0) + 1
        }
    }

    // 12.20V3（清单11）：后台播放开关（默认开；关闭后应用退到后台/锁屏自动暂停）
    private val backgroundPlayKey = booleanPreferencesKey("background_play")

    fun backgroundPlayFlow(context: Context): Flow<Boolean> =
        context.playerDataStore.data.map { prefs -> prefs[backgroundPlayKey] ?: true }

    suspend fun saveBackgroundPlay(context: Context, enabled: Boolean) {
        context.playerDataStore.edit { prefs -> prefs[backgroundPlayKey] = enabled }
    }
}
