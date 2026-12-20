package com.localmusic.player.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.localmusic.player.R
import com.localmusic.player.data.audio.EqualizerManager
import com.localmusic.player.data.local.AppPreferences
import com.localmusic.player.viewmodel.LibraryViewModel
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * 设置页（M1 文档 §5.1 + T7）：媒体库重扫 / 电池白名单 / 均衡器预设 / 所有文件访问（歌词）。
 * 音源管理入口属 M3，此处不出现。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenSources: () -> Unit,
    onOpenDebugLog: () -> Unit,
    onOpenPlaylists: () -> Unit,
    libraryViewModel: LibraryViewModel = viewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val powerManager = remember {
        context.getSystemService(Context.POWER_SERVICE) as PowerManager
    }
    // 12.20V3（清单13）：白名单/全文件授权状态改为可刷新——从系统设置返回（ON_RESUME）重查，
    // 否则 composition 只算一次，授予后仍显示旧状态
    var ignoringBattery by remember {
        mutableStateOf(powerManager.isIgnoringBatteryOptimizations(context.packageName))
    }
    // 歌词功能需要读取歌曲同目录的 .lrc（非媒体文件，MediaStore 查不到）
    var allFilesGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()
        )
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                ignoringBattery = powerManager.isIgnoringBatteryOptimizations(context.packageName)
                allFilesGranted =
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // 12.20V3（清单11）：后台播放开关（默认开）
    val backgroundPlay by AppPreferences.backgroundPlayFlow(context).collectAsState(initial = true)
    val currentEqPreset by EqualizerManager.presetName.collectAsState()
    val customBands by EqualizerManager.customBands.collectAsState()
    var showEqEdit by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = "设置") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState()),
        ) {
            // T20：歌单管理入口（收藏 + 自建歌单的增删改查/排序）
            ListItem(
                headlineContent = { Text(text = "歌单管理") },
                supportingContent = { Text(text = "管理「我的收藏」与自建歌单：新建 / 重命名 / 排序 / 删除") },
                modifier = Modifier.clickable(onClick = onOpenPlaylists),
            )

            ListItem(
                headlineContent = { Text(text = "重新扫描媒体库") },
                supportingContent = { Text(text = "MediaStore 变更通常自动生效；此按钮立即重建索引") },
                modifier = Modifier.clickable { libraryViewModel.refresh() },
            )

            val enrichEnabled = remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                enrichEnabled.value = AppPreferences.enrichEnabledOnce(context)
            }
            ListItem(
                headlineContent = { Text(text = "自动补全封面与歌词") },
                supportingContent = {
                    Text(
                        text = "缺元数据时按歌名+歌手联网匹配（MusicBrainz / LRCLIB 开放服务）；" +
                            "封面缓存、歌词写同名 .lrc，仅补元数据不下音频，失败静默跳过",
                    )
                },
                trailingContent = {
                    Switch(
                        checked = enrichEnabled.value,
                        onCheckedChange = { checked ->
                            enrichEnabled.value = checked
                            scope.launch {
                                AppPreferences.saveEnrichEnabled(context, checked)
                                // 开启后立即对现有库补跑一次（下次索引变更也会自动触发）
                                libraryViewModel.refresh()
                            }
                        },
                    )
                },
            )

            Text(
                text = "在线音源",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            ListItem(
                headlineContent = { Text(text = "音源管理") },
                supportingContent = {
                    Text(
                        text = "导入第三方音源（.json 配置型 / .js 脚本型）。" +
                            "App 不内置任何平台接口，全部由用户导入并自行承担来源合法性",
                    )
                },
                modifier = Modifier.clickable(onClick = onOpenSources),
            )
            // ———— 12.20V3：播放设置（清单11 后台播放开关 + 清单13 电池白名单修复）————
            Text(
                text = "播放",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            ListItem(
                headlineContent = { Text(text = "后台播放") },
                supportingContent = {
                    Text(text = "关闭后：应用退到后台或锁屏时自动暂停播放；开启则继续后台播放")
                },
                trailingContent = {
                    Switch(
                        checked = backgroundPlay,
                        onCheckedChange = { checked ->
                            scope.launch { AppPreferences.saveBackgroundPlay(context, checked) }
                        },
                    )
                },
            )
            ListItem(
                headlineContent = { Text(text = "电池优化白名单") },
                supportingContent = {
                    Text(
                        text = if (ignoringBattery) {
                            "已加入白名单：系统更少限制后台播放（点击可进系统设置调整）"
                        } else {
                            "未加入：点击后系统会弹「允许忽略电池优化」，选允许即生效（厂商省电策略下建议开）"
                        },
                    )
                },
                modifier = Modifier.clickable { openBatteryWhitelistSettings(context) },
            )

            Text(
                text = "均衡器",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EqualizerManager.PRESETS.forEach { name ->
                    FilterChip(
                        selected = currentEqPreset == name,
                        onClick = {
                            // 选择即生效 + 预设名持久化（自定义槽位也要存，否则重启后回退到旧预设）
                            EqualizerManager.applyPreset(name)
                            scope.launch { AppPreferences.saveEqPreset(context, name) }
                            if (name in EqualizerManager.CUSTOM_SLOTS) {
                                // 12.20V3（清单14）：首次编辑先用当前实际频段值初始化槽位（避免空槽位
                                // 让 setCustomBand 直接 return 失效，也避免一进编辑全是 0 的平直曲线）
                                if (EqualizerManager.customBands.value[name] == null) {
                                    EqualizerManager.beginCustomEdit(
                                        name,
                                        EqualizerManager.centerFreqsHz.size.coerceAtLeast(1),
                                    )
                                }
                                showEqEdit = name
                            }
                        },
                        label = { Text(text = name) },
                    )
                }
            }

            Text(
                text = "歌词",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            ListItem(
                headlineContent = { Text(text = "所有文件访问（歌词文件）") },
                supportingContent = {
                    Text(
                        text = if (allFilesGranted) {
                            "已授权：可读取歌曲同目录的 .lrc 歌词文件"
                        } else {
                            "授权后可读取歌曲同目录的 .lrc 歌词文件（仅本机使用）"
                        },
                    )
                },
                modifier = Modifier.clickable {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !allFilesGranted) {
                        context.startActivity(
                            Intent(
                                android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                Uri.parse("package:${context.packageName}"),
                            )
                        )
                    }
                },
            )

            Text(
                text = "关于 / 高级",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )

            // T21：应用作者署名（Hugo Raine），资源化引用，视觉层级低于版本号行
            Text(
                text = stringResource(R.string.app_author_label, stringResource(R.string.app_author_name)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
            )

            // T18：调试日志入口转隐藏式——长按版本号进入，普通用户不可见
            Text(
                text = "LocalMusicPlayer · 本地无损为根 · 在线搜索按需启用 · 无账号、无云端",
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .combinedClickable(
                        onClick = {},
                        onLongClick = onOpenDebugLog,
                    ),
            )
            Text(
                text = "长按上方版本号可进入调试日志",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
            )
        }
    }

    // T8 自定义均衡器编辑：滑块范围用真实 bandLevelRange，调节实时生效，关闭自动保存
    if (showEqEdit != null) {
        val slot = showEqEdit!!
        val bandCount = EqualizerManager.centerFreqsHz.size
        EqualizerEditDialog(
            slot = slot,
            bands = customBands[slot] ?: IntArray(bandCount),
            bandRange = EqualizerManager.bandLevelRange,
            freqsHz = EqualizerManager.centerFreqsHz,
            bandCount = bandCount,
            onBandChange = { band, level -> EqualizerManager.setCustomBand(slot, band, level) },
            onReset = { EqualizerManager.resetCustom(slot, bandCount) },
            onDismiss = {
                scope.launch { EqualizerManager.saveCustom(context, slot) }
                showEqEdit = null
            },
        )
    }
}

/** 自定义均衡器编辑对话框（T8）：逐段滑块 + 实时生效 + 重置平直 */
@Composable
private fun EqualizerEditDialog(
    slot: String,
    bands: IntArray,
    bandRange: IntArray,
    freqsHz: IntArray,
    bandCount: Int,
    onBandChange: (Int, Int) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "$slot 编辑") },
        text = {
            Column {
                Text(
                    text = "拖动实时生效 · 关闭对话框自动保存",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.size(8.dp))
                if (bandCount == 0) {
                    Text(
                        text = "均衡器尚未就绪：先播放一首音乐再进入编辑",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    bands.forEachIndexed { band, level ->
                        val freqHz = freqsHz.getOrElse(band) { 0 }
                        val freqLabel = if (freqHz >= 1000) "${freqHz / 1000}kHz" else "${freqHz}Hz"
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = freqLabel,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(end = 8.dp),
                            )
                            androidx.compose.material3.Slider(
                                value = level.toFloat(),
                                valueRange = bandRange[0].toFloat()..bandRange[1].toFloat(),
                                onValueChange = { value ->
                                    onBandChange(band, value.roundToInt())
                                },
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "${level / 100.0}dB",
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.size(8.dp))
                    TextButton(onClick = onReset) { Text(text = "重置为默认（平直）") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(text = "完成") }
        },
        dismissButton = {},
    )
}

/**
 * 12.20V3（清单13）：打开电池优化白名单。
 * 根因：原实现直接 startActivity(ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS) 但 Manifest 未声明
 * REQUEST_IGNORE_BATTERY_OPTIMIZATIONS 权限，系统直接忽略该请求（点按钮没反应）。
 * 修复：补权限声明 + NEW_TASK + 异常兜底（请求弹窗 → 白名单列表页 → 手动路径 Toast）。
 */
private fun openBatteryWhitelistSettings(context: Context) {
    val pkg = Uri.parse("package:${context.packageName}")
    val requestOk = runCatching {
        context.startActivity(
            Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        true
    }.getOrElse { false }
    if (requestOk) return
    val listOk = runCatching {
        context.startActivity(
            Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        true
    }.getOrElse { false }
    if (!listOk) {
        Toast.makeText(
            context,
            "无法打开电池优化设置，请手动：系统设置 → 电池 → 应用耗电管理 → 允许后台运行",
            Toast.LENGTH_LONG,
        ).show()
    }
}
