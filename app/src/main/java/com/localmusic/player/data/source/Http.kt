package com.localmusic.player.data.source

import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/**
 * 统一网络层（T13 引入，T14 扩展）：URL 导入、JSON 音源、MusicFree 脚本 fetch 桥接共用。
 *
 * 相较系统默认 HttpURLConnection 补齐：
 * 1. 手动跟随重定向（含 http↔https 跨协议）；
 * 2. 携带浏览器 User-Agent，避免 GitHub / Cloudflare 等按 UA 拒绝；
 * 3. gzip 响应解压；
 * 4. 支持自定义 method / 请求头 / 请求体，返回完整 status + headers + body。
 *
 * 错误全部抛带分类信息的异常，上层按需包装，绝不静默失败。
 */
object Http {

    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    private const val DEFAULT_TIMEOUT_MS = 8_000
    private const val MAX_REDIRECTS = 5

    /** 完整响应（headers key 已统一小写） */
    data class HttpResponse(
        val status: Int,
        val headers: Map<String, String>,
        val body: String,
    )

    /** 发起 GET 并返回文本。网络/协议类错误抛分类异常。 */
    fun getText(url: String, timeoutMs: Int = DEFAULT_TIMEOUT_MS): String =
        fetch(url, timeoutMs = timeoutMs).body

    /** 发起请求并返回完整响应（method/headers/body 可定制；重定向后按 GET 继续） */
    fun fetch(
        url: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        body: String? = null,
        timeoutMs: Int = DEFAULT_TIMEOUT_MS,
    ): HttpResponse = exchange(url, method.uppercase(), headers, body, timeoutMs, MAX_REDIRECTS)

    private fun exchange(
        url: String,
        method: String,
        headers: Map<String, String>,
        body: String?,
        timeoutMs: Int,
        maxRedirects: Int,
    ): HttpResponse {
        var current = url
        var currentMethod = method
        var currentBody = body
        repeat(maxRedirects + 1) { hop ->
            val parsed = runCatching { URL(current) }.getOrElse {
                throw IllegalArgumentException("URL 无效：$current")
            }
            if (parsed.protocol !in setOf("http", "https")) {
                throw IllegalArgumentException("URL 无效：仅支持 http/https")
            }
            val conn = parsed.openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = timeoutMs
                conn.readTimeout = timeoutMs
                conn.requestMethod = currentMethod
                conn.setRequestProperty("User-Agent", USER_AGENT)
                conn.setRequestProperty("Accept", "*/*")
                conn.setRequestProperty("Accept-Encoding", "gzip")
                headers.forEach { (k, v) ->
                    // 忽略插件传入的 Accept-Encoding / Content-Length，避免 br/deflate 等
                    // 未支持的解压格式破坏 body（本层统一 gzip，解压逻辑见下方）
                    if (!k.equals("accept-encoding", ignoreCase = true) &&
                        !k.equals("content-length", ignoreCase = true)
                    ) {
                        conn.setRequestProperty(k, v)
                    }
                }
                conn.instanceFollowRedirects = false

                if (currentBody != null && currentMethod in setOf("POST", "PUT", "PATCH")) {
                    conn.doOutput = true
                    OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(currentBody) }
                }

                val code = conn.responseCode
                when {
                    code in 300..399 -> {
                        val location = conn.getHeaderField("Location")
                        if (location.isNullOrBlank() || hop == maxRedirects) {
                            throw IllegalStateException("重定向失败（HTTP $code，未取得有效跳转地址）")
                        }
                        current = parsed.toURI().resolve(location).toString()
                        // 重定向后统一 GET（符合 fetch/浏览器语义）
                        currentMethod = "GET"
                        currentBody = null
                        return@repeat
                    }
                    else -> {
                        val errorStream = conn.errorStream
                        val stream = when {
                            code in 200..299 -> {
                                if ("gzip".equals(conn.contentEncoding, ignoreCase = true)) {
                                    GZIPInputStream(conn.inputStream)
                                } else {
                                    conn.inputStream
                                }
                            }
                            else -> errorStream ?: conn.inputStream
                        }
                        val respBody = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                        val respHeaders = HashMap<String, String>()
                        conn.headerFields.forEach { (k, values) ->
                            if (k != null && values.isNotEmpty()) {
                                respHeaders[k.lowercase()] = values.joinToString(", ")
                            }
                        }
                        return HttpResponse(code, respHeaders, respBody)
                    }
                }
            } catch (e: java.net.UnknownHostException) {
                // T30：带上具体域名，让「无法解析主机」错误自解释（定位是哪个 host 的 DNS 失败）
                throw IllegalStateException("无法解析主机 ${parsed.host}（检查设备网络与 DNS）", e)
            } catch (e: java.net.SocketTimeoutException) {
                throw IllegalStateException("连接超时（服务器无响应）", e)
            } catch (e: java.net.ConnectException) {
                throw IllegalStateException("连接被拒绝（服务器不可达）", e)
            } catch (e: java.io.IOException) {
                if (e.message?.contains("Cleartext", ignoreCase = true) == true) {
                    throw IllegalStateException("明文 HTTP 被系统策略拦截（请使用 https）", e)
                }
                throw IllegalStateException("网络请求失败：${e.message}", e)
            } finally {
                conn.disconnect()
            }
        }
        throw IllegalStateException("重定向次数过多（超过 $maxRedirects 次）")
    }
}
