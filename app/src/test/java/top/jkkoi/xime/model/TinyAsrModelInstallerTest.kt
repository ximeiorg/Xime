package top.jkkoi.xime.model

import com.kingzcheung.xime.model.ModelCategory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.GZIPOutputStream

class TinyAsrModelInstallerTest {
    @get:Rule val temp = TemporaryFolder()
    private val installer = TinyAsrModelInstaller
    private val resources = TinyAsrModelResources
    private val abcHash = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"

    @Test
    fun `固定清单不可被远程同名条目替换`() {
        val original = resources.withBuiltIn(emptyList()).single()
        val other = original.copy(id = "other")
        val merged = resources.withBuiltIn(listOf(original.copy(versions = emptyList()), other, original))
        assertEquals(listOf(other, original), merged)
        assertEquals(ModelCategory.ASR, original.category)
        assertEquals(listOf("zh.tzf", "silero_vad.onnx"), original.files.map { it.name })
        assertTrue(original.files.all { it.downloadUrl.endsWith("/${resources.REVISION}/models/${it.name}.gz") })
        assertEquals(39_185_302L, resources.files.sumOf { it.compressedSize })
        assertEquals(52_056_506L, resources.files.sumOf { it.size })
    }

    @Test
    fun `拒绝截断超长以及等长篡改`() {
        for (data in listOf("ab", "abcd", "abd")) {
            val output = temp.newFile()
            assertThrows(IOException::class.java) {
                runBlocking { installer.copyVerified(data.byteInputStream(), output, 3, abcHash) }
            }
            assertTrue(output.length() <= 3L)
        }
    }

    @Test
    fun `gzip 完整读到尾后校验解压内容`() {
        val compressed = ByteArrayOutputStream().apply {
            GZIPOutputStream(this).use { it.write("abc".toByteArray()) }
        }.toByteArray()
        val archive = temp.newFile()
        val output = temp.newFile()
        val resource = resources.recognizer.copy(size = 3, sha256 = abcHash)
        archive.writeBytes(compressed)
        runBlocking { installer.extract(archive, output, resource) }
        assertArrayEquals("abc".toByteArray(), output.readBytes())
        archive.writeBytes(compressed.copyOf(compressed.size - 2))
        assertThrows(IOException::class.java) {
            runBlocking { installer.extract(archive, output, resource) }
        }
    }

    @Test
    fun `缺文件或无标记不能发布并保留原安装`() {
        val dir = temp.newFolder("installed")
        val old = File(dir, "old").apply { writeText("原有文件") }
        val stage = temp.newFolder("stage")
        assertFalse(installer.isInstalled(stage))
        val marker = File(stage, ".verified-${resources.REVISION}")
        marker.createNewFile()
        assertFalse(installer.isInstalled(stage))
        assertThrows(IllegalStateException::class.java) {
            installer.publish(stage, dir, File(temp.root, "backup"))
        }
        assertEquals("原有文件", old.readText())
    }
}
