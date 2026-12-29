package top.jkkoi.xime.model

import top.jkkoi.xime.model.TinyAsrModelResources.REVISION
import top.jkkoi.xime.model.TinyAsrModelResources.files
import java.io.File
import java.io.IOException
import java.security.MessageDigest

internal object TinyAsrModelInstaller {
    private const val MARKER = ".verified-$REVISION"

    fun isInstalled(dir: File): Boolean = File(dir, MARKER).isFile && files.all {
        val file = File(dir, it.name)
        file.isFile && file.length() == it.size
    }

    /** 仅在 :asr 冷加载时复核内容，设置页只检查发布标记和大小。 */
    fun verifyForLoad(dir: File) {
        check(isInstalled(dir)) { "TinyASR model missing" }
        for (resource in files) {
            val hash = MessageDigest.getInstance("SHA-256")
            File(dir, resource.name).inputStream().use { stream ->
                val buffer = ByteArray(65536)
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    hash.update(buffer, 0, count)
                }
            }
            if (hash.hexDigest() != resource.sha256) {
                File(dir, MARKER).delete()
                throw IOException("${resource.name} 校验失败，请重新下载")
            }
        }
    }

    private fun MessageDigest.hexDigest() = digest().joinToString("") { "%02x".format(it) }
}
