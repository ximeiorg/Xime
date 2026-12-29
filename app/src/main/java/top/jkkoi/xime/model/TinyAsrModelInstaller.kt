package top.jkkoi.xime.model

import com.kingzcheung.xime.model.ModelDownloadState
import com.kingzcheung.xime.speech.AsrSupport
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import top.jkkoi.xime.model.TinyAsrModelResources.ID
import top.jkkoi.xime.model.TinyAsrModelResources.REVISION
import top.jkkoi.xime.model.TinyAsrModelResources.files
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import kotlin.coroutines.coroutineContext

internal object TinyAsrModelInstaller {
    private val downloadLock = Mutex()
    private const val MARKER = ".verified-$REVISION"
    private const val STAGE = ".$ID.part"
    private const val BACKUP = ".$ID.previous"

    fun ownsDirectory(name: String) = name == ID || name == STAGE || name == BACKUP

    fun delete(dir: File): Boolean {
        require(dir.name == ID)
        val root = checkNotNull(dir.parentFile)
        if (!downloadLock.tryLock()) return false
        return try {
            AsrSupport.changeModelFiles(ID) {
                File(root, STAGE).deleteRecursively() && File(root, BACKUP).deleteRecursively() &&
                    dir.deleteRecursively()
            }
        } finally {
            downloadLock.unlock()
        }
    }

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

    suspend fun install(client: OkHttpClient, dir: File, progress: (ModelDownloadState) -> Unit) =
        downloadLock.withLock {
            val root = checkNotNull(dir.parentFile)
            require(dir.name == ID)
            root.mkdirs()
            val stage = File(root, STAGE)
            val backup = File(root, BACKUP)
            if (!dir.exists() && backup.isDirectory) check(backup.renameTo(dir))
            check(stage.deleteRecursively() && stage.mkdir())
            try {
                val total = files.sumOf { it.compressedSize }
                val required = files.sumOf { it.size } + files.maxOf { it.compressedSize }
                if (stage.usableSpace < required) throw IOException("存储空间不足")
                var completed = 0L
                for (resource in files) {
                    coroutineContext.ensureActive()
                    val archive = File(stage, "${resource.name}.gz")
                    val request = Request.Builder().url(resource.url).header("Accept-Encoding", "identity").build()
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                        val body = response.body ?: throw IOException("Empty response")
                        copyVerified(body.byteStream(), archive, resource.compressedSize, resource.compressedSha256) {
                            val count = completed + it
                            progress(ModelDownloadState.Downloading(count.toFloat() / total, count, total))
                        }
                    }
                    extract(archive, File(stage, resource.name), resource)
                    check(archive.delete())
                    completed += resource.compressedSize
                }
                coroutineContext.ensureActive()
                check(File(stage, MARKER).createNewFile())
                check(AsrSupport.changeModelFiles(ID) { publish(stage, dir, backup) }) { "请先结束语音识别，再安装模型" }
            } finally {
                stage.deleteRecursively()
            }
        }

    internal suspend fun extract(archive: File, target: File, resource: TinyAsrModelResources.Resource) {
        archive.inputStream().buffered().use { compressed ->
            GZIPInputStream(compressed).use { input ->
                copyVerified(input, target, resource.size, resource.sha256)
            }
        }
    }

    internal fun publish(stage: File, dir: File, backup: File): Boolean {
        check(isInstalled(stage))
        check(backup.deleteRecursively())
        if (dir.exists()) check(dir.renameTo(backup))
        if (!stage.renameTo(dir)) {
            if (backup.exists()) check(backup.renameTo(dir))
            throw IOException("无法安装 TinyASR 模型")
        }
        backup.deleteRecursively()
        return true
    }

    internal suspend fun copyVerified(
        input: InputStream,
        file: File,
        expectedSize: Long,
        sha256: String,
        onBytes: (Long) -> Unit = {},
    ) {
        val hash = MessageDigest.getInstance("SHA-256")
        var count = 0L
        file.outputStream().buffered().use { out ->
            val buffer = ByteArray(65536)
            while (true) {
                coroutineContext.ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                count += n
                if (count > expectedSize) throw IOException("${file.name} 超出预期大小")
                hash.update(buffer, 0, n)
                out.write(buffer, 0, n)
                onBytes(count)
            }
        }
        if (count != expectedSize || hash.hexDigest() != sha256) {
            throw IOException("${file.name} 完整性校验失败")
        }
    }

    private fun MessageDigest.hexDigest() = digest().joinToString("") { "%02x".format(it) }
}
