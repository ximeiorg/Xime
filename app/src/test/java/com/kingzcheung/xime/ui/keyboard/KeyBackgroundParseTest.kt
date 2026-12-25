package com.kingzcheung.xime.ui.keyboard

import org.junit.Assert.assertEquals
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
}
