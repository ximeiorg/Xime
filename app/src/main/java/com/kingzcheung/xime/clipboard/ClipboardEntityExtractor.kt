package com.kingzcheung.xime.clipboard

import android.content.Context
import android.util.Log
import android.view.textclassifier.TextClassificationManager
import android.view.textclassifier.TextClassifier
import android.view.textclassifier.TextLinks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 调用 Android 系统自带的 Smart Linkify / TextClassifier 做实体识别（离线、零模型体积）。
 *
 * 只在后台线程运行；系统服务不可用、无结果或 ROM 缺失模型时返回空列表，
 * 由 [ClipboardEntityRules] 与候选拆词规则兜底。
 */
object ClipboardEntityExtractor {
    private const val TAG = "ClipboardEntityExtractor"

    /** 过长的剪贴板文本不送系统分类，避免跨进程调用过慢。 */
    private const val MAX_TEXT_LENGTH = 2000

    private val ALLOWED_TYPES = setOf(
        TextClassifier.TYPE_PHONE,
        TextClassifier.TYPE_EMAIL,
        TextClassifier.TYPE_URL,
        TextClassifier.TYPE_DATE,
        TextClassifier.TYPE_DATE_TIME,
        TextClassifier.TYPE_ADDRESS,
        TextClassifier.TYPE_FLIGHT_NUMBER,
    )

    /** 提取每个文本剪贴板条目的系统实体片段；只返回有结果的条目。 */
    suspend fun extract(
        context: Context,
        items: List<ClipboardItem>,
    ): Map<Long, List<ClipboardEntitySpan>> = withContext(Dispatchers.Default) {
        items
            .filter { !it.isImage && it.text.length in 2..MAX_TEXT_LENGTH }
            .mapNotNull { item ->
                val spans = runCatching { extractFromSystem(context, item.text) }
                    .onFailure { Log.d(TAG, "System entity extraction failed: ${it.message}") }
                    .getOrDefault(emptyList())
                if (spans.isEmpty()) null else item.id to spans
            }
            .toMap()
    }

    private fun extractFromSystem(context: Context, text: String): List<ClipboardEntitySpan> {
        val manager = context.getSystemService(TextClassificationManager::class.java)
            ?: return emptyList()
        val classifier = manager.textClassifier ?: return emptyList()
        if (classifier == TextClassifier.NO_OP) return emptyList()
        val request = TextLinks.Request.Builder(text).build()
        val links = classifier.generateLinks(request) ?: return emptyList()
        val result = mutableListOf<ClipboardEntitySpan>()
        for (link in links.links) {
            val start = link.start
            val end = link.end
            if (start < 0 || end > text.length || end <= start) continue
            for (i in 0 until link.entityCount) {
                val type = link.getEntity(i) ?: continue
                if (type !in ALLOWED_TYPES) continue
                result.add(
                    ClipboardEntitySpan(
                        start = start,
                        end = end,
                        type = type,
                        confidence = link.getConfidenceScore(type),
                    )
                )
            }
        }
        return result.distinctBy { Triple(it.start, it.end, it.type) }
    }
}
