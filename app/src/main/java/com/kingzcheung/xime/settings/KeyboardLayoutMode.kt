package com.kingzcheung.xime.settings

/**
 * 键盘布局模式（手机 / 平板设备档）。
 *
 * AUTO 按当前屏幕最小宽度自动切换（折叠屏展开 → 平板、折叠 → 手机）；
 * PHONE / TABLET 强制使用对应键盘布局，满足折叠屏用户内外屏保持一致排布的需求。
 */
enum class KeyboardLayoutMode(val value: String) {
    AUTO("auto"),
    PHONE("phone"),
    TABLET("tablet");

    companion object {
        fun fromValue(value: String?): KeyboardLayoutMode =
            entries.firstOrNull { it.value == value?.trim()?.lowercase() } ?: AUTO
    }
}

/** 判定为平板/大屏的最小宽度阈值（dp，对应 sw600dp）。 */
const val TABLET_SMALLEST_WIDTH_DP: Int = 600

/** 按布局模式解析当前是否使用平板键盘布局。 */
fun resolveIsTabletLayout(smallestScreenWidthDp: Int, mode: KeyboardLayoutMode): Boolean =
    when (mode) {
        KeyboardLayoutMode.AUTO -> smallestScreenWidthDp >= TABLET_SMALLEST_WIDTH_DP
        KeyboardLayoutMode.PHONE -> false
        KeyboardLayoutMode.TABLET -> true
    }
