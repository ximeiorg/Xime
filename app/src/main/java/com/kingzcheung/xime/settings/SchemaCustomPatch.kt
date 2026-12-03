package com.kingzcheung.xime.settings

import com.kingzcheung.xime.util.FileLogger
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * `<schema>.custom.yaml` 的分区托管协议。
 *
 * librime 只认这一个方案级补丁入口（`custom_settings.cc` 里写死，没有第二个文件可挂），
 * 多个功能必须共用同一份文件。因此约定：
 *
 * 1. 每个功能只操作自己的 `# >>> xime:<id>` / `# <<< xime:<id>` 块；
 * 2. **禁止**按内容扫描删除别人的行——那正是 issue #1369 的成因；
 * 3. 块外内容（第三方方案自带 patch、用户手写内容）一律原样保留；
 * 4. 写入走原子替换，避免写一半被杀留下坏档。
 *
 * 已上线的块标记不能改：改了老设备上的旧块会失联。
 */
object SchemaCustomPatch {

    private const val TAG = "SchemaCustomPatch"

    data class Block(val id: String, val begin: String, val end: String)

    val IMPORTED_DICTS =
        Block("imported-dicts", "# >>> xime-imported-dicts", "# <<< xime-imported-dicts")
    val FUZZY_PINYIN = Block(
        "fuzzy-pinyin",
        "# >>> xime:fuzzy-pinyin (managed)",
        "# <<< xime:fuzzy-pinyin (managed)",
    )
    val T9 = Block("t9", "# >>> xime:t9", "# <<< xime:t9")
    val CORRECTION = Block("correction", "# >>> xime:correction", "# <<< xime:correction")
    val CUSTOM_PHRASE = Block("custom-phrase", "# >>> xime:custom-phrase", "# <<< xime:custom-phrase")

    /**
     * 用 [body] 替换 [block] 对应的托管块，[body] 为空表示移除该块。
     *
     * [body] 是相对 `patch:` 的 YAML 片段（自带缩进），调用方负责内容合法。
     * 内容无变化时不落盘，返回 false。
     */
    fun upsert(file: File, block: Block, body: String): Boolean {
        val original = readText(file)
        val next = replaceBlock(original, block, body)
        if (next == original) return false
        write(file, next)
        return true
    }

    /** 读文件全文；不存在或读失败返回空串。 */
    fun readText(file: File): String =
        if (file.isFile) {
            runCatching { file.readText(Charsets.UTF_8) }.getOrElse {
                FileLogger.w(TAG, "read ${file.name} failed", it)
                ""
            }
        } else {
            ""
        }

    /** 摘掉 [block] 托管块（含标记行），其余内容一字不动。 */
    fun removeBlock(text: String, block: Block): String {
        val pattern = Regex(
            "(?ms)^[ \\t]*${Regex.escape(block.begin)}.*?^[ \\t]*${Regex.escape(block.end)}[ \\t]*\\r?\\n?"
        )
        return pattern.replace(text, "").replace(Regex("\\n{3,}"), "\n\n").trimEnd()
    }

    /** 读取 [block] 块内文本（不含标记行）；块不存在返回 null。 */
    fun readBlock(text: String, block: Block): String? {
        val pattern = Regex(
            "(?ms)^[ \\t]*${Regex.escape(block.begin)}[ \\t]*\\r?\\n(.*?)^[ \\t]*${Regex.escape(block.end)}"
        )
        return pattern.find(text)?.groupValues?.get(1)
    }

    /** 把 [body] 写进 [block]：先摘旧块，再插到 `patch:` 下。 */
    fun replaceBlock(text: String, block: Block, body: String): String {
        val without = removeBlock(text, block)
        val cleaned = without.trimEnd()
        if (body.isBlank()) return if (cleaned.isBlank()) "" else "$cleaned\n"

        val rendered = buildString {
            append("  ").append(block.begin).append('\n')
            body.trimEnd('\n').lineSequence().forEach { append(it).append('\n') }
            append("  ").append(block.end)
        }

        if (cleaned.isBlank()) return "patch:\n$rendered\n"

        // `patch: {}` 这种内联空映射先展开，否则下面找不到可插入的 `patch:` 行。
        val inlineEmpty = Regex("(?m)^patch:[ \\t]*\\{[ \\t]*\\}[ \\t]*$")
        val base = if (inlineEmpty.containsMatchIn(cleaned)) {
            inlineEmpty.replaceFirst(cleaned, "patch:")
        } else {
            cleaned
        }
        val patchLine = Regex("(?m)^patch:[ \\t]*(?:#.*)?$").find(base)
            ?: return "$base\n\npatch:\n$rendered\n"
        val insertAt = patchLine.range.last + 1
        return base.substring(0, insertAt) + "\n" + rendered + base.substring(insertAt) + "\n"
    }

    /**
     * 原子写：同目录临时文件 + rename。空内容视为删除文件。
     *
     * 直接 `writeText` 在写到一半被杀时会留下坏档，而坏档会让 librime 丢弃整份
     * 补丁且部署仍返回成功（issue #1369 的表现之一）。
     */
    fun write(file: File, content: String) {
        val dir = file.parentFile ?: error("no parent dir: ${file.path}")
        dir.mkdirs()
        if (content.isBlank()) {
            file.delete()
            return
        }
        val tmp = File.createTempFile("${file.name}.", ".tmp", dir)
        try {
            tmp.writeText(content, Charsets.UTF_8)
            try {
                Files.move(
                    tmp.toPath(),
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            tmp.delete()
        }
    }
}
