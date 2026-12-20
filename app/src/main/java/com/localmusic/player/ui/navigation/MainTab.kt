package com.localmusic.player.ui.navigation

import com.localmusic.player.R

/**
 * 主导航三 Tab（T23 纠偏为顶部 TabRow，T29 调整顺序与文案）：搜索 / 歌单 / 本地音乐。
 *
 * - [route] 用作 Tab 标识（预留扩展，当前顶部 Tab 用 Int 下标派生）；
 * - [labelRes] 文案走资源，禁止硬编码；
 * - 顶部栏不承载图标，故无 iconRes 字段。
 * - 响应式铁律：Tab 选中状态由 MainScreen 顶层单一状态派生，Tab 内容不各自维护状态、
 *   不直接读 flow.value（统一 collectAsState）。
 * - T29：移除「我的收藏」Tab；新增「本地音乐」Tab（MediaStore 全量曲目平铺列表）。
 */
sealed class MainTab(val route: String, val labelRes: Int) {
    data object SearchMusic : MainTab("search", R.string.tab_search)
    data object Playlists : MainTab("playlists", R.string.tab_playlists)
    data object LocalMusic : MainTab("local", R.string.tab_local_music)

    companion object {
        val ALL: List<MainTab> = listOf(SearchMusic, Playlists, LocalMusic)
    }
}
