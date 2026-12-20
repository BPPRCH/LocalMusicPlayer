package com.localmusic.player.ui.components

import android.content.Context
import java.io.File

/**
 * 封面模型选择（T12）：自动补全的缓存封面优先于 MediaStore albumart URI。
 * 返回 File 或 URI 字符串，Coil 均可加载。
 */
object CoverImages {

    fun model(context: Context, albumId: Long): Any {
        if (albumId > 0) {
            val cached = File(File(context.filesDir, "covers"), "$albumId.jpg")
            if (cached.exists()) return cached
        }
        return "content://media/external/audio/albumart/$albumId"
    }
}
