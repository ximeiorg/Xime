package com.kingzcheung.xime.clipboard

/**
 * 剪贴板文本里识别出的实体片段（原文区间，`[start, end)`）。
 *
 * 用于把电话、日期、金额、邮箱、URL、单号等结构化内容整段抽出，
 * 避免被「文本/数字」规则切得过于零碎。
 */
data class ClipboardEntitySpan(
    val start: Int,
    val end: Int,
    val type: String,
    val confidence: Float = 1f,
)

/**
 * 纯规则实体识别（正则），不依赖系统服务与模型。
 *
 * 作为系统 TextClassifier 的兜底：系统不可用、未识别或 ROM 缺失模型时，
 * 仍能捞出常见的电话、日期时间、金额、邮箱、URL 与字母+数字单号。
 */
object ClipboardEntityRules {
    /** 常见电话分隔符：半角/全角连字符、各种破折号与空白。 */
    private const val PHONE_SEP = """[-‐‑‒–—－−\s]"""

    private val PATTERNS: List<Pair<String, Regex>> = listOf(
        "url" to Regex("""(?i)(?:https?://|www\.)[^\s\u4e00-\u9fff，。！？；：、（）【】《》<>"']+"""),
        "email" to Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}"""),
        // 手机号：13800138000 / 138-0013-8000 / 138 0013 8000 / +86 138...
        "phone" to Regex("""(?<!\d)(?:\+?86$PHONE_SEP?)?1[3-9]\d(?:$PHONE_SEP?\d{4}){2}(?!\d)"""),
        // 座机：020-11223344 / 020 11223344 / 020-11223344-123 / (020)11223344
        "phone" to Regex("""(?<!\d)(?:\(0\d{2,3}\)$PHONE_SEP?\d{7,8}(?:$PHONE_SEP\d{1,6})?|0\d{2,3}$PHONE_SEP\d{7,8}(?:$PHONE_SEP\d{1,6})?)(?!\d)"""),
        // 三段式座机：020-1122-3344 / 020 1122 3344
        "phone" to Regex("""(?<!\d)0\d{2,3}$PHONE_SEP\d{3,4}$PHONE_SEP\d{3,4}(?!\d)"""),
        // 400/800 服务号：400-123-4567 / 400 123 4567
        "phone" to Regex("""(?<!\d)(?:400|800)$PHONE_SEP?\d{3}$PHONE_SEP?\d{4}(?!\d)"""),
        // 国际号码：+1 415 555 2671 / +44 20 7946 0958
        "phone" to Regex("""(?<![\d+])\+\d{1,3}(?:$PHONE_SEP?\d{2,5}){1,4}(?!\d)"""),
        "date" to Regex("""(?<!\d)\d{4}[-/.年]\d{1,2}[-/.月]\d{1,2}(?:日)?(?!\d)"""),
        "date" to Regex("""(?<!\d)\d{1,2}月\d{1,2}日"""),
        "time" to Regex("""(?<!\d)\d{1,2}:\d{2}(?::\d{2})?(?!\d)"""),
        "money" to Regex(
            """(?:[¥￥\$€£]\s?\d+(?:,\d{3})*(?:\.\d{1,2})?\s?(?:元|块|万元|亿元|美元|港元|欧元)?|\d+(?:,\d{3})*(?:\.\d{1,2})?\s?(?:元|块|万元|亿元|美元|港元|欧元))"""
        ),
        "code" to Regex("""(?<![A-Za-z0-9])[A-Z]{2,4}\d{4,}(?![A-Za-z0-9])"""),
    )

    private const val TRAILING_TRIM = ".,;:!?)]}，。；：！？、）】》"

    /** 识别文本中的结构化实体，按出现位置排序。 */
    fun extract(text: String): List<ClipboardEntitySpan> {
        if (text.length < 2) return emptyList()
        val spans = mutableListOf<ClipboardEntitySpan>()
        for ((type, regex) in PATTERNS) {
            for (match in regex.findAll(text)) {
                val range = match.range
                val start = range.first
                var end = range.last + 1
                while (end > start && text[end - 1] in TRAILING_TRIM) end--
                if (end - start >= 2) {
                    spans.add(ClipboardEntitySpan(start, end, type))
                }
            }
        }
        return resolveOverlaps(
            spans.distinctBy { it.start to it.end }
        )
    }

    /**
     * 冲突消解：重叠片段只保留更长的一个（等长取先出现的），再按位置排序。
     *
     * 避免「长 URL 里又抽出日期」「完整电话被系统返回的子号码覆盖」这类碎片候选；
     * 相邻但不相交的日期与时间会同时保留。
     */
    internal fun resolveOverlaps(spans: List<ClipboardEntitySpan>): List<ClipboardEntitySpan> {
        if (spans.size <= 1) return spans
        val accepted = mutableListOf<ClipboardEntitySpan>()
        for (span in spans.sortedWith(compareBy({ -(it.end - it.start) }, { it.start }))) {
            val overlaps = accepted.any { span.start < it.end && span.end > it.start }
            if (!overlaps) accepted.add(span)
        }
        return accepted.sortedWith(compareBy({ it.start }, { -(it.end - it.start) }))
    }
}
