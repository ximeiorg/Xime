package com.kingzcheung.xime.association

import org.junit.Assert.assertEquals
import org.junit.Test

/** 联想候选后处理：过滤特殊 token/纯标点、按前缀去重并截断到 topK。 */
class MnnPredictionCandidateTest {

    private fun candidate(word: String, score: Float = 1f) = AssociationCandidate(word, score)

    @Test
    fun filtersSpecialTokensAndPurePunctuation() {
        val input = listOf(
            candidate("[PAD]"),
            candidate("[BOS]"),
            candidate("，"),
            candidate("。"),
            candidate("买"),
            candidate("购买"),
        )

        val result = MnnPredictionEngine.selectCandidates(input, 10)

        assertEquals(listOf("买", "购买"), result.map { it.text })
    }

    @Test
    fun deduplicatesPrefixesKeepingHigherScoreCandidate() {
        val input = listOf(
            candidate("买", 0.9f),
            candidate("买个", 0.8f),
            candidate("购买", 0.7f),
            candidate("问", 0.6f),
        )

        val result = MnnPredictionEngine.selectCandidates(input, 10)

        assertEquals(listOf("买", "购买", "问"), result.map { it.text })
    }

    @Test
    fun stopsAtLimitAfterFiltering() {
        val input = listOf(
            candidate("，"),
            candidate("今天", 0.9f),
            candidate("明天", 0.8f),
            candidate("后天", 0.7f),
        )

        val result = MnnPredictionEngine.selectCandidates(input, 2)

        assertEquals(listOf("今天", "明天"), result.map { it.text })
    }
}
