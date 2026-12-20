package com.localmusic.player.data.audio

import android.content.Context
import android.media.audiofx.Equalizer
import com.localmusic.player.data.local.AppPreferences
import com.localmusic.player.util.DebugLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 均衡器管理（T7 基础 + T8 自定义 1/2）。
 * - 绑定 ExoPlayer 的 audioSessionId，应用 5 段预设增益；
 * - 自定义 1/2：内存编辑态（实时生效）+ DataStore 持久化（重启恢复）；
 * - 生命周期：Impl 监听 onAudioSessionIdChanged → attach（重绑定后重新应用当前预设/自定义）。
 */
object EqualizerManager {

    const val PRESET_OFF = AppPreferences.DEFAULT_EQ_PRESET

    val PRESETS = listOf("关闭", "流行", "摇滚", "爵士", "古典", "人声", "自定义1", "自定义2")

    const val SLOT_CUSTOM_1 = "自定义1"
    const val SLOT_CUSTOM_2 = "自定义2"
    val CUSTOM_SLOTS = listOf(SLOT_CUSTOM_1, SLOT_CUSTOM_2)

    private var equalizer: Equalizer? = null

    private val _presetName = MutableStateFlow(PRESET_OFF)
    val presetName: StateFlow<String> = _presetName.asStateFlow()

    /** 自定义槽位的频段增益（slot → gains），DataStore 装载后常驻内存 */
    private val _customBands = MutableStateFlow<Map<String, IntArray>>(emptyMap())
    val customBands: StateFlow<Map<String, IntArray>> = _customBands.asStateFlow()

    /** 各频段中心频率（Hz），attach 时从设备读取，编辑界面展示用 */
    var centerFreqsHz: IntArray = IntArray(0)
        private set

    /** 设备频段范围（millibels），编辑界面滑块边界用 */
    var bandLevelRange: IntArray = intArrayOf(-1500, 1500)
        private set

    /** 绑定 audio session；重绑定后重新应用当前预设（含自定义槽位），切歌/重建不丢音效 */
    fun attach(sessionId: Int, savedPreset: String) {
        release()
        if (sessionId <= 0) return
        // 12.20V3：初始化失败留痕（真机排查用）——原实现静默 return，界面只显示「均衡器尚未就绪」无法定位
        val eq = runCatching { Equalizer(0, sessionId) }
            .onFailure { DebugLog.warn("EqualizerManager", "Equalizer 初始化失败 session=$sessionId：${it.message}") }
            .getOrNull() ?: return
        equalizer = eq
        runCatching {
            bandLevelRange = IntArray(2) { eq.bandLevelRange[it].toInt() }
            centerFreqsHz = IntArray(eq.numberOfBands.toInt()) { band ->
                eq.getCenterFreq(band.toShort()) / 1000   // milliHz → Hz
            }
        }
        _presetName.value = savedPreset
        applyPreset(savedPreset)
    }

    fun release() {
        equalizer?.let { eq ->
            runCatching {
                eq.enabled = false
                eq.release()
            }
        }
        equalizer = null
    }

    /** 切换预设，立即生效；「关闭」仅停用效果器；自定义槽位应用内存中的频段值 */
    fun applyPreset(name: String) {
        _presetName.value = name
        val eq = equalizer ?: return
        runCatching {
            if (name == PRESET_OFF) {
                eq.enabled = false
                return
            }
            eq.enabled = true
            val gains = gainsFor(name, eq.numberOfBands.toInt())
            val lower = bandLevelRange[0]
            val upper = bandLevelRange[1]
            for (band in 0 until eq.numberOfBands.toInt()) {
                val level = gains.getOrElse(band) { 0 }.coerceIn(lower, upper)
                eq.setBandLevel(band.toShort(), level.toShort())
            }
        }
    }

    /** 进入自定义编辑：已存数据优先；首次编辑以当前实时 band levels 为起点（保持听感） */
    fun beginCustomEdit(slot: String, bandCount: Int): IntArray {
        val existing = _customBands.value[slot]
        if (existing != null) return existing
        val eq = equalizer
        val starting = if (eq != null) {
            IntArray(bandCount) { b -> eq.getBandLevel(b.toShort()).toInt() }
        } else {
            IntArray(bandCount)
        }
        _customBands.value = _customBands.value + (slot to starting)
        return starting
    }

    /**
     * 编辑中逐段调节：立即 setBandLevel 生效。
     * 12.20V3（清单14）：槽位尚无数据时自动初始化（原实现 `?: return` 导致自定义 1/2 首次进编辑
     * 拖滑块完全没反应，必须点一次「重置」才能用）。
     */
    fun setCustomBand(slot: String, band: Int, level: Int) {
        if (band < 0) return
        val current = _customBands.value[slot]
            ?: IntArray(centerFreqsHz.size.coerceAtLeast(band + 1))
        if (band !in current.indices) return
        val updated = current.copyOf().also { it[band] = level }
        _customBands.value = _customBands.value + (slot to updated)
        equalizer?.setBandLevel(band.toShort(), level.toShort())
    }

    /** 重置为平直曲线（全 0），实时生效 */
    fun resetCustom(slot: String, bandCount: Int) {
        val flat = IntArray(bandCount)
        _customBands.value = _customBands.value + (slot to flat)
        flat.forEachIndexed { band, level ->
            equalizer?.setBandLevel(band.toShort(), level.toShort())
        }
    }

    /** 编辑退出自动保存（DataStore，重启恢复） */
    suspend fun saveCustom(context: Context, slot: String) {
        val bands = _customBands.value[slot] ?: return
        AppPreferences.saveCustomBands(context, slot, bands)
    }

    /** 冷启动装载自定义槽位数据（Impl 恢复流程调用，随后 reapplyCurrent） */
    suspend fun loadCustomPresets(context: Context) {
        val loaded = buildMap {
            CUSTOM_SLOTS.forEach { slot ->
                AppPreferences.loadCustomBands(context, slot)?.let { put(slot, it) }
            }
        }
        _customBands.value = loaded
    }

    /** 重新应用当前预设（自定义数据装载完成 / session 重绑定后调用） */
    fun reapplyCurrent() {
        applyPreset(_presetName.value)
    }

    private fun gainsFor(name: String, bandCount: Int): IntArray {
        val base: IntArray = when (name) {
            "流行" -> intArrayOf(300, 0, -100, 200, 400)
            "摇滚" -> intArrayOf(500, -200, 0, 300, 500)
            "爵士" -> intArrayOf(400, -100, 100, 300, 400)
            "古典" -> intArrayOf(400, 0, -100, 0, 400)
            "人声" -> intArrayOf(-300, 100, 400, 300, -100)
            SLOT_CUSTOM_1, SLOT_CUSTOM_2 -> _customBands.value[name] ?: IntArray(bandCount)
            else -> IntArray(bandCount)
        }
        // 设备 band 数多于预设定义时，超出部分补 0；少于则按序截取
        return IntArray(bandCount) { i -> base.getOrElse(i) { 0 } }
    }
}

