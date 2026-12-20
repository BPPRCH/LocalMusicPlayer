package com.localmusic.player.data.source.js

import android.content.Context
import android.util.Log
import com.localmusic.player.data.source.InstalledSource
import com.localmusic.player.util.DebugLog
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * MusicFree 引擎门面（T14）：持有全局唯一的 [MusicFreeRuntime] 与「已加载脚本源」实例缓存。
 *
 * bundle（axios/cheerio 等 npm 包）读自 assets 并缓存，仅首次初始化时加载一次。
 */
object MusicFreeEngine {

    private var runtime: MusicFreeRuntime? = null
    private var bundleCache: String? = null
    private val pluginSources = ConcurrentHashMap<String, MusicFreePluginSource>()

    @Synchronized
    private fun ensureRuntime(context: Context): MusicFreeRuntime {
        runtime?.let { return it }
        val bundle = bundleCache ?: context.assets
            .open("musicfree-runtime.js")
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
            .also { bundleCache = it }
        return MusicFreeRuntime { bundle }.also { runtime = it }
    }

    /**
     * 加载脚本插件：执行 CommonJS 取 module.exports，登记为可调用的 [MusicFreePluginSource]。
     */
    suspend fun loadScriptSource(
        context: Context,
        installed: InstalledSource,
        script: String,
    ): MusicFreePluginSource {
        val rt = ensureRuntime(context)
        val infoJson = rt.loadPlugin(installed.id, script)
        val info = runCatching { JSONObject(infoJson) }.getOrNull()
        val name = info?.optString("platform")?.takeIf { it.isNotEmpty() } ?: installed.name
        val version = info?.optString("version")?.takeIf { it.isNotEmpty() } ?: installed.version
        // T15 诊断：确认导出函数是否从 module.exports 正确取出
        Log.d(
            TAG,
            "[loadScriptSource] id=${installed.id} platform=$name version=$version " +
                "hasSearch=${info?.optBoolean("hasSearch")} " +
                "hasGetMediaSource=${info?.optBoolean("hasGetMediaSource")} " +
                "hasGetLyric=${info?.optBoolean("hasGetLyric")}",
        )
        DebugLog.info(
            TAG,
            "插件加载成功 platform=$name version=$version " +
                "hasSearch=${info?.optBoolean("hasSearch")} " +
                "hasGetMediaSource=${info?.optBoolean("hasGetMediaSource")} " +
                "hasGetLyric=${info?.optBoolean("hasGetLyric")}",
        )
        val source = MusicFreePluginSource(rt, installed.id, name, version)
        pluginSources[installed.id] = source
        return source
    }

    fun getPluginSource(sourceId: String): MusicFreePluginSource? = pluginSources[sourceId]

    fun removePluginSource(sourceId: String) {
        pluginSources.remove(sourceId)
    }

    private const val TAG = "MusicFreeEngine"
}
