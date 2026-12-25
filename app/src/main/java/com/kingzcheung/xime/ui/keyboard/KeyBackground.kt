package com.kingzcheung.xime.ui.keyboard

import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kingzcheung.xime.settings.KeysConfigHelper
import com.kingzcheung.xime.ui.theme.openThemeImageStream
import kotlin.math.roundToInt

/**
 * 九宫格切片信息（坐标均相对去掉 1px 引导边后的内容区）。
 *
 * [border] = 1 表示图片带 .9.png 引导边，0 表示普通图片直接整体拉伸。
 */
internal data class NinePatchInfo(
    val border: Int,
    val contentWidth: Int,
    val contentHeight: Int,
    val left: Int,
    val stretchWidth: Int,
    val right: Int,
    val top: Int,
    val stretchHeight: Int,
    val bottom: Int,
)

/**
 * 解析九宫格引导线（纯函数，便于单测）。
 * 上边黑线区间 = 横向可拉伸区，左边黑线区间 = 纵向可拉伸区；
 * 没有黑线时整个内容区可拉伸（等价整图拉伸）。
 */
internal fun parseNinePatchInfo(
    width: Int,
    height: Int,
    isNinePatch: Boolean,
    isGuidePixel: (x: Int, y: Int) -> Boolean,
): NinePatchInfo {
    if (!isNinePatch || width <= 2 || height <= 2) {
        return NinePatchInfo(
            border = 0,
            contentWidth = width,
            contentHeight = height,
            left = 0,
            stretchWidth = width,
            right = 0,
            top = 0,
            stretchHeight = height,
            bottom = 0,
        )
    }
    val contentW = width - 2
    val contentH = height - 2
    var xFirst = -1
    var xLast = -1
    for (x in 1 until width - 1) {
        if (isGuidePixel(x, 0)) {
            if (xFirst < 0) xFirst = x
            xLast = x
        }
    }
    var yFirst = -1
    var yLast = -1
    for (y in 1 until height - 1) {
        if (isGuidePixel(0, y)) {
            if (yFirst < 0) yFirst = y
            yLast = y
        }
    }
    val stretchX = if (xFirst >= 0) xFirst - 1 else 0
    val stretchW = if (xFirst >= 0) (xLast - xFirst + 1).coerceAtMost(contentW - stretchX) else contentW
    val stretchY = if (yFirst >= 0) yFirst - 1 else 0
    val stretchH = if (yFirst >= 0) (yLast - yFirst + 1).coerceAtMost(contentH - stretchY) else contentH
    return NinePatchInfo(
        border = 1,
        contentWidth = contentW,
        contentHeight = contentH,
        left = stretchX,
        stretchWidth = stretchW.coerceAtLeast(1),
        right = (contentW - stretchX - stretchW).coerceAtLeast(0),
        top = stretchY,
        stretchHeight = stretchH.coerceAtLeast(1),
        bottom = (contentH - stretchY - stretchH).coerceAtLeast(0),
    )
}

/** 已解码的键帽九宫格背景图。 */
internal data class KeyBackgroundImage(
    val bitmap: ImageBitmap,
    val ninePatch: NinePatchInfo,
)

/** 从键盘上下文加载的键帽背景图；未配置时 null，所有按键回退纯色键帽。 */
internal val LocalKeyBackgroundImage = staticCompositionLocalOf<KeyBackgroundImage?> { null }

/** 按当前明暗主题加载 `keyboard.key.background_image(_dark)`；配置加载完成或换肤时刷新。 */
@Composable
internal fun rememberKeyBackgroundImage(isDarkTheme: Boolean): KeyBackgroundImage? {
    val context = LocalContext.current
    val configVersion by KeysConfigHelper.configVersion.collectAsStateWithLifecycle()
    val keyConfig = remember(configVersion) { KeysConfigHelper.getKeyboardKeyConfig() }
    val src = (if (isDarkTheme) keyConfig.backgroundImageDark ?: keyConfig.backgroundImage else keyConfig.backgroundImage)
        ?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return remember(context, src, configVersion) {
        runCatching {
            openThemeImageStream(context, src)?.use { stream ->
                val options = BitmapFactory.Options().apply { inScaled = false }
                BitmapFactory.decodeStream(stream, null, options)?.let { bitmap ->
                    val ninePatch = parseNinePatchInfo(
                        width = bitmap.width,
                        height = bitmap.height,
                        isNinePatch = src.endsWith(".9.png", ignoreCase = true),
                    ) { x, y ->
                        val pixel = bitmap.getPixel(x, y)
                        (pixel ushr 24) == 0xFF && (pixel and 0x00FFFFFF) == 0
                    }
                    KeyBackgroundImage(bitmap.asImageBitmap(), ninePatch)
                }
            }
        }.getOrNull()
    }
}

/**
 * 键帽背景：配置了九宫格图时先铺纯色 [color] 再按九宫格绘制图片，
 * 图片透明处露出键帽底色（可保留 ?123 / 回车等按键级配色）；未配置时完全沿用纯色。
 * 按压/高亮时叠半透明黑色遮罩，保持交互反馈。
 */
@Composable
internal fun Modifier.keyFaceBackground(
    color: Color,
    isPressed: Boolean = false,
    isHighlighted: Boolean = false,
): Modifier {
    val image = LocalKeyBackgroundImage.current
    if (image == null) return background(color)
    return drawBehind {
        drawRect(color)
        drawNinePatch(image.bitmap, image.ninePatch)
        when {
            isPressed -> drawRect(Color.Black.copy(alpha = 0.18f))
            isHighlighted -> drawRect(Color.Black.copy(alpha = 0.12f))
        }
    }
}

/** 在 DrawScope 内按九宫格绘制图片；固定角 1:1 像素显示，最近邻采样避免像素风发糊。 */
private fun DrawScope.drawNinePatch(image: ImageBitmap, info: NinePatchInfo) {
    val dstW = size.width.roundToInt()
    val dstH = size.height.roundToInt()
    if (dstW <= 0 || dstH <= 0 || info.contentWidth <= 0 || info.contentHeight <= 0) return
    val dstXs = splitAxis(dstW, info.left, info.right)
    val dstYs = splitAxis(dstH, info.top, info.bottom)
    val srcXStarts = intArrayOf(info.border, info.border + info.left, info.border + info.left + info.stretchWidth)
    val srcXWidths = intArrayOf(info.left, info.stretchWidth, info.right)
    val srcYStarts = intArrayOf(info.border, info.border + info.top, info.border + info.top + info.stretchHeight)
    val srcYHeights = intArrayOf(info.top, info.stretchHeight, info.bottom)
    var dstY = 0
    for (row in 0..2) {
        val dstHPart = dstYs[row]
        val srcH = srcYHeights[row]
        if (dstHPart > 0 && srcH > 0) {
            var dstX = 0
            for (col in 0..2) {
                val dstWPart = dstXs[col]
                val srcW = srcXWidths[col]
                if (dstWPart > 0 && srcW > 0) {
                    drawImage(
                        image = image,
                        srcOffset = IntOffset(srcXStarts[col], srcYStarts[row]),
                        srcSize = IntSize(srcW, srcH),
                        dstOffset = IntOffset(dstX, dstY),
                        dstSize = IntSize(dstWPart, dstHPart),
                        filterQuality = FilterQuality.None,
                    )
                }
                dstX += dstWPart
            }
        }
        dstY += dstHPart
    }
}

/** 目标尺寸切分为 [固定起点, 可拉伸中段, 固定终点]；目标过小时按比例压缩固定段。 */
private fun splitAxis(total: Int, start: Int, end: Int): IntArray {
    if (total <= 0) return intArrayOf(0, 0, 0)
    val fixed = start + end
    if (fixed <= 0) return intArrayOf(0, total, 0)
    if (total >= fixed) return intArrayOf(start, total - fixed, end)
    val scale = total.toFloat() / fixed
    val a = (start * scale).roundToInt().coerceIn(0, total)
    val c = (end * scale).roundToInt().coerceIn(0, total - a)
    return intArrayOf(a, 0, total - a - c)
}
