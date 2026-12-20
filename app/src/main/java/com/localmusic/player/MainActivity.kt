package com.localmusic.player

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.localmusic.player.data.local.FavoritesRepository
import com.localmusic.player.ui.navigation.AppNavHost
import com.localmusic.player.ui.theme.LocalMusicPlayerTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // T19：收藏/歌单仓储最早初始化（保证任何界面读取收藏前 MMKV 已就绪、系统歌单已建）
        FavoritesRepository.ensureInitialized(applicationContext)
        enableEdgeToEdge()
        setContent {
            LocalMusicPlayerTheme {
                AppNavHost()
            }
        }
    }
}
