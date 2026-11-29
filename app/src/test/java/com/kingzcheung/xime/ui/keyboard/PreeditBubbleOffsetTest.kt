package com.kingzcheung.xime.ui.keyboard

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PreeditBubbleOffsetTest {

    @Test
    fun `普通位置贴在候选栏左上方`() {
        assertEquals(
            IntOffset(32, -50),
            preeditBubbleOffset(
                anchorBounds = IntRect(0, 0, 1080, 40),
                windowSize = IntSize(1080, 2412),
                popupContentSize = IntSize(100, 30),
                leftInsetPx = 32,
                gapPx = 20,
                screenMarginPx = 16,
            ),
        )
    }

    @Test
    fun `右缘超界时整体左移并保留屏幕边距`() {
        assertEquals(
            IntOffset(882, -50),
            preeditBubbleOffset(
                anchorBounds = IntRect(850, 0, 1080, 40),
                windowSize = IntSize(1080, 2412),
                popupContentSize = IntSize(150, 30),
                leftInsetPx = 32,
                gapPx = 20,
                screenMarginPx = 16,
            ),
        )
    }

    @Test
    fun `气泡比窗口还宽时贴左边且不产生负坐标`() {
        assertEquals(
            IntOffset(16, -50),
            preeditBubbleOffset(
                anchorBounds = IntRect(0, 0, 100, 40),
                windowSize = IntSize(100, 2412),
                popupContentSize = IntSize(150, 30),
                leftInsetPx = 32,
                gapPx = 20,
                screenMarginPx = 16,
            ),
        )
    }

    @Test
    fun `末尾光标负一不显示竖线`() {
        assertNull(preeditCaretDisplayOffset(caretOffset = -1, textLength = 5))
    }

    @Test
    fun `越界光标不显示竖线`() {
        assertNull(preeditCaretDisplayOffset(caretOffset = 5, textLength = 5))
        assertNull(preeditCaretDisplayOffset(caretOffset = 6, textLength = 5))
    }

    @Test
    fun `有效光标偏移原样显示`() {
        assertEquals(0, preeditCaretDisplayOffset(caretOffset = 0, textLength = 5))
        assertEquals(3, preeditCaretDisplayOffset(caretOffset = 3, textLength = 5))
        assertEquals(4, preeditCaretDisplayOffset(caretOffset = 4, textLength = 5))
    }
}
