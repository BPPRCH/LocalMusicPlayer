package com.localmusic.player.ui.permission

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * 分版本媒体权限工具（M1 文档 §3.4 / T4 指令）。
 * 判定逻辑与 MediaStoreDataSource.hasAudioPermission 同源同规则，勿单独漂移。
 */

/** 按版本返回运行时权限串：API 33+ READ_MEDIA_AUDIO；API 26-32 READ_EXTERNAL_STORAGE */
fun audioPermissionString(): String =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

/** 跳系统应用详情页（「不再询问」后的唯一出路） */
fun openAppDetails(context: Context) {
    context.startActivity(
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}"),
        )
    )
}
