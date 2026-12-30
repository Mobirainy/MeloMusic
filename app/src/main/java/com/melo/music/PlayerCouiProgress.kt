// Adapted for Melo Music on 2026-12-29 from Mobirainy/RainMusic c221f524 (AGPL-3.0). See licenses/UPSTREAM-NOTICE.txt.
package com.melo.music

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.itos.coui.progressbar.ProgressBar
import com.itos.coui.theme.CouiTheme
import kotlin.math.roundToLong

/** COUI 进度条外层的触控热区高度。轨道与按压反馈完全使用库默认几何。 */
internal val PlayerCouiProgressTouchHeight = 48.dp

/**
 * 全屏播放页的 COUI 进度条。
 *
 * 拖动、点击跳转、惯性、键盘与无障碍 setProgress 均由 COUI [ProgressBar] 内置处理；
 * 这里只把归一化进度换算为毫秒并回交给宿主持有的 seek 回调，不涉及播放内核。
 *
 * 说明：PlaybackUiState 当前不暴露缓冲位置，因此 [ProgressBar] 的 bufferedProgress 传 null；
 * 缓冲态由 playing=false 时的展示状态与外部加载文案表达，后续数据层暴露缓冲位置后再接入第二轨。
 */
@Composable
@androidx.annotation.RequiresApi(33)
internal fun PlayerCouiProgressBar(
    positionMs: () -> Long,
    durationMs: Long,
    playbackIteration: Any?,
    enabled: Boolean,
    playing: Boolean,
    onSeek: (Long) -> Unit,
    onPreview: (Long?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val safeDuration = durationMs.coerceAtLeast(1L)
    val currentPosition by rememberUpdatedState(positionMs)
    val currentOnSeek by rememberUpdatedState(onSeek)
    val progress = (currentPosition().coerceIn(0L, safeDuration).toFloat() / safeDuration).coerceIn(0f, 1f)
    val interactive = enabled && durationMs > 0L

    Box(
        modifier = modifier.height(PlayerCouiProgressTouchHeight),
        contentAlignment = Alignment.Center,
    ) {
        key(playbackIteration) {
            ProgressBar(
                modifier = Modifier.fillMaxWidth(),
                progress = progress,
                playing = playing,
                onPreview = { fraction -> onPreview(fraction?.let { (safeDuration * it).roundToLong() }) },
                onSeek = if (interactive) {
                    { fraction ->
                        val target = (fraction.coerceIn(0f, 1f) * safeDuration).roundToLong()
                            .coerceIn(0L, safeDuration)
                        currentOnSeek(target)
                    }
                } else {
                    null
                },
                enabled = enabled,
                showConicLight = true,
                dark = CouiTheme.isDark,
                color = Color.White,
                trackColor = if (CouiTheme.isDark) {
                    Color.White.copy(alpha = 0.28f)
                } else {
                    Color.Black.copy(alpha = 0.25f)
                },
            )
        }
    }
}
