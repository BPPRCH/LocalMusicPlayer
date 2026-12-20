package com.localmusic.player.data.source

import android.util.Log
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource

/**
 * 防盗链请求头注入数据源（T14.1）：包装 [DefaultHttpDataSource]，
 * 在 open 时按 DataSpec.uri 查询 [StreamHeadersRegistry] 并把 Referer/Cookie
 * 等头注入到底层连接。HLS 分片、渐进式流都经此数据源，故 m3u8 与分片均能带上头。
 *
 * 为什么不用 Factory.setDefaultRequestProperties：那是全局静态头，无法按曲目
 * 区分（不同源的 referer 不同）；这里按 uri 动态注入才正确。
 */
class HeaderAwareDataSource(
    private val delegate: DefaultHttpDataSource,
) : DataSource by delegate {

    override fun open(dataSpec: DataSpec): Long {
        val headers = StreamHeadersRegistry.get(dataSpec.uri)
        if (headers.isNotEmpty()) {
            Log.d(TAG, "[open] uri=${dataSpec.uri} 注入 headers=$headers")
            headers.forEach { (k, v) -> delegate.setRequestProperty(k, v) }
        }
        return delegate.open(dataSpec)
    }

    companion object {
        private const val TAG = "HeaderAwareDataSource"
    }
}

/** 产出 [HeaderAwareDataSource] 的工厂，交给 DefaultMediaSourceFactory */
class HeaderAwareDataSourceFactory(
    private val base: DefaultHttpDataSource.Factory,
) : DataSource.Factory {
    override fun createDataSource(): DataSource = HeaderAwareDataSource(base.createDataSource())
}
