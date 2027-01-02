package com.kingzcheung.xime.association

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class NgramFusionEngine(private val context: Context) {
    companion object {
        private const val TAG = "NgramFusionEngine"

        private fun normalizeModelScore(score: Float): Float {
            return when {
                score > 0 -> (score / 100f).coerceIn(0f, 1f)
                score < 0 -> (kotlin.math.exp((score / 10f).toDouble()).toFloat()).coerceIn(0f, 1f)
                else -> 0.5f
            }
        }

        internal fun fuseCore(
            modelCandidates: List<AssociationCandidate>,
            localCandidates: List<AssociationCandidate>,
            userCandidateScore: (String) -> Float,
            directUserCandidates: List<Pair<String, Float>>,
            topK: Int,
        ): List<AssociationCandidate> {
            val base = HashMap<String, Float>()
            modelCandidates.forEach { candidate ->
                val score = normalizeModelScore(candidate.score)
                if (score > (base[candidate.text] ?: -1f)) base[candidate.text] = score
            }
            localCandidates.forEach { candidate ->
                val score = candidate.score.coerceIn(0f, 1f)
                if (score > (base[candidate.text] ?: -1f)) base[candidate.text] = score
            }

            val localParticipates = localCandidates.isNotEmpty()
            val merged = HashMap<String, Float>()
            base.forEach { (text, baseScore) ->
                val userScore = userCandidateScore(text).coerceIn(0f, 1f)
                merged[text] = if (userScore > 0f) {
                    0.3f * baseScore + 0.7f * userScore
                } else {
                    baseScore
                }
            }

            directUserCandidates.forEach { (word, rawScore) ->
                if (word in base) return@forEach
                val effective = rawScore.coerceIn(0f, 1f) *
                    if (localParticipates) 0.5f else 1f
                if (effective > (merged[word] ?: -1f)) merged[word] = effective
            }

            return merged.entries
                .sortedWith(
                    compareByDescending<Map.Entry<String, Float>> { it.value }
                        .thenBy { it.key }
                )
                .take(topK)
                .map { AssociationCandidate(it.key, it.value) }
        }
    }

    private val userNgramCache = UserNgramCache(context)
    private var isInitialized = false

    suspend fun initialize(): Boolean {
        if (isInitialized) return true

        val result = userNgramCache.initialize()
        isInitialized = result
        return result
    }

    fun recordUserInput(text: String) {
        userNgramCache.recordInput(text)
    }

    fun fuseCandidates(
        modelCandidates: List<AssociationCandidate>,
        context: String,
        topK: Int = 20,
        localCandidates: List<AssociationCandidate> = emptyList(),
    ): List<AssociationCandidate> {
        if (!isInitialized) {
            return fuseCore(
                modelCandidates = modelCandidates,
                localCandidates = localCandidates,
                userCandidateScore = { 0f },
                directUserCandidates = emptyList(),
                topK = topK,
            )
        }

        val directUserCandidates = userNgramCache.getUserCandidates(context, 10)
        return fuseCore(
            modelCandidates = modelCandidates,
            localCandidates = localCandidates,
            userCandidateScore = { word -> userNgramCache.getCandidateScore(context, word) },
            directUserCandidates = directUserCandidates,
            topK = topK,
        )
    }

    suspend fun saveCache() {
        userNgramCache.save()
    }

    fun clearCache() {
        userNgramCache.clear()
    }

    fun getCacheSize(): Int = userNgramCache.getCacheSize()

    fun isInitialized(): Boolean = isInitialized
}
