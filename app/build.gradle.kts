plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.parcelize)
}

android {
    namespace = "com.localmusic.player"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.localmusic.player"
        minSdk = 26
        targetSdk = 34
        versionCode = 10
        versionName = "12.20V4"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    // Compose BOM 统一管理 Compose 系列版本
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    // T4：播放控制图标在 extended 集（修改原因见 toml 注释）
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.navigation.compose)

    // Media3 播放核心（M1 技术设计文档 §2 / §4）
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)
    implementation(libs.media3.session)
    implementation(libs.media3.common)
    // T10 在线流：M3U8/TS 原生 HLS 支持（DefaultMediaSourceFactory 按内容自动路由）
    implementation(libs.androidx.media3.exoplayer.hls)

    // 封面加载（本地 albumart URI + T10 在线封面 URL）
    implementation(libs.coil.compose)

    // T7 持久化（上次队列/位置/播放模式/EQ 预设）
    implementation(libs.androidx.datastore.preferences)

    // T14：QuickJS 引擎（MusicFree 插件脚本执行）
    implementation(libs.quickjs.android)

    // T19 收藏/歌单持久化：MMKV（禁止 SharedPreferences 存列表数据）
    implementation(libs.mmkv)

    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
}
