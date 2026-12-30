@file:androidx.annotation.RequiresApi(31)
package com.itos.coui.search

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import com.itos.coui.theme.CouiTheme

// 搜索组件不依赖可选图标包；Melo 使用自行绘制的几何图形。
internal object CouiSearchIcon {
    private val variants: Pair<ImageVector, ImageVector> by lazy {
        createVector(Color.Black) to createVector(Color.White)
    }

    val imageVector: ImageVector
        @Composable get() = if (CouiTheme.isDark) variants.second else variants.first

    private fun createVector(tint: Color): ImageVector = ImageVector.Builder(
        "COUI.Search", 20.dp, 20.dp, 20f, 20f, tintColor = tint, autoMirror = false,
    ).apply {
        addPath(PathParser().parsePathString("M8.35,1.25 A7.1,7.1 0,1 0,8.35 15.45 A7.1,7.1 0,1 0,8.35 1.25 M8.35,2.95 A5.4,5.4 0,1 1,8.35 13.75 A5.4,5.4 0,1 1,8.35 2.95 M13.9,12.6 L18.6,17.3 Q19.6,18.9 17.3,18.6 L12.6,13.9 Z").toNodes(),
            fill = SolidColor(Color(0xFF000000)), fillAlpha = 1f, stroke = null, strokeAlpha = 1f,
            strokeLineWidth = 0f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter,
            pathFillType = PathFillType.EvenOdd)
    }.build()
}
