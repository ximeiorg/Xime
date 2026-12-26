package com.kingzcheung.xime.settings

import android.content.Context
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** 已下载布局包存储：每个布局独立目录，保留多个已下载包互不覆盖。 */
object LayoutStore {
    private const val DIR_NAME = "layout_market"
    private const val PACKAGE_NAME = "package.xly"
    const val LOCAL_PREFIX = "local_"
    const val LOCAL_VERSION = "本地"

    private fun safeId(id: String): String =
        id.replace(Regex("[^A-Za-z0-9._-]"), "_").let { if (it == "." || it == "..") "_" else it }

    fun isLocal(layoutId: String): Boolean = layoutId.startsWith(LOCAL_PREFIX)

    fun localLayoutId(hash: String): String =
        LOCAL_PREFIX + hash.trim().lowercase().take(12)

    fun layoutDir(context: Context, layoutId: String): File =
        File(File(context.filesDir, DIR_NAME), safeId(layoutId))

    fun packageFile(context: Context, layoutId: String): File =
        File(layoutDir(context, layoutId), PACKAGE_NAME)

    fun isDownloaded(context: Context, layoutId: String): Boolean {
        val file = packageFile(context, layoutId)
        return file.isFile && file.length() > 0L
    }

    /** 将已验证的包原子写入布局目录（如已有旧包则整体替换）。 */
    fun storePackage(context: Context, layoutId: String, src: File): Boolean = try {
        val dir = layoutDir(context, layoutId)
        if (!dir.exists() && !dir.mkdirs()) return false
        val dest = packageFile(context, layoutId)
        val tmp = File(dir, "$PACKAGE_NAME.tmp")
        src.copyTo(tmp, overwrite = true)
        Files.move(tmp.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
        true
    } catch (_: Exception) {
        File(layoutDir(context, layoutId), "$PACKAGE_NAME.tmp").delete()
        false
    }

    /** 删除已下载布局包（不影响当前已应用的布局资源），并清理版本记录。 */
    fun deleteDownload(context: Context, layoutId: String): Boolean {
        val dir = layoutDir(context, layoutId)
        val removed = if (dir.exists()) dir.deleteRecursively() else true
        if (removed) MarketVersionStore.removeLayoutVersion(context, layoutId)
        return removed
    }
}
