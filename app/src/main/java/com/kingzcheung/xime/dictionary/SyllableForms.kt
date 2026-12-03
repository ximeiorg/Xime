package com.kingzcheung.xime.dictionary

import com.kingzcheung.xime.util.FileLogger
import java.io.File

/**
 * 方案音节形式解析：把导入词库的无调拼音编码，转成目标方案词典实际使用的写法。
 *
 * 背景（issue #1369 后续）：万象等方案的词典编码**带声调**（`蛋 dàn`），而搜狗等外部
 * 词库是无调拼音（`dan`）。librime 编译 `translator/packs` 时用主词典的音节表校验
 * （`EntryCollector` 的 `build_syllabary = false`），对不上的条目会被整条丢弃：
 * `dropping entry '巴旦杏' with invalid syllable: dan`。
 *
 * 查找端没有问题：librime 的 `Script` 是 `map<string, vector<Spelling>>`，无调输入会
 * 展开到所有声调变体，所以只要编码是**方案的音节形式**就能命中，声调猜哪个都不影响。
 */
internal object SyllableForms {

    private const val TAG = "SyllableForms"

    /** 带调字母 → 无调写法，与 Rime algebra 的 xlit 保持一致（ü→v、ńňǹ→n）。 */
    private val PLAIN_MAP: Map<Char, Char> = buildMap {
        fun put(chars: String, plain: Char) {
            chars.forEach { put(it, plain) }
        }
        put("āáǎà", 'a')
        put("ōóǒò", 'o')
        put("ēéěè", 'e')
        put("īíǐì", 'i')
        put("ūúǔù", 'u')
        put("ǖǘǚǜü", 'v')
        put("ńňǹ", 'n')
        put("ḿ", 'm')
    }

    /** 带调音节 → 无调写法；本身无调则原样返回。 */
    fun plain(syllable: String): String = buildString(syllable.length) {
        for (c in syllable) append(PLAIN_MAP[c] ?: c)
    }

    /** 把一条编码里的每个音节换成方案的实际写法；未知音节原样保留。 */
    fun rewriteCode(code: String, forms: Map<String, String>): String {
        if (forms.isEmpty()) return code
        return code.split(' ')
            .filter { it.isNotEmpty() }
            .joinToString(" ") { syllable -> forms[plain(syllable)] ?: syllable }
    }

    /**
     * 建立「无调音节 → 方案实际写法」映射。
     *
     * 只解析方案主词典（含 `import_tables` 递归）里出现的音节；[syllables] 全部命中后
     * 立即停止，一般几十毫秒即可返回。方案没有带调编码时返回空表（调用方走恒等路径）。
     */
    fun resolve(
        rimeDir: File,
        schemaId: String,
        syllables: Collection<String>,
    ): Map<String, String> {
        val needed = syllables.map(::plain).filter { it.isNotEmpty() }.toMutableSet()
        if (needed.isEmpty()) return emptyMap()
        val schemaFile = File(rimeDir, "$schemaId.schema.yaml")
        if (!schemaFile.isFile) return emptyMap()
        val dictName = runCatching {
            parseDictionaryName(schemaFile.readText(Charsets.UTF_8))
        }.getOrNull() ?: return emptyMap()

        val resolved = LinkedHashMap<String, String>()
        scanDict(rimeDir, dictName, needed, resolved, HashSet(), 0)
        if (resolved.size < needed.size) {
            FileLogger.d(TAG, "unresolved syllables: ${needed - resolved.keys}")
        }
        return resolved
    }

    /** 读派生词典里所有编码的音节，供 [normalizeDictFile] 建映射。 */
    fun collectSyllables(file: File): List<String> {
        if (!file.isFile) return emptyList()
        val result = LinkedHashSet<String>()
        file.bufferedReader(Charsets.UTF_8).use { reader ->
            var inBody = false
            while (true) {
                val raw = reader.readLine() ?: break
                val line = raw.trimEnd('\r')
                if (!inBody) {
                    if (line.trim() == "...") inBody = true
                    continue
                }
                if (line.isEmpty() || line.startsWith('#')) continue
                val tab = line.indexOf('\t')
                if (tab <= 0) continue
                val codeEnd = line.indexOf('\t', tab + 1).let { if (it < 0) line.length else it }
                val code = line.substring(tab + 1, codeEnd)
                if (code.isNotEmpty()) result.addAll(code.split(' '))
            }
        }
        return result.toList()
    }

    /** 按目标方案的音节表就地重写派生词典，返回被改写的条目数。 */
    fun normalizeDictFile(rimeDir: File, schemaId: String, file: File): Int {
        if (!file.isFile) return 0
        val forms = resolve(rimeDir, schemaId, collectSyllables(file))
        return rewriteDictFile(file, forms)
    }

    /** 按 [forms] 就地重写派生词典的编码，返回被改写的条目数（改绑方案时用）。 */
    fun rewriteDictFile(file: File, forms: Map<String, String>): Int {
        if (forms.isEmpty() || !file.isFile) return 0
        val lines = file.readLines(Charsets.UTF_8)
        var changed = 0
        val out = ArrayList<String>(lines.size)
        for (line in lines) {
            if (line.isEmpty() || line.startsWith('#')) {
                out += line
                continue
            }
            val parts = line.split('\t').toMutableList()
            if (parts.size < 2) {
                out += line
                continue
            }
            val rewritten = rewriteCode(parts[1], forms)
            if (rewritten != parts[1]) {
                parts[1] = rewritten
                out += parts.joinToString("\t")
                changed++
            } else {
                out += line
            }
        }
        if (changed > 0) {
            file.writeText(out.joinToString("\n") + "\n", Charsets.UTF_8)
        }
        return changed
    }

    /** 读方案 `translator/dictionary`（纯文本解析，避免引入完整 YAML）。 */
    internal fun parseDictionaryName(schemaText: String): String? {
        var inTranslator = false
        for (raw in schemaText.lineSequence()) {
            val line = raw.substringBefore('#').trimEnd()
            if (line.isBlank()) continue
            val indent = line.length - line.trimStart().length
            val trimmed = line.trim()
            if (!inTranslator) {
                if (indent == 0 && trimmed == "translator:") inTranslator = true
                continue
            }
            if (indent == 0) return null
            if (indent == 2 && trimmed.startsWith("dictionary:")) {
                return trimmed.removePrefix("dictionary:").trim().trim('"', '\'')
                    .ifEmpty { null }
            }
        }
        return null
    }

    /** 递归扫描词典及其 `import_tables`；音节全部命中即停。 */
    private fun scanDict(
        rimeDir: File,
        dictName: String,
        needed: MutableSet<String>,
        resolved: MutableMap<String, String>,
        visited: MutableSet<String>,
        depth: Int,
    ) {
        if (resolved.size >= needed.size || depth > 4) return
        val rel = if (dictName.endsWith(".dict.yaml")) dictName else "$dictName.dict.yaml"
        if (!visited.add(rel)) return
        val file = File(rimeDir, rel)
        if (!file.isFile) return

        val imports = runCatching { parseImportTables(file) }.getOrDefault(emptyList())
        scanEntries(file, needed, resolved)
        for (import in imports) {
            scanDict(rimeDir, import, needed, resolved, visited, depth + 1)
            if (resolved.size >= needed.size) return
        }
    }

    /** 流式扫描词条：只关心 [needed] 里的无调音节，命中即记下实际写法。 */
    private fun scanEntries(
        file: File,
        needed: MutableSet<String>,
        resolved: MutableMap<String, String>,
    ) {
        file.bufferedReader(Charsets.UTF_8).use { reader ->
            var inBody = false
            while (true) {
                val raw = reader.readLine() ?: break
                val line = raw.trimEnd('\r')
                if (!inBody) {
                    if (line.trim() == "...") inBody = true
                    continue
                }
                if (line.isEmpty() || line.startsWith('#')) continue
                val tab = line.indexOf('\t')
                if (tab <= 0) continue
                val codeEnd = line.indexOf('\t', tab + 1).let { if (it < 0) line.length else it }
                val code = line.substring(tab + 1, codeEnd)
                if (code.isEmpty()) continue
                for (syllable in code.split(' ')) {
                    if (syllable.isEmpty()) continue
                    val key = plain(syllable)
                    if (key in needed && key !in resolved) {
                        resolved[key] = syllable
                        if (resolved.size >= needed.size) return
                    }
                }
            }
        }
    }

    /** 只读头部，取 `import_tables` 列表。 */
    private fun parseImportTables(file: File): List<String> {
        val result = ArrayList<String>()
        file.bufferedReader(Charsets.UTF_8).use { reader ->
            var inImports = false
            while (true) {
                val raw = reader.readLine() ?: break
                val line = raw.substringBefore('#').trimEnd()
                if (line.trim() == "...") break
                if (line.isBlank()) continue
                val indent = line.length - line.trimStart().length
                val trimmed = line.trim()
                if (!inImports) {
                    if (indent == 0 && trimmed == "import_tables:") inImports = true
                    continue
                }
                if (trimmed.startsWith("- ")) {
                    result += trimmed.removePrefix("- ").trim().trim('"', '\'')
                } else if (indent == 0) {
                    inImports = false
                }
            }
        }
        return result
    }
}
