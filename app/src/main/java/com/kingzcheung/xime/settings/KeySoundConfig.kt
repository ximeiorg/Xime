package com.kingzcheung.xime.settings

import java.io.File

/** 按键音效取值解析：内置名 / none / 相对 rime/ 的自定义音频文件。 */
internal object KeySoundConfig {
    const val NONE = "none"
    const val MAX_FILE_BYTES = 256L * 1024L
    const val MAX_CUSTOM_FILES = 48
    const val MAX_TOTAL_BYTES = 2L * 1024L * 1024L
    const val MAX_DURATION_MS = 2000L

    val BUILTIN_NAMES: Set<String> = setOf("standard", "delete", "space", "enter")

    fun isBuiltin(ref: String): Boolean = ref in BUILTIN_NAMES

    fun isNone(ref: String): Boolean = ref.equals(NONE, ignoreCase = true)

    /** 未配置 sound 时按按键 id 回退到既有内置分类。 */
    fun legacyKeyType(key: String): String = when (key) {
        "delete", "clear_composition" -> "delete"
        "enter", "newline" -> "enter"
        "space" -> "space"
        else -> "standard"
    }

    /**
     * 解析相对 `rime/` 的自定义音效路径。
     * 越界路径、绝对路径、不存在/空文件/超过大小上限的文件返回 null。
     */
    fun resolveFile(rimeDir: File, ref: String, maxBytes: Long = MAX_FILE_BYTES): File? {
        val root = try {
            rimeDir.canonicalFile
        } catch (_: Exception) {
            return null
        }
        return resolveFileUnder(root, ref, maxBytes)
    }

    private fun resolveFileUnder(root: File, ref: String, maxBytes: Long): File? {
        if (ref.isBlank() || isNone(ref) || isBuiltin(ref)) return null
        if (ref.startsWith("/")) return null
        return try {
            val file = File(root, ref).canonicalFile
            if (!file.path.startsWith(root.path + File.separator)) return null
            if (!file.isFile || file.length() <= 0L || file.length() > maxBytes) return null
            file
        } catch (_: Exception) {
            null
        }
    }

    /**
     * 批量解析并限制总量：同一文件被多个键引用只计一次；
     * 超过单文件大小、唯一文件数或总字节数的引用丢弃（不打断其它音效）。
     */
    fun resolveFiles(
        rimeDir: File,
        refs: Set<String>,
        maxFiles: Int = MAX_CUSTOM_FILES,
        maxTotalBytes: Long = MAX_TOTAL_BYTES,
    ): Map<String, File> {
        val result = LinkedHashMap<String, File>()
        val uniquePaths = HashMap<String, File>()
        val root = try {
            rimeDir.canonicalFile
        } catch (_: Exception) {
            return emptyMap()
        }
        var totalBytes = 0L
        for (ref in refs.sorted()) {
            val file = resolveFileUnder(root, ref, MAX_FILE_BYTES) ?: continue
            if (!uniquePaths.containsKey(file.absolutePath)) {
                if (uniquePaths.size >= maxFiles) continue
                if (totalBytes + file.length() > maxTotalBytes) continue
                totalBytes += file.length()
                uniquePaths[file.absolutePath] = file
            }
            result[ref] = file
        }
        return result
    }
}
