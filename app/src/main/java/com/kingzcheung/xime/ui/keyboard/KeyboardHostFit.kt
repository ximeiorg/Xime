package com.kingzcheung.xime.ui.keyboard

/**
 * 键盘内容与「宿主承载区」的尺寸协商（承载区 = IME 窗口 `android.R.id.inputArea` 实测高度）。
 *
 * 手机、平板上 IME 窗口是整屏：按屏高百分比算出的键盘期望高度（含底部留白、撑高面板）
 * 恒小于承载区，[fitContentHeightDp] 恒返回期望值本身 → 这些设备行为完全不变。
 *
 * 独立 IME 面板（如 Horizon OS 给输入法的悬浮面板）只给键盘一段区域，
 * 而 `configuration` 仍上报整块虚拟屏（Quest 3 实测 3302×1766dp、density 1.25，
 * 承载区却只有 1250×625px ≈ 1000×500dp）。按屏高百分比算出的 825dp 超出承载区后，
 * 容器贴底对齐会把顶边推到 y=-428px，只剩最后两行可见。
 *
 * 约束只有一条：**同一承载区内的所有内容（键盘本体 + 底部留白 + 撑高面板）共同服从
 * 承载区高度**。键盘本体装得下不能证明加上工具面板也装得下，所以不做分段豁免。
 */
object KeyboardHostFit {

    /**
     * 键盘本体最小可用高度（dp）。
     *
     * 空间实在不够时（例如小屏横屏同时开快捷发送 + 工具面板），宁可让撑高面板溢出，
     * 也不把按键压到没法点击 —— 物理限制只能降级，不能把键盘压没。
     */
    const val MIN_CONTENT_HEIGHT_DP = 120

    /** 快捷发送表单的期望高度（dp）。空间不够时由 [fitOverlayPanelHeightDp] 降低。 */
    const val QUICK_SEND_FORM_HEIGHT_DP = 200

    /**
     * 把键盘内容期望高度夹取到宿主可用预算内。
     *
     * @param requestedDp 键盘本体期望高度（不含底部留白与撑高面板）
     * @param hostHeightDp 承载区高度（dp）；`<= 0` 表示尚未测得，不做约束
     * @param reservedDp 键盘本体之外固定占用的高度：底部留白 + 系统 inset 留白（+ 浮动拖动条）
     * @param extraPanelDp 撑高面板高度（快捷发送 / 工具面板）
     */
    fun fitContentHeightDp(
        requestedDp: Int,
        hostHeightDp: Int,
        reservedDp: Int,
        extraPanelDp: Int = 0,
    ): Int {
        if (hostHeightDp <= 0) return requestedDp
        val budget = (hostHeightDp - reservedDp - extraPanelDp).coerceAtLeast(0)
        val floor = minOf(requestedDp, MIN_CONTENT_HEIGHT_DP)
        return requestedDp.coerceAtMost(budget).coerceAtLeast(floor)
    }

    /**
     * 撑高面板实际能长多高：**键盘永不压缩，面板只用键盘剩下的空间**（可以为 0）。
     *
     * 面板曾是固定 200dp，小屏横屏（可用 363dp）里正好把键盘压到 138dp —— 三行按键被裁切。
     * 现在面板高度 = `min(期望, 承载区 − 留白 − 键盘期望)`，没有下限：
     * 空间不够时面板变矮、极端情况下矮到不可用，也绝不从键盘那里借高度。
     * 因为面板 ≤ 剩余空间，[fitContentHeightDp] 的预算恒 ≥ 键盘期望 → 键盘本体恒不被夹取。
     *
     * 横屏手机因此拿到较矮的面板，平板横屏空间富余仍拿满 200dp，无需按方向禁用入口。
     *
     * @param preferredDp 面板期望高度
     * @param hostHeightDp 承载区高度（dp）；`<= 0` 表示尚未测得，不压缩
     * @param requestedKeyboardDp 键盘本体期望高度
     * @param reservedDp 底部留白 + 系统 inset 留白
     */
    fun fitOverlayPanelHeightDp(
        preferredDp: Int,
        hostHeightDp: Int,
        requestedKeyboardDp: Int,
        reservedDp: Int,
    ): Int {
        if (hostHeightDp <= 0) return preferredDp
        val available = hostHeightDp - reservedDp - requestedKeyboardDp
        return preferredDp.coerceAtMost(available.coerceAtLeast(0))
    }

    /**
     * 承载区是否比键盘期望高度还小 —— 说明 `configuration` 上报的屏高不代表实际可用空间
     * （独立 IME 面板、极小窗口）。此时依赖屏幕尺寸的「浮动键盘」「键盘调节」都不可用。
     */
    fun isHostConstrained(requestedDp: Int, hostHeightDp: Int): Boolean =
        hostHeightDp > 0 && requestedDp > hostHeightDp

    /**
     * 当前承载区高度是否只是我们自己撑起来的输入法窗口高度。
     *
     * 窗口模糊开启时输入法窗口被压到内容高度（`window.attributes.height` 被显式设过），
     * `inputArea` 随后报告的就是这个高度，不能再把它当成宿主可用预算——否则快捷发送/
     * 工具面板一打开，就会从预算里再扣一次面板高度，把键盘本体压扁。
     *
     * 判据只看「窗口高度被显式设置且等于实测承载区」，**不比对内容高度**：`onHeightApplied`
     * 写入内容高度晚于 View 层 layout，用内容高度比对会在换手那一帧判成「非自撑」，
     * 于是把自己的窗口高度当成宿主预算；之后预算恒等于自身高度 → 键盘高度再也长不回来
     * （表现为快捷发送打开后键盘被永久压到 ~140dp，三行按键被裁切）。
     */
    fun isSelfSizedWindowHeight(
        hostHeightPx: Int,
        requestedWindowHeightPx: Int,
    ): Boolean = hostHeightPx > 0 &&
        requestedWindowHeightPx > 0 &&
        requestedWindowHeightPx == hostHeightPx
}
