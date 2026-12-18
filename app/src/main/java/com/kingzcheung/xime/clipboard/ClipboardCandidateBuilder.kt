package com.kingzcheung.xime.clipboard

/**
 * 候选栏里的一条剪贴板候选。
 *
 * 文本剪贴板条目会展开成「原文 + 自动拆出的片段」，每个片段都能单独上屏；
 * 图片条目保留 [imageItem]，[label] 为空串（由图片芯片渲染）。
 */
data class ClipboardCandidate(
    /** 候选栏显示文本。 */
    val label: String,
    /** 点选后上屏的文本；图片候选为空串。 */
    val commitText: String,
    /** 来源剪贴板条目 id（点选后按 id 标记已消费）。 */
    val sourceItemId: Long,
    /** 图片条目本体；文本片段为 null。 */
    val imageItem: ClipboardItem? = null,
) {
    val isImage: Boolean get() = imageItem != null
}

/**
 * 把最近的剪贴板条目转换为候选栏展示序列（纯函数，可单测）。
 *
 * 文本条目先保留一条原文候选（一次性粘贴整段），再依次追加：
 * 1. 结构化实体片段（系统 TextClassifier 识别结果 + 内置正则兜底）：
 *    电话、日期时间、金额、邮箱、URL、字母+数字单号等整段抽出；
 * 2. 其余部分按连续文本段 / 字母段 / 数字段拆开。
 * 实体覆盖的区间不再参与第 2 步拆分，避免把 URL、电话等切碎；
 * 单条记录最多保留 [MAX_CANDIDATES_PER_ITEM] 个候选，防止铺满候选栏。
 */
object ClipboardCandidateBuilder {
    private const val LABEL_MAX_LENGTH = 8

    /** 单条剪贴板记录最多产出的候选数（含原文）。 */
    internal const val MAX_CANDIDATES_PER_ITEM = 8

    /**
     * @param entitySpans 系统实体识别结果（条目 id → 片段）；缺省时只用正则规则。
     */
    fun build(
        items: List<ClipboardItem>,
        entitySpans: Map<Long, List<ClipboardEntitySpan>> = emptyMap(),
    ): List<ClipboardCandidate> {
        val result = mutableListOf<ClipboardCandidate>()
        for (item in items) {
            if (item.isImage) {
                result.add(
                    ClipboardCandidate(
                        label = "",
                        commitText = "",
                        sourceItemId = item.id,
                        imageItem = item,
                    )
                )
                continue
            }
            val text = item.text
            val addedTexts = mutableSetOf(text)
            result.add(
                ClipboardCandidate(
                    label = labelOf(text),
                    commitText = text,
                    sourceItemId = item.id,
                )
            )
            fun append(part: String) {
                val trimmed = part.trim()
                if (trimmed.isEmpty() || trimmed in addedTexts) return
                if (addedTexts.size >= MAX_CANDIDATES_PER_ITEM) return
                addedTexts.add(trimmed)
                result.add(
                    ClipboardCandidate(
                        label = labelOf(trimmed),
                        commitText = trimmed,
                        sourceItemId = item.id,
                    )
                )
            }

            val spans = ClipboardEntityRules.resolveOverlaps(
                (entitySpans[item.id].orEmpty() + ClipboardEntityRules.extract(text))
                    .filter { it.start >= 0 && it.end <= text.length && it.end > it.start }
            )
            val excludedRanges = mutableListOf<IntRange>()
            for (span in spans) {
                excludedRanges.add(span.start until span.end)
                append(text.substring(span.start, span.end))
            }
            for (part in splitTextParts(text, excludedRanges)) {
                append(part)
            }
        }
        return result
    }

    /** 与原候选栏一致的截断显示：超过 8 字符显示省略号。 */
    internal fun labelOf(text: String): String =
        if (text.length > LABEL_MAX_LENGTH) text.take(LABEL_MAX_LENGTH) + "..." else text

    /**
     * 将文本拆为可独立粘贴的片段并去重：
     * 连续文本（中文/字母）与连续数字各自成段，字母/数字交界也拆开；
     * 空白、标点以及 [excludedRanges] 内的字符作为分隔符不产出片段。
     */
    internal fun splitTextParts(
        text: String,
        excludedRanges: List<IntRange> = emptyList(),
    ): List<String> {
        val parts = mutableListOf<String>()
        val buffer = StringBuilder()
        var bufferIsDigit: Boolean? = null

        fun flush() {
            if (buffer.isNotEmpty()) {
                parts.add(buffer.toString())
                buffer.clear()
            }
            bufferIsDigit = null
        }

        for ((index, c) in text.withIndex()) {
            if (excludedRanges.any { index in it }) {
                flush()
                continue
            }
            when {
                c.isDigit() -> {
                    if (bufferIsDigit == false) flush()
                    buffer.append(c)
                    bufferIsDigit = true
                }
                c.isLetter() -> {
                    if (bufferIsDigit == true) flush()
                    buffer.append(c)
                    bufferIsDigit = false
                }
                else -> flush()
            }
        }
        flush()
        return parts.distinct()
    }
}
