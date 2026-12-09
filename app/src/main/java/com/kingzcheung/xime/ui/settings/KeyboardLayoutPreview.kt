package com.kingzcheung.xime.ui.settings

import android.content.Context
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.SvgDecoder
import coil.request.ImageRequest

/**
 * 向导可选的键盘布局。
 *
 * [previewAsset] 是从真机截图生成的矢量预览（见 xime-layouts 仓库
 * `scripts/gen-preview-svg.py`），放在 `assets/layout_previews/`：
 * 键位、键宽、圆角、配色都量自截图，比手工画更接近真机。
 */
enum class KeyboardLayoutPreset(
    val id: String,
    val previewAsset: String,
    /** 选中后写入 rime 目录的 `xime.custom.yaml` 模板；默认布局为 null（不写文件）。 */
    val presetAsset: String?,
) {
    /** Xime 原生：底行 ?123 · ，· 空格 · 中英 · 换行。 */
    Default("default", "layout_previews/default.svg", null),

    /** 搜狗风格：底行 符 · 123 · ，· 空格 · 。· 中英 · 发送。 */
    Sougou("sougou", "layout_previews/sougou.svg", "layout_presets/sougou.yaml"),

    /** 微信风格：宽 123 与宽换行、中灰功能键。 */
    WeType("wetype", "layout_previews/wetype.svg", "layout_presets/wetype.yaml"),

    /** Gboard 风格：中英在空格左侧、句号在右侧，?123 与换行是圆键。 */
    Gboard("gboard", "layout_previews/gboard.svg", "layout_presets/gboard.yaml"),
}

/** SVG 预览专用 Coil 加载器（Coil 2 需要显式注册 SvgDecoder）。 */
private object LayoutPreviewLoader {
    @Volatile
    private var loader: ImageLoader? = null

    fun of(context: Context): ImageLoader =
        loader ?: synchronized(this) {
            loader ?: ImageLoader.Builder(context.applicationContext)
                .components { add(SvgDecoder.Factory()) }
                .build()
                .also { loader = it }
        }
}

/** 键盘布局预览：直接显示该布局的矢量缩略图。 */
@Composable
fun KeyboardLayoutPreview(
    preset: KeyboardLayoutPreset,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val imageLoader = remember(context) { LayoutPreviewLoader.of(context) }
    val request = remember(context, preset) {
        ImageRequest.Builder(context)
            .data("file:///android_asset/${preset.previewAsset}")
            .build()
    }
    AsyncImage(
        model = request,
        imageLoader = imageLoader,
        contentDescription = null,
        contentScale = ContentScale.FillWidth,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp)),
    )
}
