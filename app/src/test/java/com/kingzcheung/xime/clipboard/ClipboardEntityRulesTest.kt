package com.kingzcheung.xime.clipboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardEntityRulesTest {

    private fun extracted(text: String): List<String> =
        ClipboardEntityRules.extract(text).map { text.substring(it.start, it.end) }

    @Test
    fun `识别带分隔符手机号和十一位手机号`() {
        assertEquals(listOf("138-0013-8000"), extracted("电话：138-0013-8000"))
        assertEquals(listOf("13800138000"), extracted("手机13800138000联系"))
        assertEquals(listOf("+86 13800138000"), extracted("+86 13800138000"))
        assertEquals(listOf("138 0013 8000"), extracted("138 0013 8000"))
    }

    @Test
    fun `识别各种常见座机与客服号码格式`() {
        assertEquals(listOf("020-11223344"), extracted("电话：020-11223344"))
        assertEquals(listOf("020-1122-3344"), extracted("020-1122-3344"))
        assertEquals(listOf("020 1122 3344"), extracted("020 1122 3344"))
        assertEquals(listOf("020－11223344"), extracted("020－11223344"))
        assertEquals(listOf("020—11223344"), extracted("020—11223344"))
        assertEquals(listOf("(020)11223344"), extracted("(020)11223344"))
        assertEquals(listOf("020-11223344-123"), extracted("020-11223344-123"))
        assertEquals(listOf("400-123-4567"), extracted("400-123-4567"))
        assertEquals(listOf("+1 415 555 2671"), extracted("+1 415 555 2671"))
    }

    @Test
    fun `识别日期与时间且互不吞并`() {
        val text = "会议 2024-12-18 14:05"
        val spans = ClipboardEntityRules.extract(text)
        assertEquals(
            listOf("2024-12-18", "14:05"),
            spans.map { text.substring(it.start, it.end) },
        )
        assertEquals(
            listOf("date", "time"),
            spans.map { it.type },
        )
    }

    @Test
    fun `识别邮箱和 URL 并裁掉尾部标点`() {
        assertEquals(listOf("a.b+1@example.com"), extracted("邮箱：a.b+1@example.com。"))
        assertEquals(
            listOf("https://example.com/x1y2?a=1"),
            extracted("打开https://example.com/x1y2?a=1，谢谢"),
        )
    }

    @Test
    fun `识别金额与字母数字单号`() {
        assertEquals(listOf("¥128.50元"), extracted("共¥128.50元"))
        assertEquals(listOf("128.50元"), extracted("费用128.50元"))
        assertEquals(listOf("SF1234567890"), extracted("单号SF1234567890已发货"))
    }

    @Test
    fun `普通句子不误识别实体`() {
        assertTrue(ClipboardEntityRules.extract("对于这件事").isEmpty())
        assertTrue(ClipboardEntityRules.extract("电话：12345").isEmpty())
    }
}
