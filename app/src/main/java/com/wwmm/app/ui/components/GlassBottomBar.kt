package com.wwmm.app.ui.components

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.wwmm.app.Routes

/**
 * SukiSU Nova 风格的"液态玻璃"悬浮底栏：
 * - 悬浮胶囊样式：28dp 圆角、左右 16dp 边距、上下 8dp；
 * - 表面 0.72f 半透明（surface 色，自动适配 system/light/dark 三态主题）；
 * - API 31+ 对底栏背景层应用 RenderEffect 高斯模糊，配合半透明形成毛玻璃观感；
 *   API 31 以下自动退化为纯半透明（graphicsLayer 不设置 renderEffect）。
 *
 * 实现说明（诚实边界）：Compose 没有 backdrop-filter，RenderEffect 只能作用于
 * 自己 layer 内的内容，无法直接采样"底栏后方"的画面。因此这里对底栏自身的
 * 背景层做模糊 + 半透明叠加来近似玻璃质感；底栏后方滚动内容会透过 0.72f 的
 * 半透明表面隐约可见，视觉上接近 Nova/SukiSU 的悬浮玻璃底栏。
 */
data class BottomNavItem(
    val route: String,
    val label: String,
    val icon: ImageVector,
)

@Composable
fun GlassBottomBar(
    currentRoute: String,
    items: List<BottomNavItem>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(28.dp)
    // 表面颜色带 0.72f 透明度，深浅色主题下都由 MaterialTheme 自动适配
    val surfaceColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
    val borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)

    Box(
        modifier = modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .fillMaxWidth()
            .height(64.dp)
            .clip(shape)
            .border(1.dp, borderColor, shape),
    ) {
        // ── 毛玻璃背景层：API 31+ 高斯模糊自身 layer + 半透明表面色 ──
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        renderEffect = AndroidRenderEffect
                            .createBlurEffect(24f, 24f, Shader.TileMode.CLAMP)
                            .asComposeRenderEffect()
                    }
                }
                .background(surfaceColor)
                // 轻微顶部提亮，增加"玻璃"厚度感
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.06f),
                            Color.Transparent,
                        )
                    )
                ),
        )
        // ── 前景导航项：选中态用 tonal pill 高亮 ──
        Row(
            modifier = Modifier
                .matchParentSize()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEach { item ->
                val selected = item.route == currentRoute
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(vertical = 8.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            if (selected) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                Color.Transparent
                            }
                        )
                        .clickable { onSelect(item.route) },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            item.icon,
                            contentDescription = item.label,
                            modifier = Modifier.size(20.dp),
                            tint = if (selected) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                        if (selected) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                item.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 默认的三个顶级导航项：主页 / 日志 / 设置（route 与 Routes 常量对应） */
fun defaultBottomNavItems() = listOf(
    BottomNavItem(Routes.LIST, "主页", Icons.Filled.Home),
    BottomNavItem(Routes.LOG, "日志", Icons.AutoMirrored.Filled.Notes),
    BottomNavItem(Routes.SETTINGS, "设置", Icons.Filled.Settings),
)
