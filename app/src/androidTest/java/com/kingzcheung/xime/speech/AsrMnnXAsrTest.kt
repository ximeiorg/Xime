package com.kingzcheung.xime.speech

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
 * x-asr-480ms（中英混合 + 标点）MNN 版真机验收。
 *
 * 基准文本由 sherpa-onnx(ORT) 在同一模型上跑出：
 * `这是第一种， 第二种叫呃与 always， always`
 *
 * 前置：files/models/x-asr-480ms-zh-en-punct-int8/{encoder.mnn, encoder.mnn.meta,
 * decoder.mnn, joiner.mnn, tokens.txt}
 */
@RunWith(AndroidJUnit4::class)
class AsrMnnXAsrTest {

    private var handle = 0L
    private val expected = "这是第一种， 第二种叫呃与 always， always"

    @Before
    fun setup() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.filesDir, "models/x-asr-480ms-zh-en-punct-int8")
        val files = listOf("encoder.mnn", "encoder.mnn.meta", "decoder.mnn", "joiner.mnn", "tokens.txt")
        assumeTrue("缺少 x-asr MNN 模型文件，跳过", files.all { File(dir, it).exists() })
        handle = AsrNative.nativeCreate(
            File(dir, "encoder.mnn").absolutePath,
            File(dir, "decoder.mnn").absolutePath,
            File(dir, "joiner.mnn").absolutePath,
            File(dir, "tokens.txt").absolutePath,
        )
        assumeTrue("x-asr 模型加载失败", handle != 0L)
    }

    @After
    fun tearDown() {
        if (handle != 0L) AsrNative.nativeRelease(handle)
    }

    private fun readWav(name: String): FloatArray {
        val bytes = InstrumentationRegistry.getInstrumentation().context.assets.open(name).readBytes()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4, Charsets.US_ASCII)
            val size = buf.getInt(pos + 4)
            if (id == "data") {
                val samples = FloatArray(size / 2)
                for (i in samples.indices) samples[i] = buf.getShort(pos + 8 + i * 2) / 32768f
                return samples
            }
            pos += 8 + size + (size and 1)
        }
        error("wav data chunk not found")
    }

    /**
     * native 层输出的 BPE 文本带 CJK 之间的空格（▁ 标记），
     * 与 VoiceRecognitionHandler 的清洗规则保持一致后再比对。
     */
    private fun normalize(s: String): String {
        val cjk = "\u3400-\u4DBF\u4E00-\u9FFF\uF900-\uFAFF\u3040-\u309F\u30A0-\u30FF"
        var r = Regex("(?<=[$cjk])\\s+(?=[$cjk])").replace(s, "")
        r = Regex("(?<=[，。！？；：、])\\s+(?=[$cjk])").replace(r, "")
        return r.trim()
    }

    private fun similarity(a: String, b: String): Double {
        val m = a.length
        val n = b.length
        val dp = Array(m + 1) { IntArray(n + 1) }
        for (i in 1..m) for (j in 1..n) {
            dp[i][j] = if (a[i - 1] == b[j - 1]) dp[i - 1][j - 1] + 1 else maxOf(dp[i - 1][j], dp[i][j - 1])
        }
        return dp[m][n].toDouble() / maxOf(m, n)
    }

    @Test
    fun recognizesMixedZhEnWithPunctuation() {
        val pcm = readWav("asr_xasr_1.wav")
        val chunk = 1600
        var offset = 0
        while (offset < pcm.size) {
            val end = minOf(offset + chunk, pcm.size)
            val bytes = ByteArray((end - offset) * 2)
            for (i in offset until end) {
                val v = (pcm[i] * 32767f).toInt().coerceIn(-32768, 32767)
                val j = (i - offset) * 2
                bytes[j] = (v and 0xFF).toByte()
                bytes[j + 1] = ((v shr 8) and 0xFF).toByte()
            }
            AsrNative.nativeAcceptPcm(handle, bytes)
            offset = end
        }
        val text = AsrNative.nativeFinalize(handle)
        println("x-asr text = '$text'")
        assertTrue("识别结果为空", text.isNotBlank())
        val sim = similarity(normalize(text), normalize(expected))
        println("x-asr similarity = $sim")
        assertTrue("与基准文本相似度仅 $sim: '$text'", sim >= 0.8)
    }
}
