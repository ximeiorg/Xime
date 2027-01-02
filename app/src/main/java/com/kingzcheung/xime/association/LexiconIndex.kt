package com.kingzcheung.xime.association

import com.kingzcheung.xime.settings.DictionaryHelper
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ln

internal data class DictHeader(
    val columns: List<String>,
    val importTables: List<String>,
)

/**
 * 本地静态词库索引：按候选首字分桶，每桶只保留高分若干条。
 * 解析与分数计算均为纯逻辑，便于单测。
 */
class LexiconIndex internal constructor(
    val schemaId: String,
    val signature: String,
    private val buckets: Map<String, List<AssociationCandidate>>,
) {
    fun lookup(last: Char, limit: Int = 20): List<AssociationCandidate> =
        lookup(last.toString(), limit)

    fun lookup(last: String, limit: Int = 20): List<AssociationCandidate> =
        buckets[last].orEmpty().take(limit)

    internal fun bucket(key: String): List<AssociationCandidate> = buckets[key].orEmpty()

    internal fun allBuckets(): Map<String, List<AssociationCandidate>> = buckets

    fun matches(schemaId: String, signature: String): Boolean =
        this.schemaId == schemaId && this.signature == signature

    fun toJson(): String {
        val root = JSONObject()
            .put("version", CACHE_VERSION)
            .put("schemaId", schemaId)
            .put("signature", signature)
        val bucketObj = JSONObject()
        buckets.forEach { (key, list) ->
            val arr = JSONArray()
            list.forEach { entry ->
                arr.put(
                    JSONObject()
                        .put("w", entry.text)
                        .put("s", entry.score.toDouble())
                )
            }
            bucketObj.put(key, arr)
        }
        root.put("buckets", bucketObj)
        return root.toString()
    }

    companion object {
        const val CACHE_VERSION = 1
        const val MAX_BUCKET_SIZE = 24
        const val WEIGHT_BASELINE = 1_000_000.0
        const val USER_WORD_BONUS = 0.55f
        const val CUSTOM_PHRASE_BONUS = 0.5f

        private val DEFAULT_COLUMNS = listOf("text", "code", "weight")

        fun normalizeWeight(weight: Double): Float {
            if (weight <= 0.0) return 0f
            val value = ln(1.0 + weight) / ln(1.0 + WEIGHT_BASELINE)
            return value.toFloat().coerceIn(0f, 1f)
        }

        fun scoreFor(weight: Double, bonus: Float = 0f): Float =
            (normalizeWeight(weight) + bonus).coerceIn(0f, 1f)

        fun isValidWord(word: String): Boolean {
            if (word.isEmpty()) return false
            if (word.codePointCount(0, word.length) < 2) return false
            var i = 0
            while (i < word.length) {
                val cp = word.codePointAt(i)
                if (Character.isWhitespace(cp) || Character.isISOControl(cp)) return false
                i += Character.charCount(cp)
            }
            return true
        }

        internal fun firstCharKey(word: String): String {
            val end = word.offsetByCodePoints(0, 1)
            return word.substring(0, end)
        }

        internal fun lastCharKey(text: String): String? {
            if (text.isEmpty()) return null
            val start = text.offsetByCodePoints(text.length, -1)
            return text.substring(start)
        }

        /** 本地词库按上下文末字分桶，候选需去掉与已上屏末字重叠的首字后再展示。 */
        internal fun stripLeadingOverlap(word: String, lastKey: String): String {
            if (lastKey.isNotEmpty() && word.length > lastKey.length && word.startsWith(lastKey)) {
                return word.substring(lastKey.length)
            }
            return word
        }

        internal fun parseDictHeader(text: String): DictHeader {
            val headerLines = text.lineSequence().takeWhile { it.trim() != "..." }.toList()
            val headerText = headerLines.joinToString("\n")
            return DictHeader(
                columns = parseColumns(headerLines),
                importTables = DictionaryHelper.parseImportTables(headerText),
            )
        }

        private fun parseColumns(headerLines: List<String>): List<String> {
            for (i in headerLines.indices) {
                val line = headerLines[i]
                val trimmed = line.trim()
                if (!trimmed.startsWith("columns:")) continue
                val inline = trimmed.substringAfter(":").trim()
                val items = ArrayList<String>()
                if (inline.startsWith("[")) {
                    inline.trim('[', ']').split(',')
                        .map { it.trim().trim('"', '\'') }
                        .filter { it.isNotEmpty() }
                        .forEach { items += it }
                } else {
                    var j = i + 1
                    while (j < headerLines.size) {
                        val itemLine = headerLines[j].trim()
                        if (itemLine.isEmpty() || itemLine.startsWith("#")) {
                            j++
                            continue
                        }
                        if (itemLine.startsWith("- ")) {
                            items += itemLine.removePrefix("- ").trim().trim('"', '\'')
                            j++
                        } else {
                            break
                        }
                    }
                }
                if (items.isNotEmpty()) return items.map { it.lowercase() }
            }
            return DEFAULT_COLUMNS
        }

        fun collectDictNames(
            rootDict: String,
            extraRoots: List<String> = emptyList(),
            readHeader: (String) -> String?,
        ): List<String> {
            val result = ArrayList<String>()
            val seen = LinkedHashSet<String>()
            val queue = ArrayDeque<String>()
            queue.addLast(rootDict)
            extraRoots.forEach { queue.addLast(it) }
            while (queue.isNotEmpty()) {
                val name = queue.removeFirst().trim()
                if (name.isEmpty() || !seen.add(name)) continue
                result += name
                val header = readHeader(name) ?: continue
                for (table in parseDictHeader(header).importTables) {
                    if (table !in seen) queue.addLast(table)
                }
            }
            return result
        }

        fun fromJson(text: String): LexiconIndex? {
            return try {
                val root = JSONObject(text)
                if (root.optInt("version", -1) != CACHE_VERSION) return null
                val schemaId = root.optString("schemaId")
                val signature = root.optString("signature")
                if (schemaId.isEmpty() || signature.isEmpty()) return null
                val bucketObj = root.optJSONObject("buckets") ?: JSONObject()
                val buckets = HashMap<String, List<AssociationCandidate>>()
                val keys = bucketObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val arr = bucketObj.optJSONArray(key) ?: continue
                    val entries = ArrayList<AssociationCandidate>()
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val word = item.optString("w")
                        if (word.isEmpty()) continue
                        val score = item.optDouble("s", Double.NaN)
                        if (score.isNaN()) continue
                        entries += AssociationCandidate(word, score.toFloat().coerceIn(0f, 1f))
                    }
                    if (entries.isEmpty()) continue
                    buckets[key] = entries
                        .sortedWith(
                            compareByDescending<AssociationCandidate> { it.score }
                                .thenBy { it.text }
                        )
                        .take(MAX_BUCKET_SIZE)
                }
                LexiconIndex(schemaId, signature, buckets)
            } catch (_: Exception) {
                null
            }
        }
    }
}

internal class LexiconBuilder(private val maxBucketSize: Int = LexiconIndex.MAX_BUCKET_SIZE) {
    private val buckets = HashMap<String, MutableMap<String, Float>>()

    fun add(word: String, weight: Int, bonus: Float = 0f) = add(word, weight.toDouble(), bonus)

    fun add(word: String, weight: Double, bonus: Float = 0f) {
        if (weight < 0.0) return
        addScore(word, LexiconIndex.scoreFor(weight, bonus))
    }

    fun addScore(word: String, score: Float) {
        if (!LexiconIndex.isValidWord(word)) return
        val key = LexiconIndex.firstCharKey(word)
        val bucket = buckets.getOrPut(key) { HashMap() }
        val clamped = score.coerceIn(0f, 1f)
        val old = bucket[word]
        if (old == null || clamped > old) bucket[word] = clamped
        if (bucket.size > maxBucketSize * 4) pruneBucket(bucket)
    }

    private fun pruneBucket(bucket: MutableMap<String, Float>) {
        val top = bucket.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, Float>> { it.value }
                    .thenBy { it.key }
            )
            .take(maxBucketSize)
        bucket.clear()
        top.forEach { bucket[it.key] = it.value }
    }

    fun addDictLine(rawLine: String, header: DictHeader, bonus: Float = 0f) {
        val line = rawLine.trim()
        if (line.isEmpty() || line.startsWith("#") || line == "...") return
        val columns = header.columns
        var parts = line.split('\t').map { it.trim() }
        if (parts.size < 2) {
            parts = line.split(Regex("\\s+")).filter { it.isNotEmpty() }
        }
        if (parts.size < 2) return
        val textIndex = columns.indexOf("text").takeIf { it >= 0 } ?: 0
        val weightIndex = columns.indexOf("weight")
        val word = parts.getOrNull(textIndex) ?: return
        val weight = if (weightIndex >= 0) {
            parts.getOrNull(weightIndex)?.toDoubleOrNull() ?: 0.0
        } else {
            0.0
        }
        add(word, weight, bonus)
    }

    fun addDictText(text: String, bonus: Float = 0f) {
        val header = LexiconIndex.parseDictHeader(text)
        var inData = false
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (!inData) {
                if (line == "...") inData = true
                continue
            }
            addDictLine(raw, header, bonus)
        }
    }

    fun addCodeTableLine(rawLine: String, bonus: Float) {
        val line = rawLine.trim()
        if (line.isEmpty() || line.startsWith("#")) return
        val parts = line.split('\t')
        if (parts.size < 2) return
        val word = parts[0].trim()
        if (word.isEmpty()) return
        val weight = parts.getOrNull(2)?.trim()?.toDoubleOrNull() ?: 0.0
        add(word, weight, bonus)
    }

    fun addCodeTable(text: String, bonus: Float) {
        for (raw in text.lineSequence()) addCodeTableLine(raw, bonus)
    }

    fun build(schemaId: String, signature: String): LexiconIndex {
        val frozen = HashMap<String, List<AssociationCandidate>>()
        for ((key, bucket) in buckets) {
            pruneBucket(bucket)
            frozen[key] = bucket.entries
                .sortedWith(
                    compareByDescending<Map.Entry<String, Float>> { it.value }
                        .thenBy { it.key }
                )
                .map { AssociationCandidate(it.key, it.value) }
        }
        return LexiconIndex(schemaId, signature, frozen)
    }
}
