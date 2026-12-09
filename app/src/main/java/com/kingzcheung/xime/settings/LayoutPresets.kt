package com.kingzcheung.xime.settings

import android.content.Context
import android.util.Log
import com.kingzcheung.xime.ui.settings.KeyboardLayoutPreset
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * 内置键盘布局的落盘逻辑：把 [KeyboardLayoutPreset] 对应的 `xime.custom.yaml` 写到
 * rime 用户目录（`files/rime/`）。
 *
 * 只覆盖「我们自己写进去」的文件：默认布局表示不写自定义配置，但如果当前文件与某个
 * 内置预设逐字节相同（说明是向导或布局市场刚写进去的），就删掉它回到基座，
 * 避免把用户自己写的配置误删。
 */
object LayoutPresets {
    private const val TAG = "LayoutPresets"
    const val FILE_NAME = "xime.custom.yaml"

    fun rimeDir(context: Context): File = File(context.filesDir, "rime")

    fun targetFile(context: Context): File = File(rimeDir(context), FILE_NAME)

    /** 内置预设的 asset 路径；默认布局返回 null（不写文件）。 */
    fun assetPath(preset: KeyboardLayoutPreset): String? = preset.presetAsset

    /**
     * 应用布局。
     *
     * @return true 表示配置已变更，调用方需要重载键盘配置。
     */
    fun apply(context: Context, preset: KeyboardLayoutPreset): Boolean {
        val target = targetFile(context)
        val assetPath = assetPath(preset)
        if (assetPath == null) return restoreDefault(context, target)

        val content = runCatching { context.assets.open(assetPath).use { it.readBytes() } }
            .getOrElse {
                Log.e(TAG, "read preset asset failed: $assetPath", it)
                return false
            }
        if (target.isFile && target.readBytes().contentEquals(content)) return false
        return writeAtomically(target, content)
    }

    /** 默认布局：仅当当前文件确实来自内置预设时才删除。 */
    private fun restoreDefault(context: Context, target: File): Boolean {
        if (!target.isFile) return false
        val current = runCatching { target.readBytes() }.getOrNull() ?: return false
        val isBuiltIn = KeyboardLayoutPreset.entries.any { preset ->
            val path = preset.presetAsset ?: return@any false
            runCatching { context.assets.open(path).use { it.readBytes() }.contentEquals(current) }
                .getOrDefault(false)
        }
        if (!isBuiltIn) return false
        return runCatching { target.delete() }.getOrDefault(false)
    }

    /** 原子落盘：写同目录 tmp 再 rename，避免进程被杀留下半截 YAML。 */
    private fun writeAtomically(target: File, content: ByteArray): Boolean = try {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeBytes(content)
        Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        true
    } catch (e: Exception) {
        Log.e(TAG, "write $FILE_NAME failed", e)
        File(target.parentFile, "${target.name}.tmp").delete()
        false
    }
}
