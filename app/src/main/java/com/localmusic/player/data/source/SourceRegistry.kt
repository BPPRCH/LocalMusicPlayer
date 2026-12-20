package com.localmusic.player.data.source

import android.content.Context
import com.localmusic.player.data.source.js.MusicFreeEngine
import com.localmusic.player.data.source.js.MusicFreePluginSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

/** 按音源分组的一轮并行搜索结果；失败按源隔离（result.failure 携带原因） */
data class SourceSearchGroup(
    val source: InstalledSource,
    val songs: List<SourceSong>,
    val error: String?,
)

/** MusicFree 订阅源（plugins.json）中的单个插件条目 */
data class SubscriptionPlugin(
    val name: String,
    val url: String,
    val version: String,
)

/**
 * 音源注册表（T10）：导入 / 启停 / 删除 / 并行搜索。
 * 持久化：`installed_sources`（DataStore JSON 数组）；脚本内容存内部文件目录。
 * 并行搜索：所有启用且可搜索的源 async 并行，单源异常折叠进 [SourceSearchGroup.error]。
 */
object SourceRegistry {

    private val _sources = MutableStateFlow<List<InstalledSource>>(emptyList())
    val sources: StateFlow<List<InstalledSource>> = _sources.asStateFlow()

    private val onlineIdSeed = AtomicLong(-(System.currentTimeMillis() / 1000L))
    private var loaded = false

    private fun sourcesKey(context: Context) = "installed_sources"

    fun nextOnlineId(): Long = onlineIdSeed.decrementAndGet()

    /** 冷启动装载（Impl/VM 初始化调用一次） */
    suspend fun load(context: Context) {
        if (loaded) return
        val prefs = context.getSharedPreferences("source_store", Context.MODE_PRIVATE)
        val raw = prefs.getString(sourcesKey(context), null)
        _sources.value = raw?.let { decodeSources(it) } ?: emptyList()
        loaded = true
    }

    private fun persist(context: Context) {
        val prefs = context.getSharedPreferences("source_store", Context.MODE_PRIVATE)
        prefs.edit().putString(sourcesKey(context), encodeSources(_sources.value)).apply()
    }

    fun encodeSources(sources: List<InstalledSource>): String {
        val array = JSONArray()
        sources.forEach { s ->
            array.put(
                JSONObject()
                    .put("id", s.id)
                    .put("name", s.name)
                    .put("version", s.version)
                    .put("type", s.type.name)
                    .put("enabled", s.enabled)
                    .put("payload", s.payload)
                    .put("scriptFileName", s.scriptFileName ?: ""),
            )
        }
        return array.toString()
    }

    fun decodeSources(raw: String): List<InstalledSource> =
        runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                val type = runCatching { SourceType.valueOf(o.optString("type")) }
                    .getOrDefault(SourceType.SCRIPT_JS)
                InstalledSource(
                    id = o.optString("id"),
                    name = o.optString("name", "未命名音源"),
                    version = o.optString("version", "0.0"),
                    type = type,
                    enabled = o.optBoolean("enabled", false),
                    payload = o.optString("payload"),
                    scriptFileName = o.optString("scriptFileName").takeIf { it.isNotEmpty() },
                )
            }
        }.getOrDefault(emptyList())

    /**
     * 导入音源：按扩展名判定形态，失败给出分类原因（不静默、不崩溃）。
     * - .json：先做结构校验（JSON 合法 + api.search 声明），不合法抛“音源格式不正确：原因”；
     *   结构合法即导入（接口可达性属运行时问题，使用时报错）；
     * - .js：登记为 SCRIPT_JS（脚本已保存，QuickJS 引擎按计划接入），导入成功但标注暂不可用。
     */
    suspend fun import(context: Context, fileName: String, content: String): InstalledSource {
        val lower = fileName.lowercase()
        val isJs = lower.endsWith(".js")
        val isJson = lower.endsWith(".json")
        if (!isJs && !isJson) {
            throw IllegalArgumentException("仅支持 .json / .js 音源文件（收到：$fileName）")
        }
        if (content.isBlank()) {
            throw IllegalArgumentException("音源内容为空")
        }
        if (_sources.value.any { it.payload == content }) {
            throw IllegalStateException("该音源已导入过")
        }
        val id = UUID.randomUUID().toString()
        if (isJson) {
            // 结构校验（不联网）：JSON 合法性 + search 接口声明
            val source = JsonConfigSource(id, content)
            if (!source.isSearchable) {
                throw IllegalArgumentException("音源格式不正确：缺少 api.search 配置")
            }
            val installed = InstalledSource(
                id = id,
                name = source.name,
                version = source.version,
                type = SourceType.JSON_CONFIG,
                enabled = true,
                payload = content,
            )
            _sources.value = _sources.value + installed
            persist(context)
            return installed
        }
        // 脚本型：存内部文件 + 登记为 SCRIPT_JS（T14 起可执行，走 MusicFree 适配层）
        val scriptName = "source_$id.js"
        File(context.filesDir, scriptName).writeText(content)
        val provisional = InstalledSource(
            id = id,
            name = File(fileName).nameWithoutExtension,
            version = "script",
            type = SourceType.SCRIPT_JS,
            enabled = true,
            payload = fileName,
            scriptFileName = scriptName,
        )
        // 尝试加载脚本拿真实 platform/version；语法错误等不影响登记（运行时搜索时再报）
        val installed = runCatching {
            val src = MusicFreeEngine.loadScriptSource(context, provisional, content)
            provisional.copy(name = src.name, version = src.version)
        }.getOrDefault(provisional)
        _sources.value = _sources.value + installed
        persist(context)
        return installed
    }

    /** URL 导入：分类报错（URL 无效/网络异常/超时/HTTP 状态），下载内容后走同一导入管道 */
    suspend fun importFromUrl(context: Context, url: String): InstalledSource {
        val content = withContext(Dispatchers.IO) {
            try {
                downloadTextWithRetry(url)
            } catch (e: IllegalArgumentException) {
                throw e // URL 无效 / 网页直链：文案已明确，不二次包装
            } catch (e: Exception) {
                throw IllegalStateException("URL 导入失败：${e.message}", e)
            }
        }
        // 网页探测：粘贴的是网页地址（而非文件直链）时给出友好提示
        val trimmed = content.trimStart()
        if (trimmed.startsWith("<") || trimmed.startsWith("<!doctype", ignoreCase = true)) {
            throw IllegalArgumentException(
                "该地址返回的是网页而非音源文件，请使用文件直链（如 raw/原始文件地址）",
            )
        }
        val fileName = url.substringAfterLast('/').ifEmpty { "imported.json" }
        return import(context, fileName, content)
    }

    /**
     * 导入内置未混淆示例插件（bilibili，v0.3.0 干净 dist）：供混淆排查 / 真机验收用。
     * 若线上插件因被 obfuscator 混淆导致堆栈不可读，可用此内置版本对照验证播放链路。
     */
    suspend fun importBuiltinSample(context: Context): InstalledSource {
        val content = withContext(Dispatchers.IO) {
            context.assets.open("plugins/bilibili.js")
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
        }
        return import(context, "bilibili.js", content)
    }

    /**
     * 解析 MusicFree 订阅源（plugins.json）：下载并返回插件列表（name/url/version）。
     * 格式：{ "plugins": [ { "name", "url", "version" }, ... ] }
     */
    suspend fun fetchSubscription(url: String): List<SubscriptionPlugin> {
        val content = withContext(Dispatchers.IO) {
            try {
                downloadTextWithRetry(url)
            } catch (e: IllegalArgumentException) {
                throw e
            } catch (e: Exception) {
                throw IllegalStateException("订阅源下载失败：${e.message}", e)
            }
        }
        val plugins = runCatching { JSONObject(content).optJSONArray("plugins") }
            .getOrNull() ?: throw IllegalArgumentException("订阅源格式不正确：缺少 plugins 数组")
        val out = ArrayList<SubscriptionPlugin>(plugins.length())
        for (i in 0 until plugins.length()) {
            val p = plugins.optJSONObject(i) ?: continue
            val name = p.optString("name")
            val pluginUrl = p.optString("url")
            if (name.isEmpty() || pluginUrl.isEmpty()) continue
            out += SubscriptionPlugin(name, pluginUrl, p.optString("version"))
        }
        if (out.isEmpty()) throw IllegalArgumentException("订阅源为空或格式不正确")
        return out
    }

    /**
     * 下载文本：分类错误 + 失败重试 1 次（URL 无效不重试）。
     * 分类：URL 无效 / 无法解析主机 / 连接超时 / 连接被拒 / 服务器 HTTP 状态 / 明文被拦截 / 其他网络异常。
     * 实际网络请求由 [Http] 统一执行（含跨协议重定向跟随、浏览器 UA、gzip 解压）。
     */
    private fun downloadTextWithRetry(url: String): String {
        var lastError: Exception? = null
        repeat(2) { attempt ->
            try {
                return Http.getText(url)
            } catch (e: IllegalArgumentException) {
                throw e // URL 无效：不重试
            } catch (e: Exception) {
                lastError = e
                if (attempt == 1) throw e
            }
        }
        throw IllegalStateException("网络请求失败", lastError)
    }

    fun setEnabled(context: Context, id: String, enabled: Boolean) {
        _sources.value = _sources.value.map {
            if (it.id == id) it.copy(enabled = enabled) else it
        }
        persist(context)
    }

    fun delete(context: Context, id: String) {
        val target = _sources.value.find { it.id == id }
        target?.scriptFileName?.let { name -> File(context.filesDir, name).delete() }
        MusicFreeEngine.removePluginSource(id)
        _sources.value = _sources.value.filterNot { it.id == id }
        persist(context)
    }

    /**
     * 多音源并行搜索：启用的源（JSON 配置型 / MusicFree 脚本型）async 并行，
     * 单源失败折叠进 error，其他源结果不受影响。
     */
    suspend fun searchAll(context: Context, keyword: String): List<SourceSearchGroup> = coroutineScope {
        val enabled = _sources.value.filter { it.enabled }
        enabled.map { installed ->
            async {
                val group = runCatching {
                    when (installed.type) {
                        SourceType.JSON_CONFIG -> {
                            val source = JsonConfigSource(installed.id, installed.payload)
                            require(source.isSearchable) { "未声明 search 接口" }
                            source.search(keyword)
                        }
                        SourceType.SCRIPT_JS -> scriptSource(context, installed).search(keyword)
                    }
                }
                SourceSearchGroup(
                    source = installed,
                    songs = group.getOrElse { emptyList() },
                    error = group.exceptionOrNull()?.message,
                )
            }
        }.awaitAll()
    }

    /** 取播放地址 + 防盗链请求头：定位到对应音源实例（搜索结果点击后调用）；12.19V5 起支持指定音质档位（null=自动） */
    suspend fun resolvePlayUrl(
        context: Context,
        sourceId: String,
        song: SourceSong,
        quality: String? = null,
    ): ResolvedMedia {
        load(context)
        val installed = _sources.value.find { it.id == sourceId }
            ?: throw IllegalStateException("音源已被删除")
        return when (installed.type) {
            SourceType.JSON_CONFIG -> JsonConfigSource(installed.id, installed.payload).resolvePlayUrl(song, quality)
            SourceType.SCRIPT_JS -> scriptSource(context, installed).resolvePlayUrl(song, quality)
        }
    }

    /** 取歌词（可空） */
    suspend fun resolveLyric(context: Context, sourceId: String, song: SourceSong): String? {
        val installed = _sources.value.find { it.id == sourceId } ?: return null
        return runCatching {
            when (installed.type) {
                SourceType.JSON_CONFIG -> JsonConfigSource(installed.id, installed.payload).resolveLyric(song)
                SourceType.SCRIPT_JS -> scriptSource(context, installed).resolveLyric(song)
            }
        }.getOrNull()
    }

    /** 取（或加载）脚本型音源的适配层实例；脚本缺失/加载失败抛分类异常 */
    private suspend fun scriptSource(context: Context, installed: InstalledSource): MusicFreePluginSource {
        MusicFreeEngine.getPluginSource(installed.id)?.let { return it }
        val scriptName = installed.scriptFileName ?: throw IllegalStateException("脚本文件缺失")
        val file = File(context.filesDir, scriptName)
        if (!file.exists()) throw IllegalStateException("脚本文件已删除，请重新导入")
        return MusicFreeEngine.loadScriptSource(context, installed, file.readText())
    }
}
