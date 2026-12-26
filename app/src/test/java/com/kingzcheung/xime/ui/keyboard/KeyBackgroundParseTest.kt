package com.kingzcheung.xime.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import com.kingzcheung.xime.settings.BackgroundConfig
import com.kingzcheung.xime.settings.KeyboardKeyConfig
import org.junit.Test

class KeyBackgroundParseTest {

    @Test
    fun `非九宫格图片整图拉伸`() {
        val info = parseNinePatchInfo(width = 16, height = 12, isNinePatch = false) { _, _ -> false }
        assertEquals(0, info.border)
        assertEquals(16, info.contentWidth)
        assertEquals(12, info.contentHeight)
        assertEquals(0, info.left)
        assertEquals(16, info.stretchWidth)
        assertEquals(0, info.right)
        assertEquals(12, info.stretchHeight)
    }

    @Test
    fun `九宫格按上边与左边黑线切分`() {
        // 10x8 含 1px 边框，内容区 8x6；上边 x=3..5 可拉伸，左边 y=2..3 可拉伸
        val info = parseNinePatchInfo(width = 10, height = 8, isNinePatch = true) { x, y ->
            (y == 0 && x in 3..5) || (x == 0 && y in 2..3)
        }
        assertEquals(1, info.border)
        assertEquals(8, info.contentWidth)
        assertEquals(6, info.contentHeight)
        assertEquals(2, info.left)
        assertEquals(3, info.stretchWidth)
        assertEquals(3, info.right)
        assertEquals(1, info.top)
        assertEquals(2, info.stretchHeight)
        assertEquals(3, info.bottom)
    }

    @Test
    fun `九宫格没有引导线时内容区整体可拉伸并去掉边框`() {
        val info = parseNinePatchInfo(width = 10, height = 8, isNinePatch = true) { _, _ -> false }
        assertEquals(1, info.border)
        assertEquals(8, info.contentWidth)
        assertEquals(6, info.contentHeight)
        assertEquals(0, info.left)
        assertEquals(8, info.stretchWidth)
        assertEquals(0, info.right)
        assertEquals(0, info.top)
        assertEquals(6, info.stretchHeight)
        assertEquals(0, info.bottom)
    }

    @Test
    fun `非黑引导线不视为可拉伸区`() {
        // 只有纯黑 alpha=255 才算引导线；解析回调只对 x=4 返回 true
        val info = parseNinePatchInfo(width = 10, height = 8, isNinePatch = true) { x, y ->
            y == 0 && x == 4
        }
        assertEquals(3, info.left)
        assertEquals(1, info.stretchWidth)
        assertEquals(4, info.right)
    }

    @Test
    fun `键帽只有边框围出的内部区域填纯色`() {
        // 10x10：2..7 为闭合边框，边框外和边框内透明，仅内部 4x4 应填充
        val mask = computeKeyFillMask(10, 10, border = 0) { x, y ->
            if ((x in 2..7 && (y == 2 || y == 7)) || (y in 2..7 && (x == 2 || x == 7))) 255 else 0
        }
        assertTrue(mask[4 * 10 + 4])
        assertTrue(mask[5 * 10 + 6])
        assertFalse(mask[0])
        assertFalse(mask[2 * 10 + 2])
        assertEquals(16, mask.count { it })
    }

    @Test
    fun `无封闭边框或整图不透明时不做内部填充`() {
        val open = computeKeyFillMask(10, 10, border = 0) { x, _ -> if (x == 2) 255 else 0 }
        assertEquals(0, open.count { it })
        val opaque = computeKeyFillMask(10, 10, border = 0) { _, _ -> 255 }
        assertEquals(0, opaque.count { it })
    }

    @Test
    fun `九宫格引导边不参与内部填充`() {
        val mask = computeKeyFillMask(12, 12, border = 1) { x, y ->
            val frame = (x in 3..8 && (y == 3 || y == 8)) || (y in 3..8 && (x == 3 || x == 8))
            when {
                x == 0 && y in 4..6 -> 255
                y == 0 && x in 4..6 -> 255
                frame -> 255
                else -> 0
            }
        }
        assertTrue(mask[5 * 12 + 5])
        assertFalse(mask[0])
        assertFalse(mask[1 * 12 + 1])
        assertEquals(16, mask.count { it })
    }

    @Test
    fun `功能键键帽背景图按明暗解析并可回退`() {
        val keyConfig = KeyboardKeyConfig(
            backgroundImageSpecial = "themes/snow/key_fn.9.png",
            backgroundImageSpecialDark = "themes/snow/key_fn_dark.9.png",
        )
        assertEquals("themes/snow/key_fn.9.png", resolveSpecialKeyBackgroundSource(false, keyConfig))
        assertEquals("themes/snow/key_fn_dark.9.png", resolveSpecialKeyBackgroundSource(true, keyConfig))
        // 暗色未配置时回退亮色
        val lightOnly = KeyboardKeyConfig(backgroundImageSpecial = "themes/snow/key_fn.9.png")
        assertEquals("themes/snow/key_fn.9.png", resolveSpecialKeyBackgroundSource(true, lightOnly))
        // 未配置返回 null，功能键沿用普通键帽图
        assertEquals(null, resolveSpecialKeyBackgroundSource(false, KeyboardKeyConfig()))
    }

    @Test
    fun `配色方案键帽背景图优先于全局配置`() {
        val keyConfig = KeyboardKeyConfig(backgroundImage = "themes/a/key.9.png", backgroundImageDark = "themes/a/key_dark.9.png")
        val scheme = BackgroundConfig(type = "image", src = "themes/b/key.9.png", srcDark = "themes/b/key_dark.9.png")
        assertEquals("themes/b/key.9.png", resolveKeyBackgroundSource(scheme, false, keyConfig))
        assertEquals("themes/b/key_dark.9.png", resolveKeyBackgroundSource(scheme, true, keyConfig))
        assertEquals("themes/a/key.9.png", resolveKeyBackgroundSource(null, false, keyConfig))
        assertEquals("themes/a/key_dark.9.png", resolveKeyBackgroundSource(BackgroundConfig(type = "solid"), true, keyConfig))
    }
}
