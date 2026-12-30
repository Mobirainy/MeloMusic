// Adapted for Melo Music on 2026-12-29 from Mobirainy/RainMusic c221f524 (AGPL-3.0). See licenses/UPSTREAM-NOTICE.txt.
package com.melo.music

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

object CouiAppIcons {
    object Outlined {
        val Refresh: ImageVector by lazy { refresh(2f) }
        val NavHome: ImageVector by lazy { navHome(false) }
        val NavFollow: ImageVector by lazy { navFollow(false) }
        val NavMe: ImageVector by lazy { navMe(false) }

    }

    object Filled {
        val NavHome: ImageVector by lazy { navHome(true) }
        val NavFollow: ImageVector by lazy { navFollow(true) }
        val NavMe: ImageVector by lazy { navMe(true) }

    }
}

private fun icon(
    name: String,
    autoMirror: Boolean = false,
    block: ImageVector.Builder.() -> Unit,
): ImageVector = ImageVector.Builder(
    name = name,
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
    autoMirror = autoMirror,
).apply(block).build()

private fun ImageVector.Builder.strokeSvg(pathData: String, width: Float = 1.8f) {
    addPath(
        pathData = PathParser().parsePathString(pathData).toNodes(),
        stroke = SolidColor(Color.Black),
        strokeLineWidth = width,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    )
}

private fun ImageVector.Builder.fillSvg(pathData: String, evenOdd: Boolean = false) {
    addPath(
        pathData = PathParser().parsePathString(pathData).toNodes(),
        pathFillType = if (evenOdd) PathFillType.EvenOdd else PathFillType.NonZero,
        fill = SolidColor(Color.Black),
    )
}

/**
 * 底部导航「主页」：线性房子 / 实心房子（c001apk 底栏 Home）。
 */
private fun navHome(filled: Boolean): ImageVector = icon("CouiNavHome") {
    if (filled) {
        fillSvg(
            "M2.4,11.2C2.4,9.55 2.98,8.75 4.22,7.7L10.1,2.78C11.2,1.85 12.8,1.85 13.9,2.78" +
                "L19.78,7.7C21.02,8.75 21.6,9.55 21.6,11.2V17.6C21.6,20.25 20.2,21.65 17.55,21.65" +
                "H15.2V16.65C15.2,14.88 13.77,13.45 12,13.45C10.23,13.45 8.8,14.88 8.8,16.65V21.65" +
                "H6.45C3.8,21.65 2.4,20.25 2.4,17.6Z",
        )
    } else {
        strokeSvg(
            "M3.3,11.2C3.3,9.85 3.82,9.18 4.9,8.28L10.38,3.68C11.32,2.88 12.68,2.88 13.62,3.68" +
                "L19.1,8.28C20.18,9.18 20.7,9.85 20.7,11.2V17.4C20.7,19.65 19.6,20.75 17.35,20.75" +
                "H15.7C15.15,20.75 14.85,20.45 14.85,19.9V16.65C14.85,15.08 13.57,13.8 12,13.8" +
                "C10.43,13.8 9.15,15.08 9.15,16.65V19.9C9.15,20.45 8.85,20.75 8.3,20.75H6.65" +
                "C4.4,20.75 3.3,19.65 3.3,17.4Z",
        )
    }
}

/**
 * 底部导航「关注」（榜单 Tab 的位置）：订阅卡片流。
 * 未选中为描边卡片 + 实心头像圆点 + 三条动态横线；
 * 选中为实心卡片，使用 EvenOdd 镂空圆点与三条短横线。
 */
private fun navFollow(filled: Boolean): ImageVector = icon("CouiNavFollow") {
    if (filled) {
        fillSvg(
            "M7.9,2.7 H16.1 A5.2,5.2 0 0,1 21.3,7.9 V16.1 A5.2,5.2 0 0,1 16.1,21.3 H7.9" +
                " A5.2,5.2 0 0,1 2.7,16.1 V7.9 A5.2,5.2 0 0,1 7.9,2.7 Z" +
                " M6.05,8.1 A1.75,1.75 0 1,0 9.55,8.1 A1.75,1.75 0 1,0 6.05,8.1 Z" +
                " M12.1,7.2 H16.1 A0.9,0.9 0 0,1 17.0,8.1 V8.1 A0.9,0.9 0 0,1 16.1,9.0 H12.1" +
                " A0.9,0.9 0 0,1 11.2,8.1 V8.1 A0.9,0.9 0 0,1 12.1,7.2 Z" +
                " M7.425,11.7 H16.075 A0.925,0.925 0 0,1 17.0,12.625 V12.625 A0.925,0.925 0 0,1 16.075,13.55" +
                " H7.425 A0.925,0.925 0 0,1 6.5,12.625 V12.625 A0.925,0.925 0 0,1 7.425,11.7 Z" +
                " M7.425,15.2 H12.775 A0.925,0.925 0 0,1 13.7,16.125 V16.125 A0.925,0.925 0 0,1 12.775,17.05" +
                " H7.425 A0.925,0.925 0 0,1 6.5,16.125 V16.125 A0.925,0.925 0 0,1 7.425,15.2 Z",
            evenOdd = true,
        )
    } else {
        strokeSvg(
            "M8.1,3.5 H15.9 A4.6,4.6 0 0,1 20.5,8.1 V15.9 A4.6,4.6 0 0,1 15.9,20.5 H8.1" +
                " A4.6,4.6 0 0,1 3.5,15.9 V8.1 A4.6,4.6 0 0,1 8.1,3.5 Z" +
                " M11.7,8.4 H16.5 M7.1,12.8 H16.5 M7.1,16.1 H13.4",
        )
        fillSvg("M6.25,8.4 A1.65,1.65 0 1,0 9.55,8.4 A1.65,1.65 0 1,0 6.25,8.4 Z")
    }
}

/**
 * 底部导航「我的」：圆头 + 柔和肩部弧线（线性 / 实心）。
 */
private fun navMe(filled: Boolean): ImageVector = icon("CouiNavMe") {
    if (filled) {
        fillSvg("M8,7.2 A4,4 0 1,1 16,7.2 A4,4 0 1,1 8,7.2 Z")
        fillSvg(
            "M3.5,18.75C3.5,15.1 7.05,13.1 12,13.1C16.95,13.1 20.5,15.1 20.5,18.75" +
                "C20.5,20.45 19.35,21.6 17.3,21.6H6.7C4.65,21.6 3.5,20.45 3.5,18.75Z",
        )
    } else {
        strokeSvg("M8.6,7.5 A3.4,3.4 0 1,1 15.4,7.5 A3.4,3.4 0 1,1 8.6,7.5 Z")
        strokeSvg(
            "M4.3,18.6C4.3,15.55 7.4,13.8 12,13.8C16.6,13.8 19.7,15.55 19.7,18.6" +
                "C19.7,19.95 18.85,20.75 17.2,20.75H6.8C5.15,20.75 4.3,19.95 4.3,18.6Z",
        )
    }
}


private fun ImageVector.Builder.strokePath(
    width: Float = 2f,
    block: PathBuilder.() -> Unit,
) {
    path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = width,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
        pathBuilder = block,
    )
}

private fun refresh(width: Float): ImageVector = icon("CouiAppRefresh") {
    strokePath(width) {
        moveTo(20f, 12f)
        curveTo(20f, 16.4f, 16.4f, 20f, 12f, 20f)
        curveTo(7.6f, 20f, 4f, 16.4f, 4f, 12f)
        curveTo(4f, 7.6f, 7.6f, 4f, 12f, 4f)
        curveTo(15f, 4f, 17.6f, 5.4f, 19.2f, 7.5f)
    }
    strokePath(width) {
        moveTo(19.2f, 3.5f)
        lineTo(19.2f, 7.8f)
        lineTo(14.9f, 7.8f)
    }
}
