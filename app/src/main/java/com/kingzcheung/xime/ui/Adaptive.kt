package com.kingzcheung.xime.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kingzcheung.xime.settings.SettingsPreferences
import com.kingzcheung.xime.settings.resolveIsTabletLayout

/**
 * 自适应布局公共工具。
 *
 * 项目未引入 material3-window-size-class / androidx.window，这里用最稳定的
 * [LocalConfiguration.smallestScreenWidthDp] 作为判定依据：它对应 Android 的
 * sw600dp 资源限定符约定，且不受横竖屏切换与多窗口尺寸变化影响，适合做
 * “手机 / 平板”的粗粒度布局分叉。
 */

/**
 * 双栏布局断点：当前窗口宽度 ≥ 此值时用双栏（左导航 + 右内容），否则单栏。
 *
 * 与 [isTablet] 的区别：isTablet 按 sw600dp 设备分档、不随方向变化；
 * 此处按当前窗口实际宽度分档——手机横屏（640dp+）应得双栏，竖屏（~400dp）保持单栏。
 * 取 600 与 Material 窗口宽度 Medium 档对齐，且保证双栏后内容区仍有足够宽度
 * （左栏 260dp + 内容）。
 */
val TwoPaneMinWidth: Dp = 600.dp

/** 宽屏下正文/表单内容的最大宽度，避免行长过长与控件被拉伸。 */
val ContentMaxWidth: Dp = 560.dp

/**
 * 当前设备是否为平板/大屏。
 *
 * 默认按最小宽度判定（横竖屏切换时结果保持稳定）；
 * 用户可在「布局与显示 → 键盘布局模式」中强制手机 / 平板。
 */
@Composable
@ReadOnlyComposable
fun isTablet(): Boolean {
    val mode = SettingsPreferences.getKeyboardLayoutMode(LocalContext.current)
    return resolveIsTabletLayout(LocalConfiguration.current.smallestScreenWidthDp, mode)
}
