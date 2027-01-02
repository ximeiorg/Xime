package com.kingzcheung.xime.association

import org.junit.Assert.assertEquals
import org.junit.Test

class UserNgramCandidateScoreTest {

    private val bigrams = mapOf(
        ("中" to "国") to 0.4f,
        ("我" to "中") to 0.2f,
        ("国" to "人") to 0.6f,
        ("中" to "中国") to 0.99f,
    )
    private val trigrams = mapOf(
        Triple("前", "中", "国") to 0.7f,
    )

    private fun score(context: String, candidate: String): Float =
        computeCandidateScore(
            context,
            candidate,
            bigramScore = { a, b -> bigrams[a to b] ?: 0f },
            trigramScore = { a, b, c -> trigrams[Triple(a, b, c)] ?: 0f },
        )

    @Test
    fun `single char continuation uses bigram and trigram`() {
        assertEquals(0.4f, score("中", "国"), 1e-6f)
        assertEquals(0.7f, score("前中", "国"), 1e-6f)
    }

    @Test
    fun `first char associated word strips matching char and continues`() {
        // 中 -> 中国 去掉首字后与 中 -> 国 同分，不再查 [中, 中国]
        assertEquals(0.4f, score("中", "中国"), 1e-6f)
        assertEquals(0.7f, score("前中", "中国"), 1e-6f)
    }

    @Test
    fun `multi char candidate averages per char conditional scores`() {
        // 我 -> 中国：我→中 0.2，中→国 0.4，平均 0.3
        assertEquals(0.3f, score("我", "中国"), 1e-6f)
    }

    @Test
    fun `multi char continuation chains trigram context`() {
        // 我 -> 中国人：我→中 0.2，中→国 0.4，国→人 (bigram 0.6)
        val expected = (0.2f + 0.4f + 0.6f) / 3f
        assertEquals(expected, score("我", "中国人"), 1e-6f)
    }

    @Test
    fun `scores are clamped and empty inputs return zero`() {
        val clamped = computeCandidateScore(
            "中",
            "国",
            bigramScore = { _, _ -> 2f },
            trigramScore = { _, _, _ -> 3f },
        )
        assertEquals(1f, clamped, 1e-6f)
        assertEquals(0f, score("", "国"), 1e-6f)
        assertEquals(0f, score("中", ""), 1e-6f)
    }
}
