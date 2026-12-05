package com.kingzcheung.xime.correction

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 采集日志的隐私约束测试。
 *
 * v3 起日志只允许可打印 ASCII：上屏文字、候选文字、preedit 与上屏增量都不落盘，
 * 从结构上避免“文案承诺不含输入内容、实际却记录汉字”的回归。
 */
class KeyTapLoggerTest {

    @Test
    fun `上屏事件只记录长度与粘贴标记`() {
        val payload = KeyTapLogger.commitPayload(textLength = 2, isPaste = false)
        assertEquals(setOf("n", "p"), payload.keys)

        val json = KeyTapLogger.buildEventJson(
            event = "commit",
            seq = 1,
            time = 123,
            schema = "pinyin_simp",
            payload = payload,
        )
        assertTrue(json.all { it.code in 0x20..0x7e })
        assertTrue(json.contains("\"n\":2"))
        assertFalse(json.contains("你好"))
    }

    @Test
    fun `组合事件不记录候选文字且只保留纠错标记`() {
        val payload = KeyTapLogger.compositionPayload(
            input = "ni'hao",
            committedLength = 2,
            ascii = false,
            candidateCorrections = listOf(false, true),
        )
        assertEquals(setOf("in", "cl", "a", "c"), payload.keys)
        val candidates = payload.getValue("c").jsonArray
        assertTrue(candidates.isNotEmpty())
        assertTrue(candidates.all { it.jsonObject.keys == setOf("i", "corr") })

        val json = KeyTapLogger.buildEventJson(
            event = "cmp",
            seq = 2,
            time = 456,
            schema = "pinyin_simp",
            payload = payload,
        )
        assertTrue(json.all { it.code in 0x20..0x7e })
        assertTrue(json.contains("\"i\":1"))
        assertTrue(json.contains("\"corr\":true"))
        assertFalse(json.contains("\"t\":\""))
    }

    @Test
    fun `非 ASCII 的输入与方案名会被过滤`() {
        val payload = KeyTapLogger.compositionPayload(
            input = "你hao",
            committedLength = 0,
            ascii = false,
            candidateCorrections = emptyList(),
        )
        val json = KeyTapLogger.buildEventJson(
            event = "cmp",
            seq = 3,
            time = 789,
            schema = "拼音",
            payload = payload,
        )
        assertTrue(json.all { it.code in 0x20..0x7e })
        assertTrue(json.contains("\"in\":\"hao\""))
        assertTrue(json.contains("\"s\":\"\""))
    }
}
