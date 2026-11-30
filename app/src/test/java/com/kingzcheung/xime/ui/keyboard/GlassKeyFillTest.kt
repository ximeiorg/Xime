package com.kingzcheung.xime.ui.keyboard

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 玻璃键帽的填充与按压反馈。
 *
 * 回归点：按下曾经写成 `copy(alpha = 0.7f)`，键帽上限 62% 时按下/未按下都被压到 62%，
 * 九键主键因此完全没有按下效果。按下必须基于封顶后的 alpha 再压一档。
 */
class GlassKeyFillTest {

    private fun assertAlpha(expected: Float, color: Color) =
        assertEquals(expected, color.alpha, 1e-2f)

    @Test
    fun `clamp caps opaque color at limit`() {
        assertAlpha(0.62f, clampKeyAlpha(Color.White, 0.62f))
    }

    @Test
    fun `clamp leaves color untouched when glass disabled`() {
        assertAlpha(1f, clampKeyAlpha(Color.White, 1f))
    }

    @Test
    fun `clamp leaves already translucent color untouched`() {
        assertAlpha(0.3f, clampKeyAlpha(Color.White.copy(alpha = 0.3f), 0.62f))
    }

    @Test
    fun `pressed fill darkens key face under glass cap`() {
        val idle = clampKeyAlpha(Color.White, 0.62f)
        val pressed = pressedKeyFill(Color.White, 0.62f)
        assertTrue("按下必须比未按下更暗", pressed.red < idle.red - 0.2f)
        assertAlpha(0.62f, pressed)  // 玻璃态不动 alpha，靠压暗出反馈
    }

    @Test
    fun `pressed fill darkens accent key too`() {
        val accent = Color(0xFF3B6EF6)
        val pressed = pressedKeyFill(accent, 0.62f)
        assertTrue(pressed.red < accent.red)
        assertTrue(pressed.blue < accent.blue)
    }

    @Test
    fun `pressed fill darkens dark theme key`() {
        // 暗色主题键帽 0x60FFFFFF（38% 白）会被按底板比例压到更低
        val darkKey = Color.White.copy(alpha = 0.6f)
        val idle = clampKeyAlpha(darkKey, 0.36f)
        val pressed = pressedKeyFill(darkKey, 0.36f)
        assertTrue("暗色主题同样要有反馈", pressed.red < idle.red - 0.2f)
    }

    @Test
    fun `non glass press keeps legacy seventy percent`() {
        val pressed = pressedKeyFill(Color.White, 1f)
        assertAlpha(0.7f, pressed)
        assertEquals(1f, pressed.red, 1e-2f)  // 非玻璃态不压暗
    }

    @Test
    fun `non glass swipe key press keeps absolute seventy percent`() {
        // 暗色主题键帽 36% 白：按下要更亮（0.70），不能变成乘法后的 0.25
        assertAlpha(0.7f, translucentPressFill(Color.White.copy(alpha = 0.36f)))
    }
}
