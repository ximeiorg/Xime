package com.kingzcheung.xime.ui.keyboard

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.request.ImageRequest
import com.kingzcheung.xime.keyboard.ToolbarButtonItem

/**
 * 工具栏按钮图标统一渲染：内置按钮用 ImageVector 图标；
 * 插件按钮优先显示其资源图标（本地文件，coil 加载），无图标用 label 文字兜底。
 * 配置了自定义图标（[overrideIconSrc]）时优先绘制自定义资源，未配置或加载失败回退默认图标。
 */
@Composable
fun ToolbarButtonIcon(
    item: ToolbarButtonItem,
    tint: Color,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    fontSize: TextUnit = 16.sp,
    overrideIconSrc: String? = null,
    overrideIconTint: Color? = null,
) {
    val desc = contentDescription ?: item.label
    val overridePainter = rememberCandidateIconPainter(overrideIconSrc)
    if (overridePainter != null && overridePainter.state is AsyncImagePainter.State.Success) {
        Image(
            painter = overridePainter,
            contentDescription = desc,
            modifier = modifier,
            contentScale = ContentScale.Fit,
            colorFilter = overrideIconTint?.let { ColorFilter.tint(it) },
        )
        return
    }
    when (item) {
        is ToolbarButtonItem.Builtin -> Icon(
            imageVector = item.button.icon,
            contentDescription = desc,
            tint = tint,
            modifier = modifier,
        )
        is ToolbarButtonItem.Plugin -> {
            val context = LocalContext.current
            val icon = item.icon
            when {
                icon?.assetName != null -> AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(icon.assetName)
                        .crossfade(true)
                        .build(),
                    contentDescription = desc,
                    modifier = modifier,
                    contentScale = ContentScale.Fit,
                )
                else -> Box(modifier = modifier, contentAlignment = Alignment.Center) {
                    Text(
                        text = icon?.text ?: item.label,
                        color = tint,
                        fontSize = fontSize,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}