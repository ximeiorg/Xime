package com.kingzcheung.xime.clipboard

import com.kingzcheung.xime.data.db.ClipboardEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardCandidateBuilderTest {

    private fun text(id: Long, value: String) = ClipboardItem(id = id, text = value)

    private fun image(id: Long) = ClipboardItem(
        id = id,
        text = "",
        type = ClipboardEntry.TYPE_IMAGE,
        imagePath = "clipboard_images/$id.png",
        imageHash = "hash$id",
    )

    @Test
    fun `混合文本与数字时自动拆出文本和数字片段`() {
        val candidates = ClipboardCandidateBuilder.build(listOf(text(1, "电话：12345")))

        assertEquals(
            listOf("电话：12345", "电话", "12345"),
            candidates.map { it.label },
        )
        assertEquals(
            listOf("电话：12345", "电话", "12345"),
            candidates.map { it.commitText },
        )
        assertEquals(List(3) { 1L }, candidates.map { it.sourceItemId })
        assertTrue(candidates.none { it.isImage })
    }

    @Test
    fun `纯中文句子不逐字拆分且不重复原文候选`() {
        val candidates = ClipboardCandidateBuilder.build(listOf(text(1, "对于这件事")))

        assertEquals(1, candidates.size)
        assertEquals("对于这件事", candidates[0].commitText)
    }

    @Test
    fun `英文按空白拆词且字母与数字分开`() {
        val parts = ClipboardCandidateBuilder.splitTextParts("order abc123 456")

        assertEquals(listOf("order", "abc", "123", "456"), parts)
    }

    @Test
    fun `标点与空白只作分隔且重复片段去重`() {
        assertEquals(listOf("12", "34"), ClipboardCandidateBuilder.splitTextParts("12，12:34"))
        assertEquals(emptyList<String>(), ClipboardCandidateBuilder.splitTextParts("，。！？  "))
    }

    @Test
    fun `长文本标签截断但上屏仍为全文`() {
        val longText = "电话：1234567890"
        val candidates = ClipboardCandidateBuilder.build(listOf(text(1, longText)))

        assertEquals("电话：12345...", candidates[0].label)
        assertEquals(longText, candidates[0].commitText)
        assertEquals("12345678...", candidates.last().label)
        assertEquals("1234567890", candidates.last().commitText)
    }

    @Test
    fun `手机号整段抽出且不被拆碎`() {
        val candidates = ClipboardCandidateBuilder.build(listOf(text(1, "电话：138-0013-8000")))

        assertEquals(
            listOf("电话：138-0013-8000", "138-0013-8000", "电话"),
            candidates.map { it.commitText },
        )
    }

    @Test
    fun `系统返回电话号码子片段时保留完整号码`() {
        val text = "tel:020-11223344"
        val subStart = text.indexOf("11223344")
        val systemSpans = listOf(
            ClipboardEntitySpan(subStart, text.length, "phone", 0.9f)
        )
        val candidates = ClipboardCandidateBuilder.build(
            listOf(text(1, text)),
            entitySpans = mapOf(1L to systemSpans),
        )

        assertEquals(
            listOf("tel:020-11223344", "020-11223344", "tel"),
            candidates.map { it.commitText },
        )
        assertTrue(candidates.none { it.commitText == "11223344" })
    }

    @Test
    fun `URL 内的日期不会被重复抽出`() {
        val candidates = ClipboardCandidateBuilder.build(
            listOf(text(1, "visit https://a.com/2024-12-18 now"))
        )

        assertEquals(
            listOf("visit https://a.com/2024-12-18 now", "https://a.com/2024-12-18", "visit", "now"),
            candidates.map { it.commitText },
        )
        assertTrue(candidates.none { it.commitText == "2024-12-18" })
    }

    @Test
    fun `URL 整段抽出且其余文本仍可拆`() {
        val candidates = ClipboardCandidateBuilder.build(
            listOf(text(1, "访问 https://a.com/x1y2 了解"))
        )

        assertEquals(
            listOf("访问 https://a.com/x1y2 了解", "https://a.com/x1y2", "访问", "了解"),
            candidates.map { it.commitText },
        )
    }

    @Test
    fun `系统实体与正则结果合并去重`() {
        val text = "联系 a.b@example.com 或 2024-12-18"
        val start = text.indexOf("a.b@example.com")
        val systemSpans = listOf(
            ClipboardEntitySpan(start, start + "a.b@example.com".length, "email", 0.9f)
        )
        val candidates = ClipboardCandidateBuilder.build(
            listOf(text(1, text)),
            entitySpans = mapOf(1L to systemSpans),
        )

        assertEquals(
            listOf(text, "a.b@example.com", "2024-12-18", "联系", "或"),
            candidates.map { it.commitText },
        )
    }

    @Test
    fun `单条记录候选数量有上限且原文优先`() {
        val text = "one two three four five six seven eight nine ten"
        val candidates = ClipboardCandidateBuilder.build(listOf(text(1, text)))

        assertEquals(ClipboardCandidateBuilder.MAX_CANDIDATES_PER_ITEM, candidates.size)
        assertEquals(text, candidates.first().commitText)
        assertEquals("one", candidates[1].commitText)
    }

    @Test
    fun `图片条目保留图片本体且标签为空`() {
        val candidates = ClipboardCandidateBuilder.build(listOf(image(7), text(8, "A1")))

        assertEquals(listOf("", "A1", "A", "1"), candidates.map { it.label })
        assertEquals(7L, candidates[0].sourceItemId)
        assertEquals(7L, candidates[0].imageItem?.id)
        assertTrue(candidates[0].isImage)
        assertNull(candidates[1].imageItem)
        assertEquals("1", candidates[3].commitText)
        assertEquals(8L, candidates[3].sourceItemId)
    }
}
