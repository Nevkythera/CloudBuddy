package cn.cloudbuddy.app.ui.components

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp

/**
 * Material 3 Expressive 官方加载指示器（不确定进度）。
 *
 * 使用 material3 1.5.0 官方 [LoadingIndicator]（波浪循环动效），整链已对齐
 * Compose 1.13.0，不再用旧版 CircularProgressIndicator 叠加自绘脉动。
 * 全 App 的「正在加载」统一走这里，保证视觉与手感一致。
 *
 * strokeWidth 参数保留是为了兼容原有小尺寸细线圈的调用点；官方 Expressive
 * 指示器使用形变动效而非描边宽度，故该参数仅作兼容占位。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveLoading(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    @Suppress("UNUSED_PARAMETER") strokeWidth: Dp = androidx.compose.ui.unit.Dp.Unspecified,
) {
    LoadingIndicator(
        modifier = modifier,
        color = color,
    )
}

/**
 * Material 3 Expressive 官方加载指示器（确定进度 0f..1f）。
 * 用于文件下载/历史回放等有明确百分比的场景。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveLoadingProgress(
    progress: () -> Float,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    LoadingIndicator(
        progress = progress,
        modifier = modifier,
        color = color,
    )
}
