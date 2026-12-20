package com.localmusic.player.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private val FavoriteRed = Color(0xFFE53935)
private val FavoriteGray = Color(0xFF9E9E9E)

/**
 * 收藏爱心按钮（T19）：实心/空心切换 + 缩放脉冲 + 颜色渐变微动效。
 * 点击即触发缩放脉冲；颜色随 isFavorite 在灰↔红间渐变。
 */
@Composable
fun FavoriteButton(
    isFavorite: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var pulse by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pulse) 1.35f else 1f,
        animationSpec = spring(dampingRatio = 0.35f, stiffness = 600f),
        label = "favScale",
    )
    val tint by animateColorAsState(
        targetValue = if (isFavorite) FavoriteRed else FavoriteGray,
        animationSpec = tween(durationMillis = 220),
        label = "favTint",
    )
    LaunchedEffect(pulse) {
        if (pulse) {
            delay(140)
            pulse = false
        }
    }
    IconButton(onClick = { pulse = true; onClick() }, modifier = modifier) {
        Icon(
            imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
            contentDescription = if (isFavorite) "取消收藏" else "收藏",
            tint = tint,
            modifier = Modifier
                .size(28.dp)
                .scale(scale),
        )
    }
}
