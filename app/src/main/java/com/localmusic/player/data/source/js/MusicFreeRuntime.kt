package com.localmusic.player.data.source.js

import android.util.Base64
import android.util.Log
import com.localmusic.player.data.source.Http
import com.localmusic.player.util.DebugLog
import com.localmusic.player.util.ErrorCodes
import com.localmusic.player.util.PluginErrorException
import com.whl.quickjs.android.QuickJSLoader
import com.whl.quickjs.wrapper.JSCallFunction
import com.whl.quickjs.wrapper.QuickJSContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * MusicFree 插件运行时（T14）：QuickJS 引擎 + CommonJS 沙箱 + fetch 桥接。
 *
 * 技术要点（均已对 wrapper 3.2.3 源码核验）：
 * - 单线程 executor 串行执行所有 QuickJS 操作（QuickJSContext 要求同线程）；
 * - wrapper 的 evaluate 会跑完 microtask（executePendingJobLoop），但不等 macrotask；
 * - 因此 fetch 桥接做成「同步阻塞」的 Java 函数：async 插件函数的 await 链在单次
 *   evaluate 内完整执行完，结果经全局变量 `__result` / `__error` 回传。
 *
 * 沙箱注入：require（从打包 bundle 取包）/ fetch / btoa / atob / env / process /
 * setTimeout（简化）/ console / CommonJS loader（__loadPlugin）/ 调用器（__callPlugin）。
 */
class MusicFreeRuntime(private val bundleProvider: () -> String) {

    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "musicfree-js") }
    private val dispatcher: CoroutineDispatcher = executor.asCoroutineDispatcher()
    private val initialized = AtomicBoolean(false)

    @Volatile
    private var context: QuickJSContext? = null

    /** 加载插件脚本（CommonJS 执行取 module.exports），返回 {platform,version} JSON 字符串 */
    suspend fun loadPlugin(id: String, script: String): String = withContext(dispatcher) {
        val ctx = ensureInit()
        // T15.2 诊断：注入（evaluate）前打印脚本长度 + 前后 200 字符，确认代码完整、无截断/编码/转义问题；
        // 并检测 obfuscator 混淆（_0x 十六进制变量名）——混淆堆栈不可读时给出明确提示。
        val head = script.take(200)
        val tail = script.takeLast(200)
        Log.d(TAG, "[loadPlugin] id=$id script.length=${script.length}")
        Log.d(TAG, "[loadPlugin] head(${head.length})=$head")
        Log.d(TAG, "[loadPlugin] tail(${tail.length})=$tail")
        DebugLog.info(TAG, "加载插件 id=$id 脚本长度=${script.length}")
        DebugLog.info(TAG, "脚本前200字符：$head")
        DebugLog.info(TAG, "脚本后200字符：$tail")
        if (Regex("_0x[0-9a-fA-F]{4,}").containsMatchIn(script)) {
            val warn = "⚠ 此插件疑似经 obfuscator 混淆（含 _0x 十六进制变量名），错误堆栈将不可读，建议换未混淆源码"
            Log.w(TAG, "[loadPlugin] $warn")
            DebugLog.warn(TAG, warn)
        }
        val js = "__loadPlugin(${JSONObject.quote(id)}, ${JSONObject.quote(script)})"
        runCatching { ctx.evaluate(js) as? String ?: "{}" }
            .getOrElse { e ->
                DebugLog.error(TAG, ErrorCodes.SCRIPT_LOAD_FAILED, "插件脚本加载失败：${e.message}")
                throw PluginErrorException(ErrorCodes.SCRIPT_LOAD_FAILED, "插件脚本加载失败：${e.message}", cause = e)
            }
    }

    /**
     * 调用插件方法，返回结果 JSON 字符串（插件返回 null/undefined 时为 "null"）。
     * 失败抛 IllegalStateException（含 JS 侧错误信息）。
     */
    suspend fun call(id: String, method: String, argsJson: String): String? = withContext(dispatcher) {
        val ctx = ensureInit()
        val js = "__callPlugin(${JSONObject.quote(id)}, ${JSONObject.quote(method)}, ${JSONObject.quote(argsJson)})"
        Log.d(TAG, "[call] method=$method args=$argsJson")
        DebugLog.info(TAG, "调用 $method，入参=${argsJson.take(300)}")
        // T15：区分「evaluate 抛异常」与「__error 被设置」两条失败路径，各打完整堆栈
        val evalThrowable = runCatching { ctx.evaluate(js) }.exceptionOrNull()
        if (evalThrowable != null) {
            val msg = "插件执行失败(evaluate)：${evalThrowable.message}"
            Log.e(TAG, "[call] evaluate 抛异常 method=$method：${evalThrowable.message}", evalThrowable)
            DebugLog.error(TAG, ErrorCodes.PLUGIN_EXEC_FAILED, "$method：$msg")
            throw PluginErrorException(ErrorCodes.PLUGIN_EXEC_FAILED, msg, cause = evalThrowable)
        }
        val global = ctx.getGlobalObject()
        val error = global.getProperty("__error") as? String
        val result = global.getProperty("__result") as? String
        if (error != null) {
            val firstLine = error.substringBefore('\n').trim()
            Log.e(TAG, "[call] method=$method error=$error")
            DebugLog.error(TAG, ErrorCodes.PLUGIN_EXEC_FAILED, "$method 执行失败：$error")
            throw PluginErrorException(
                ErrorCodes.PLUGIN_EXEC_FAILED,
                firstLine.ifBlank { "插件执行失败" },
                jsStack = error,
            )
        }
        Log.d(TAG, "[call] method=$method result=$result")
        DebugLog.info(TAG, "$method 返回：${result?.take(300) ?: "null"}")
        result
    }

    /** 销毁运行时（释放 QuickJS 资源） */
    suspend fun release() {
        withContext(dispatcher) {
            context?.destroy()
            context = null
        }
        executor.shutdown()
    }

    private fun ensureInit(): QuickJSContext {
        context?.let { return it }
        if (!initialized.compareAndSet(false, true)) {
            return context ?: throw IllegalStateException("运行时初始化失败")
        }
        val ctx = createContext()
        context = ctx
        return ctx
    }

    private fun createContext(): QuickJSContext {
        QuickJSLoader.init()
        val ctx = QuickJSContext.create()
        ctx.setConsole(object : QuickJSContext.Console {
            override fun log(info: String) { Log.d(TAG, info) }
            override fun info(info: String) { Log.i(TAG, info) }
            override fun warn(info: String) { Log.w(TAG, info) }
            override fun error(info: String) { Log.e(TAG, info) }
        })
        val global = ctx.getGlobalObject()
        global.setProperty("__nativeFetchSync", JSCallFunction { a -> nativeFetchSync(a) })
        global.setProperty("__nativeBtoa", JSCallFunction { a ->
            val s = a.getOrNull(0) as? String ?: ""
            Base64.encodeToString(s.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        })
        global.setProperty("__nativeAtob", JSCallFunction { a ->
            val s = a.getOrNull(0) as? String ?: ""
            runCatching {
                String(Base64.decode(s, Base64.DEFAULT), Charsets.UTF_8)
            }.getOrDefault("")
        })
        // 1) 注入基础全局（btoa/atob/Buffer 兜底）——必须在 bundle 加载前：
        //    cheerio 的 entities 模块在模块初始化时就用 atob 解码 HTML 实体数据
        ctx.evaluate(BASE_GLOBALS_JS)
        // 2) 加载打包好的 npm bundle（axios/cheerio/crypto-js/dayjs/qs/he/big-integer）
        ctx.evaluate(bundleProvider())
        // 3) 注入 require/fetch/env/axios adapter/__loadPlugin/__callPlugin
        ctx.evaluate(RUNTIME_JS)
        return ctx
    }

    /** fetch 桥接：同步阻塞 HTTP，返回 {status,headers,body} 或 {error} 的 JSON 字符串 */
    private fun nativeFetchSync(args: Array<out Any?>): String {
        val url = args.getOrNull(0) as? String ?: return err("url 参数缺失")
        val method = args.getOrNull(1) as? String ?: "GET"
        val headersJson = args.getOrNull(2) as? String ?: "{}"
        val body = args.getOrNull(3) as? String
        val timeout = (args.getOrNull(4) as? Number)?.toInt() ?: 20_000
        return try {
            val headers = HashMap<String, String>()
            runCatching {
                val obj = JSONObject(headersJson)
                obj.keys().forEach { k -> headers[k] = obj.optString(k) }
            }
            val resp = Http.fetch(url, method, headers, body, timeout)
            JSONObject()
                .put("status", resp.status)
                .put("headers", JSONObject(resp.headers))
                .put("body", resp.body)
                .toString()
        } catch (e: Exception) {
            err(e.message ?: "网络错误")
        }
    }

    private fun err(msg: String): String = JSONObject().put("error", msg).toString()

    companion object {
        private const val TAG = "MusicFreeRuntime"

        /** 基础全局（bundle 加载前注入）：atob/btoa + Buffer 兜底（cheerio entities 依赖） */
        private val BASE_GLOBALS_JS = """
            (function() {
              var g = globalThis;
              if (typeof btoa === 'undefined') {
                g.btoa = function(s) { return __nativeBtoa(String(s)); };
                g.atob = function(s) { return __nativeAtob(String(s)); };
              }
              if (typeof Buffer === 'undefined') {
                g.Buffer = {
                  from: function(input, encoding) {
                    var str = (encoding === 'base64') ? __nativeAtob(String(input)) : String(input);
                    return { _s: str, toString: function(enc) { return (enc === 'base64') ? __nativeBtoa(this._s) : this._s; } };
                  },
                  isBuffer: function() { return false; }
                };
              }
            })();
        """.trimIndent()

        private val RUNTIME_JS = """
            (function() {
              var __global = globalThis;

              var __require = function(name) {
                var m = __musicfree_modules[name];
                if (m === undefined) throw new Error('Module not found: ' + name);
                return m;
              };
              __global.__require = __require;

              __global.env = {
                getUserVariables: function() { return {}; },
                os: 'android', appVersion: '0.1.0', lang: 'zh-CN'
              };
              if (typeof process === 'undefined') {
                __global.process = { env: {}, platform: 'android', versions: {} };
              }
              if (typeof btoa === 'undefined') {
                __global.btoa = function(s) { return __nativeBtoa(String(s)); };
                __global.atob = function(s) { return __nativeAtob(String(s)); };
              }
              if (typeof setTimeout === 'undefined') {
                __global.setTimeout = function(fn) { if (typeof fn === 'function') fn(); return 0; };
                __global.clearTimeout = function() {};
                __global.setInterval = function() { return 0; };
                __global.clearInterval = function() {};
              }

              __global.fetch = function(url, init) {
                init = init || {};
                var method = (init.method || 'GET').toUpperCase();
                var headers = init.headers || {};
                var body = (init.body === undefined || init.body === null) ? null : String(init.body);
                var resJson = __nativeFetchSync(String(url), method, JSON.stringify(headers), body, 20000);
                var res = JSON.parse(resJson);
                if (res.error) return Promise.reject(new Error(res.error));
                var resp = {
                  status: res.status || 0, statusText: '',
                  ok: (res.status >= 200 && res.status < 300),
                  headers: res.headers || {}, url: String(url), _body: res.body || ''
                };
                resp.text = function() { return Promise.resolve(this._body); };
                resp.json = function() { return Promise.resolve(JSON.parse(this._body)); };
                resp.arrayBuffer = function() { return Promise.resolve(this._body); };
                return Promise.resolve(resp);
              };

              var axios = __musicfree_modules['axios'];
              if (axios && axios.defaults) {
                axios.defaults.adapter = function(config) {
                  var url = config.url;
                  var params = config.params;
                  if (params) {
                    var parts = [];
                    for (var k in params) {
                      if (params[k] === null || params[k] === undefined) continue;
                      parts.push(encodeURIComponent(k) + '=' + encodeURIComponent(String(params[k])));
                    }
                    if (parts.length) url += (url.indexOf('?') >= 0 ? '&' : '?') + parts.join('&');
                  }
                  var method = (config.method || 'get').toUpperCase();
                  var headers = {};
                  var h = config.headers || {};
                  for (var k in h) { if (h[k] !== undefined && h[k] !== null) headers[k] = String(h[k]); }
                  var body = null;
                  if (config.data !== undefined && config.data !== null) {
                    body = (typeof config.data === 'string') ? config.data : JSON.stringify(config.data);
                  }
                  var resJson = __nativeFetchSync(url, method, JSON.stringify(headers), body, 20000);
                  var res = JSON.parse(resJson);
                  if (res.error) return Promise.reject(new Error(res.error));
                  return Promise.resolve({
                    data: res.body || '', status: res.status || 0, statusText: '',
                    headers: res.headers || {}, config: config, request: {}
                  });
                };
                axios.defaults.timeout = 20000;
              }

              __global.__plugins = {};
              __global.__loadPlugin = function(id, script) {
                var module = { exports: {} };
                var exports = module.exports;
                var fn = new Function('module', 'exports', 'require', script);
                fn(module, exports, __require);
                __global.__plugins[id] = module.exports;
                var info = module.exports || {};
                // T15 诊断：确认各导出函数是否真的从 module.exports 取出（typeof 兜底）
                return JSON.stringify({
                  platform: info.platform || '',
                  version: info.version || '',
                  hasSearch: (typeof info.search === 'function'),
                  hasGetMediaSource: (typeof info.getMediaSource === 'function'),
                  hasGetLyric: (typeof info.getLyric === 'function')
                });
              };

              __global.__callPlugin = function(id, method, argsJson) {
                var plugin = __global.__plugins[id];
                __global.__error = null;
                __global.__result = null;
                if (!plugin) { __global.__error = '插件未加载: ' + id; return; }
                var fn = plugin[method];
                if (typeof fn !== 'function') { __global.__error = '插件未实现 ' + method + '（typeof=' + typeof fn + '）'; return; }
                var args = argsJson ? JSON.parse(argsJson) : [];
                // T15.2：统一错误格式化——method + 入参 + 完整 message + 完整 stack（拿到真实错误，而非混淆变量）
                function fmtError(e) {
                  var msg = (e && e.message) ? String(e.message) : String(e);
                  var stack = (e && e.stack) ? String(e.stack) : '';
                  var argsStr;
                  try { argsStr = JSON.stringify(args); } catch (je) { argsStr = '[入参序列化失败]'; }
                  return 'method=' + method + '\n入参=' + argsStr + '\n错误=' + msg + (stack ? '\n堆栈=\n' + stack : '');
                }
                var p;
                try {
                  p = fn.apply(plugin, args);
                } catch (e) {
                  __global.__error = '同步调用抛异常\n' + fmtError(e);
                  return;
                }
                function setResult(r) {
                  try {
                    __global.__result = (r === undefined || r === null) ? 'null' : JSON.stringify(r);
                  } catch (e2) {
                    __global.__error = '结果序列化失败: ' + (e2 && e2.message ? e2.message : String(e2));
                  }
                }
                function setError(e) {
                  __global.__error = fmtError(e);
                }
                if (p && typeof p.then === 'function') {
                  // 关键修复（T15）：直接给 p 挂双 handler，而不是 .then(a).catch(b)。
                  // 若用 .then(a).catch(b)，中间 promise 的 rejection 会被 QuickJS 判为 unhandled，
                  // 触发 wrapper 的 throwIfUnhandledRejections → evaluate 抛 JNI 异常，掩盖真实错误。
                  p.then(setResult, setError);
                } else {
                  // 同步返回（非 Promise，如 getMediaSource 直接 return {url}）
                  setResult(p);
                }
              };
            })();
        """.trimIndent()
    }
}
