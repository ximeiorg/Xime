package top.jkkoi.xime.speech

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.kingzcheung.xime.model.ModelStorage
import com.kingzcheung.xime.service.AsrInferenceClient
import com.kingzcheung.xime.speech.OfflineAsrBackend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import top.jkkoi.xime.model.TinyAsrModelInstaller
import top.jkkoi.xime.model.TinyAsrModelResources
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** 使用真实 :asr 服务、JNI 和已安装的中文模型，不下载权重、不改用户选择。 */
@RunWith(AndroidJUnit4::class)
class TinyAsrEndToEndTest {
    @Test
    fun streamCancelRestartAndFinish() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dir = ModelStorage.getModelDir(context, TinyAsrModelResources.ID)
        assertTrue("请先在被测应用的模型管理中下载 TinyASR 中文模型", TinyAsrModelInstaller.isInstalled(dir))
        val pcm = readPcm()
        val client = AsrInferenceClient(context)
        val preview = CountDownLatch(1)
        val unexpectedCallbacks = AtomicInteger()
        val backend = OfflineAsrBackend(context).apply {
            setCallbacks(
                onResult = { unexpectedCallbacks.incrementAndGet() },
                onPartialResult = { if (it.isNotBlank()) preview.countDown() },
                onStateChange = {},
                onError = { unexpectedCallbacks.incrementAndGet() },
            )
        }
        try {
            assertTrue(client.startAsr(dir.absolutePath, false, backend))
            client.pushAsrAudio(pcm.copyOfRange(0, 3200))
            client.cancelAsr()
            assertTrue(client.startAsr(dir.absolutePath, false, backend))
            for (start in pcm.indices step 3200) {
                client.pushAsrAudio(pcm.copyOfRange(start, minOf(start + 3200, pcm.size)))
            }
            assertTrue("未收到实时预览", preview.await(3, TimeUnit.SECONDS))
            val result = client.stopAsr().filter { it in '\u4e00'..'\u9fff' }
            // 同一音频的参考句见 AsrMnnEndToEndTest，允许标点、语气词和同音字差异。
            val keywords = listOf("介绍", "我想说", "大家", "研究", "感兴趣")
            assertTrue("识别结果与基准句差异过大：$result", keywords.count { it in result } >= 3)
            assertTrue(client.startAsr(dir.absolutePath, false, backend))
            client.pushAsrAudio(ByteArray(3200))
            assertEquals("", client.stopAsr())
            assertEquals("final 应由 stopAsr 同步返回，不得重复回调", 0, unexpectedCallbacks.get())
        } finally {
            client.releaseAsr()
            client.releaseAsr()
        }
    }

    private fun readPcm(): ByteArray {
        val bytes = InstrumentationRegistry.getInstrumentation().context.assets
            .open("asr_zh_0.wav").use { it.readBytes() }
        val wav = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var offset = 12
        var pcm16Mono = false
        while (offset + 8 <= bytes.size) {
            val id = String(bytes, offset, 4, Charsets.US_ASCII)
            val size = wav.getInt(offset + 4)
            offset += 8
            require(size in 0..(bytes.size - offset))
            if (id == "fmt ") {
                pcm16Mono = size >= 16 && wav.getShort(offset).toInt() == 1 &&
                    wav.getShort(offset + 2).toInt() == 1 && wav.getInt(offset + 4) == 16000 &&
                    wav.getShort(offset + 14).toInt() == 16
            }
            if (id == "data") {
                require(pcm16Mono && size >= 3200 && size % 2 == 0)
                return bytes.copyOfRange(offset, offset + size)
            }
            offset += size + (size and 1)
        }
        error("WAV 缺少 data 段")
    }
}
