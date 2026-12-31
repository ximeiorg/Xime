package com.kingzcheung.xime.ui.keyboard

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kingzcheung.xime.settings.BackgroundConfig
import com.kingzcheung.xime.settings.KeyboardKeyConfig
import com.kingzcheung.xime.settings.KeysConfigHelper
import androidx.compose.ui.unit.dp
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

/** 已解码的键帽九宫格背景图；[fillMask] 为边框内部填充区（整图不透明时退回完整轮廓），[shadowMask] 为键帽完整轮廓。 */
internal data class KeyBackgroundImage(
    val bitmap: ImageBitmap,
    val ninePatch: NinePatchInfo,
    val fillMask: ImageBitmap?,
    val shadowMask: ImageBitmap?,
)

private const val KEY_FILL_ALPHA_BARRIER = 64
private const val KEY_FILL_MIN_RATIO = 0.05f

/**
 * 计算被不透明边框包围的内部填充区蒙版（纯函数）。
 * 从内容区边缘对 alpha < [KEY_FILL_ALPHA_BARRIER] 的像素做连通扩散，未到达的透明区即键帽内部；
 * 无封闭边框（如图片本身不透明或仅有开放线条）或内部过小时返回空蒙版，调用方回退纯色铺满。
 */
internal fun computeKeyFillMask(
    width: Int,
    height: Int,
    border: Int,
    alphaAt: (x: Int, y: Int) -> Int,
): BooleanArray {
    val mask = BooleanArray(width * height)
    val inset = border.coerceIn(0, minOf(width, height) - 1)
    val left = inset
    val right = width - 1 - inset
    val top = inset
    val bottom = height - 1 - inset
    if (right <= left || bottom <= top) return mask
    val reachable = BooleanArray(width * height)
    val queue = IntArray(width * height)
    var head = 0
    var tail = 0
    fun isFillable(x: Int, y: Int) = alphaAt(x, y) < KEY_FILL_ALPHA_BARRIER
    fun push(x: Int, y: Int) {
        val index = y * width + x
        if (!reachable[index] && isFillable(x, y)) {
            reachable[index] = true
            queue[tail++] = index
        }
    }
    for (x in left..right) {
        push(x, top)
        push(x, bottom)
    }
    for (y in top..bottom) {
        push(left, y)
        push(right, y)
    }
    while (head < tail) {
        val index = queue[head++]
        val x = index % width
        val y = index / width
        if (x > left) push(x - 1, y)
        if (x < right) push(x + 1, y)
        if (y > top) push(x, y - 1)
        if (y < bottom) push(x, y + 1)
    }
    var interior = 0
    for (y in top..bottom) {
        for (x in left..right) {
            val index = y * width + x
            if (!reachable[index] && isFillable(x, y)) {
                mask[index] = true
                interior++
            }
        }
    }
    val total = (right - left + 1) * (bottom - top + 1)
    if (interior < total * KEY_FILL_MIN_RATIO) return BooleanArray(width * height)
    return mask
}

private fun BooleanArray.toMaskBitmap(width: Int, height: Int): ImageBitmap {
    val maskPixels = IntArray(width * height) { if (this[it]) 0xFFFFFFFF.toInt() else 0 }
    return Bitmap.createBitmap(maskPixels, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** 由透明中心边框图生成填充区蒙版与键帽轮廓蒙版；无有效内部区时返回 null。 */
private fun buildKeyMasks(bitmap: Bitmap, border: Int): Pair<ImageBitmap?, ImageBitmap?> {
    val width = bitmap.width
    val height = bitmap.height
    val pixels = IntArray(width * height)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    val fill = computeKeyFillMask(width, height, border) { x, y ->
        (pixels[y * width + x] ushr 24) and 0xFF
    }
    val hasFill = fill.any { it }
    val silhouette = BooleanArray(width * height) { index ->
        fill[index] || ((pixels[index] ushr 24) and 0xFF) >= 8
    }
    if (silhouette.none { it }) return null to null
    // 不透明整图没有可填充的透明中心：改用完整轮廓作蒙版，按压遮罩才不会退化成直角矩形
    val mask = if (hasFill) fill else silhouette
    return mask.toMaskBitmap(width, height) to silhouette.toMaskBitmap(width, height)
}

/** 从键盘上下文加载的键帽背景图；未配置时 null，所有按键回退纯色键帽。 */
internal val LocalKeyBackgroundImage = staticCompositionLocalOf<KeyBackgroundImage?> { null }

/** 功能键专用键帽背景图；未配置时 null，功能键沿用 [LocalKeyBackgroundImage]。 */
internal val LocalSpecialKeyBackgroundImage = staticCompositionLocalOf<KeyBackgroundImage?> { null }


/**
 * 键帽投影：存在键帽图时按键帽轮廓九宫格绘制，避免矩形投影从切角/透明边外露出而成第二层底色；
 * 否则沿用矩形/自定义圆角投影。
 */
@Composable
internal fun keyCapShadowModifier(
    enabled: Boolean,
    backgroundColor: Color,
    shadowElevation: Dp,
    shadowShapeRadius: Dp,
): Modifier {
    val density = LocalDensity.current
    val image = LocalKeyBackgroundImage.current
    val shadowMask = image?.shadowMask
    return remember(enabled, backgroundColor, shadowElevation, shadowShapeRadius, density, image) {
        if (!enabled) return@remember Modifier
        val offsetPx = with(density) { shadowElevation.toPx() }
        val cornerPx = with(density) { shadowShapeRadius.toPx() }
        val color = crispShadowColor(backgroundColor)
        if (image != null && shadowMask != null) {
            Modifier.drawBehind {
                translate(top = offsetPx) {
                    drawNinePatch(shadowMask, image.ninePatch, ColorFilter.tint(color))
                }
            }
        } else {
            Modifier.drawBehind {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(0f, offsetPx),
                    size = size,
                    cornerRadius = CornerRadius(cornerPx),
                )
            }
        }
    }
}

/** 当前配色方案声明的键帽背景图优先于全局 `keyboard.key.background_image`。 */
internal fun resolveKeyBackgroundSource(
    schemeBackground: BackgroundConfig?,
    isDarkTheme: Boolean,
    keyConfig: KeyboardKeyConfig,
): String? {
    val schemeSrc = schemeBackground
        ?.takeIf { it.type == "image" }
        ?.let { if (isDarkTheme) it.srcDark ?: it.src else it.src }
        ?.trim()?.takeIf { it.isNotEmpty() }
    val globalSrc = (if (isDarkTheme) keyConfig.backgroundImageDark ?: keyConfig.backgroundImage else keyConfig.backgroundImage)
        ?.trim()?.takeIf { it.isNotEmpty() }
    return schemeSrc ?: globalSrc
}

/** 功能键专用键帽背景图来源（`keyboard.key.background_image_special(_dark)`）。 */
internal fun resolveSpecialKeyBackgroundSource(
    isDarkTheme: Boolean,
    keyConfig: KeyboardKeyConfig,
): String? {
    val raw = if (isDarkTheme) {
        keyConfig.backgroundImageSpecialDark ?: keyConfig.backgroundImageSpecial
    } else {
        keyConfig.backgroundImageSpecial
    }
    return raw?.trim()?.takeIf { it.isNotEmpty() }
}

private fun decodeKeyBackgroundImage(context: android.content.Context, src: String): KeyBackgroundImage? =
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
                val (fillMask, shadowMask) = buildKeyMasks(bitmap, ninePatch.border)
                KeyBackgroundImage(
                    bitmap = bitmap.asImageBitmap(),
                    ninePatch = ninePatch,
                    fillMask = fillMask,
                    shadowMask = shadowMask,
                )
            }
        }
    }.getOrNull()

/** 按当前配色方案/明暗主题加载键帽背景图；配置加载完成或换肤时刷新。 */
@Composable
internal fun rememberKeyBackgroundImage(isDarkTheme: Boolean, themeId: String? = null): KeyBackgroundImage? {
    val context = LocalContext.current
    val configVersion by KeysConfigHelper.configVersion.collectAsStateWithLifecycle()
    val keyConfig = remember(configVersion) { KeysConfigHelper.getKeyboardKeyConfig() }
    val schemeBackground = remember(configVersion, themeId) {
        themeId?.let { KeysConfigHelper.loadColorSchemes(context)[it]?.keyBackground }
    }
    val src = resolveKeyBackgroundSource(schemeBackground, isDarkTheme, keyConfig) ?: return null
    return remember(context, src, configVersion) { decodeKeyBackgroundImage(context, src) }
}

/** 按明暗主题加载功能键专用键帽背景图；未配置时返回 null（功能键沿用普通键帽图）。 */
@Composable
internal fun rememberSpecialKeyBackgroundImage(isDarkTheme: Boolean): KeyBackgroundImage? {
    val context = LocalContext.current
    val configVersion by KeysConfigHelper.configVersion.collectAsStateWithLifecycle()
    val keyConfig = remember(configVersion) { KeysConfigHelper.getKeyboardKeyConfig() }
    val src = resolveSpecialKeyBackgroundSource(isDarkTheme, keyConfig) ?: return null
    return remember(context, src, configVersion) { decodeKeyBackgroundImage(context, src) }
}

/** 按键级键帽背景图（`keys.<id>.background_image(_dark)`）；未配置返回 null。 */
@Composable
internal fun rememberKeyBackgroundImageOverride(src: String?): KeyBackgroundImage? {
    if (src.isNullOrBlank()) return null
    val context = LocalContext.current
    val configVersion by KeysConfigHelper.configVersion.collectAsStateWithLifecycle()
    return remember(context, src, configVersion) { decodeKeyBackgroundImage(context, src) }
}

/** 用按键级键帽图覆盖当前 LocalKeyBackgroundImage；未配置时保持原图。 */
@Composable
internal fun KeyBackgroundOverride(src: String?, content: @Composable () -> Unit) {
    val override = rememberKeyBackgroundImageOverride(src)
    if (override == null) {
        content()
    } else {
        CompositionLocalProvider(LocalKeyBackgroundImage provides override) { content() }
    }
}

/**
 * 键帽背景：配置了九宫格图时只在边框内部铺纯色 [color]（避免纯色溢出切角），
 * 再按九宫格绘制图片；透明中心露出键帽底色（可保留 ?123 / 回车等按键级配色）。
 * 未配置键帽图时完全沿用纯色；按压/高亮时在填充区叠半透明黑色遮罩。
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
        val mask = image.fillMask
        if (mask == null) {
            drawRect(color)
        } else {
            drawNinePatch(mask, image.ninePatch, ColorFilter.tint(color))
        }
        drawNinePatch(image.bitmap, image.ninePatch)
        when {
            isPressed -> fillKeyMask(mask, image, Color.Black.copy(alpha = 0.18f))
            isHighlighted -> fillKeyMask(mask, image, Color.Black.copy(alpha = 0.12f))
        }
    }
}

private fun DrawScope.fillKeyMask(mask: ImageBitmap?, image: KeyBackgroundImage, color: Color) {
    if (mask == null) {
        drawRect(color)
    } else {
        drawNinePatch(mask, image.ninePatch, ColorFilter.tint(color))
    }
}

/** 在 DrawScope 内按九宫格绘制图片；固定角 1:1 像素显示，最近邻采样避免像素风发糊。 */
private fun DrawScope.drawNinePatch(
    image: ImageBitmap,
    info: NinePatchInfo,
    colorFilter: ColorFilter? = null,
) {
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
                        colorFilter = colorFilter,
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
