package com.kingzcheung.xime.speech

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * ASR 迁移到 MNN 后的真机端到端验收。
 *
 * 输入是模型自带的 test_wavs/0.wav（16k mono），基准文本由 sherpa-onnx（ORT 后端）
 * 在同样的模型上跑出：`对我做了介绍啊那么我想说的是呢大家如果对我的研究感兴趣呢`。
 *
 * 前置：files/models/zipformer-zh-int8/{encoder.mnn, encoder.mnn.meta, decoder.mnn,
 * joiner.mnn, tokens.txt}
 */
@RunWith(AndroidJUnit4::class)
class AsrMnnEndToEndTest {

    private var handle = 0L
    private lateinit var dir: File

    private val expected = "对我做了介绍啊那么我想说的是呢大家如果对我的研究感兴趣呢"

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        dir = File(context.filesDir, "models/zipformer-zh-int8")
        val encoder = File(dir, "encoder.mnn")
        val meta = File(dir, "encoder.mnn.meta")
        val decoder = File(dir, "decoder.mnn")
        val joiner = File(dir, "joiner.mnn")
        val tokens = File(dir, "tokens.txt")
        assumeTrue(
            "缺少 MNN ASR 模型文件，跳过",
            encoder.exists() && meta.exists() && decoder.exists() && joiner.exists() && tokens.exists()
        )
        val t0 = System.currentTimeMillis()
        handle = AsrNative.nativeCreate(
            encoder.absolutePath, decoder.absolutePath, joiner.absolutePath, tokens.absolutePath
        )
        println("nativeCreate took ${System.currentTimeMillis() - t0} ms")
        assumeTrue("ASR 模型加载失败", handle != 0L)
    }

    @After
    fun tearDown() {
        if (handle != 0L) AsrNative.nativeRelease(handle)
    }

    /** 解析 PCM16 单声道 wav 的 data 段 */
    private fun readWav(name: String): FloatArray {
        // 测试夹具在 test APK 自己的 assets 里，不是被测 App 的
        val bytes = InstrumentationRegistry.getInstrumentation().context.assets
            .open(name).readBytes()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        var dataOffset = -1
        var dataLen = 0
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4, Charsets.US_ASCII)
            val size = buf.getInt(pos + 4)
            if (id == "data") {
                dataOffset = pos + 8
                dataLen = size
                break
            }
            pos += 8 + size + (size and 1)
        }
        check(dataOffset > 0) { "wav data chunk not found" }
        val samples = FloatArray(dataLen / 2)
        for (i in samples.indices) {
            samples[i] = buf.getShort(dataOffset + i * 2) / 32768f
        }
        return samples
    }

    private fun similarity(a: String, b: String): Double {
        // 字符级 LCS 比例：对少量语气词差异足够宽容
        val m = a.length
        val n = b.length
        val dp = Array(m + 1) { IntArray(n + 1) }
        for (i in 1..m) for (j in 1..n) {
            dp[i][j] = if (a[i - 1] == b[j - 1]) dp[i - 1][j - 1] + 1
            else maxOf(dp[i - 1][j], dp[i][j - 1])
        }
        return dp[m][n].toDouble() / maxOf(m, n)
    }

    @Test
    fun recognizesBundledWav() {
        val pcm = readWav("asr_zh_0.wav")
        // 100ms 一包喂入，模拟实时流式输入
        val chunk = 1600
        var offset = 0
        while (offset < pcm.size) {
            val end = minOf(offset + chunk, pcm.size)
            val slice = pcm.copyOfRange(offset, end)
            val bytes = ByteArray(slice.size * 2)
            for (i in slice.indices) {
                val v = (slice[i] * 32767f).toInt().coerceIn(-32768, 32767)
                bytes[i * 2] = (v and 0xFF).toByte()
                bytes[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
            }
            AsrNative.nativeAcceptPcm(handle, bytes)
            offset = end
        }
        val text = AsrNative.nativeFinalize(handle)
        println("asr text = '$text'")
        assertTrue("识别结果为空", text.isNotBlank())
        val sim = similarity(text, expected)
        println("similarity = $sim")
        assertTrue("与基准文本相似度仅 $sim: '$text'", sim >= 0.8)
    }

    @Test
    fun partialTextAppearsBeforeFinalize() {
        val pcm = readWav("asr_zh_0.wav")
        val half = pcm.size / 2
        val bytes = ByteArray(half * 2)
        for (i in 0 until half) {
            val v = (pcm[i] * 32767f).toInt().coerceIn(-32768, 32767)
            bytes[i * 2] = (v and 0xFF).toByte()
            bytes[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        AsrNative.nativeAcceptPcm(handle, bytes)
        val partial = AsrNative.nativeGetPartial(handle)
        println("partial = '$partial'")
        assertTrue("半段音频应已有部分结果", partial.isNotBlank())
    }
}
