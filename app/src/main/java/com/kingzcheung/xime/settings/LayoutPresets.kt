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
 * 默认布局表示不写自定义配置：应用默认布局会删除当前的 xime.custom.yaml，
 * 并一并回收已应用布局登记的资源文件（themes/fonts/sounds），回到内置默认布局。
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

    /** 默认布局：移除 xime.custom.yaml 以及上次应用布局释放的全部资源，真正回到默认布局。 */
    private fun restoreDefault(context: Context, target: File): Boolean {
        val appliedFiles = SettingsPreferences.getAppliedLayoutFiles(context)
        if (!target.isFile && appliedFiles.isEmpty()) return false
        return runCatching {
            val ok = XimeIndexSource.deleteLayoutFiles(
                context,
                (appliedFiles + FILE_NAME).distinct(),
            )
            SettingsPreferences.clearAppliedLayout(context)
            ok
        }.getOrDefault(false)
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
