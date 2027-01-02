package com.kingzcheung.xime.association

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NgramFusionTest {

    private fun fuse(
        model: List<AssociationCandidate> = emptyList(),
        local: List<AssociationCandidate> = emptyList(),
        userScores: Map<String, Float> = emptyMap(),
        directUser: List<Pair<String, Float>> = emptyList(),
        topK: Int = 20,
    ) = NgramFusionEngine.fuseCore(
        modelCandidates = model,
        localCandidates = local,
        userCandidateScore = { userScores[it] ?: 0f },
        directUserCandidates = directUser,
        topK = topK,
    )

    @Test
    fun `model score normalized and same word takes higher with local`() {
        val result = fuse(
            model = listOf(
                AssociationCandidate("中国", 50f),
                AssociationCandidate("中央", 100f),
            ),
            local = listOf(
                AssociationCandidate("中国", 0.8f),
                AssociationCandidate("中央", 0.6f),
            ),
        )
        assertEquals("中央", result[0].text)
        assertEquals(1f, result[0].score, 1e-6f)
        assertEquals("中国", result[1].text)
        assertEquals(0.8f, result[1].score, 1e-6f)
    }

    @Test
    fun `user score mixes with base 03 and 07`() {
        val result = fuse(
            model = listOf(AssociationCandidate("中国", 50f)),
            userScores = mapOf("中国" to 0.9f),
        )
        assertEquals(0.3f * 0.5f + 0.7f * 0.9f, result.single().score, 1e-6f)
    }

    @Test
    fun `no user score keeps base score`() {
        val result = fuse(
            local = listOf(AssociationCandidate("中国", 0.65f)),
        )
        assertEquals(0.65f, result.single().score, 1e-6f)
    }

    @Test
    fun `local participation penalizes direct user candidate but keeps associated word on top`() {
        val result = fuse(
            local = listOf(AssociationCandidate("中国", 0.8f)),
            userScores = mapOf("中国" to 0.8f, "国" to 0.9f),
            directUser = listOf("国" to 0.95f, "中国" to 0.99f),
        )
        assertEquals("中国", result[0].text)
        assertEquals(0.8f, result[0].score, 1e-6f)
        val guo = result.first { it.text == "国" }
        assertEquals(0.475f, guo.score, 1e-6f)
        // 已存在于基础候选池的直出词不重复
        assertEquals(1, result.count { it.text == "中国" })
    }

    @Test
    fun `direct user candidate not penalized when no local lexicon`() {
        val result = fuse(
            model = listOf(AssociationCandidate("中国", 60f)),
            directUser = listOf("国" to 0.95f),
        )
        assertEquals("国", result[0].text)
        assertEquals(0.95f, result[0].score, 1e-6f)
    }

    @Test
    fun `empty candidate sources fall back to direct user candidates`() {
        val result = fuse(directUser = listOf("中国" to 0.8f, "中文" to 0.5f))
        assertEquals(listOf("中国", "中文"), result.map { it.text })
        assertEquals(0.8f, result[0].score, 1e-6f)
    }

    @Test
    fun `result sorted descending and truncated to topK`() {
        val result = fuse(
            local = listOf(
                AssociationCandidate("中国", 0.2f),
                AssociationCandidate("中文", 0.9f),
                AssociationCandidate("中餐", 0.5f),
            ),
            topK = 2,
        )
        assertEquals(listOf("中文", "中餐"), result.map { it.text })
        assertTrue(result.all { it.score >= 0f })
    }
}
