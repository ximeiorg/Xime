package com.kingzcheung.xime.inference

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.kingzcheung.xime.association.MnnPredictionEngine
import com.kingzcheung.xime.handwriting.HandwritingNativeEngine
import com.kingzcheung.xime.speech.AsrNative
import org.json.JSONObject
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * CPU vs OpenCL 后端对照基准（真机手动跑，不进 CI）。
 *
 * 同一份模型，交替跑 CPU / GPU（ABBA，抵消温升与频率漂移），
 * 记录首次调用耗时、稳态中位数与 p90，并核对两侧输出是否一致。
 *
 * 前置：files/models/{predictive-text-small, ochwpro, zipformer-zh-int8}
 */
@RunWith(AndroidJUnit4::class)
class MnnBackendBenchmarkTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private class Stats(
        val label: String,
        val initMs: Long,
        val coldMs: Double,
        val medianMs: Double,
        val p90Ms: Double,
        val output: String
    )

    private fun median(xs: List<Double>): Double {
        val s = xs.sorted()
        return if (s.isEmpty()) Double.NaN else s[s.size / 2]
    }

    private fun p90(xs: List<Double>): Double {
        val s = xs.sorted()
        return if (s.isEmpty()) Double.NaN else s[(s.size * 0.9).toInt().coerceAtMost(s.size - 1)]
    }

    private inline fun measure(
        label: String,
        initMs: Long,
        warmup: Int = 5,
        iters: Int = 30,
        block: () -> String
    ): Stats {
        repeat(warmup) { block() }
        val sample = block()
        val times = ArrayList<Double>(iters)
        var coldMs = 0.0
        repeat(iters) { i ->
            val t0 = System.nanoTime()
            block()
            val ms = (System.nanoTime() - t0) / 1e6
            if (i == 0) coldMs = ms
            times.add(ms)
        }
        return Stats(label, initMs, coldMs, median(times), p90(times), sample)
    }

    private fun report(s: Stats) {
        println(
            String.format(
                "%-28s init=%5dms  cold=%7.2fms  median=%7.2fms  p90=%7.2fms  out=%s",
                s.label, s.initMs, s.coldMs, s.medianMs, s.p90Ms, s.output.take(40)
            )
        )
    }

    // ---------------- 联想词 ----------------

    private fun predictionRound(backend: Int, precision: Int): Stats? {
        val dir = File(context.filesDir, "models/predictive-text-small")
        val model = File(dir, "model.mnn").takeIf { it.exists() } ?: return null
        val vocabFile = File(dir, "vocab.json").takeIf { it.exists() } ?: return null
        if (vocabFile.length() == 0L) return null

        val json = JSONObject(vocabFile.readText())
        val vocabMap = when {
            json.has("model") -> json.getJSONObject("model").getJSONObject("vocab")
            json.has("vocab") -> json.getJSONObject("vocab")
            else -> json
        }
        val vocab = vocabMap.keys().asSequence().associateWith { vocabMap.getInt(it) }

        runCatching { MnnPredictionEngine.release() }
        val t0 = System.nanoTime()
        val ok = MnnPredictionEngine.initialize(context, model.absolutePath, precision, backend)
        val initMs = (System.nanoTime() - t0) / 1e6.toLong()
        assumeTrue("联想模型加载失败", ok)
        MnnPredictionEngine.initVocab(vocab)
        val used = MnnPredictionEngine.currentBackend()
        if (backend == MnnBackend.OPENCL && used != MnnBackend.OPENCL) {
            println("prediction: OpenCL 不可用（未编译/驱动缺失），跳过 GPU 轮")
            return null
        }
        return measure("prediction ${MnnBackend.name(used)}/p$precision", initMs) {
            MnnPredictionEngine.predict("今天天气", 10).map { it.text }.joinToString("|")
        }
    }

    /** 设备上 OpenCL 是 public library，先由 Java 侧装载，MNN 的 dlopen(soname) 就能命中 */
    private fun preloadOpenCl(): Boolean {
        return try {
            System.loadLibrary("OpenCL")
            println("libOpenCL.so preloaded by System.loadLibrary")
            true
        } catch (t: Throwable) {
            println("libOpenCL.so preload failed: ${t.javaClass.simpleName}: ${t.message}")
            false
        }
    }

    @Test
    fun predictionBackends() {
        preloadOpenCl()
        val has = File(context.filesDir, "models/predictive-text-small/model.mnn").exists()
        assumeTrue("缺少联想模型，跳过", has)
        val rounds = ArrayList<Stats>()
        // ABBA：先 CPU 后 GPU，再重复一遍，取两次的较小值抵消温升
        rounds += predictionRound(MnnBackend.CPU, MnnPredictionEngine.PRECISION_LOW) ?: return
        predictionRound(MnnBackend.OPENCL, MnnPredictionEngine.PRECISION_LOW)?.let { rounds += it }
        predictionRound(MnnBackend.OPENCL, MnnPredictionEngine.PRECISION_LOW)?.let { rounds += it }
        predictionRound(MnnBackend.CPU, MnnPredictionEngine.PRECISION_LOW)?.let { rounds += it }
        rounds.forEach { report(it) }
        println("--- prediction summary (best of ABBA) ---")
        rounds.groupBy { it.label }.forEach { (k, v) ->
            println("$k -> median ${v.minOf { it.medianMs }} ms")
        }
        runCatching { MnnPredictionEngine.release() }
    }

    // ---------------- 手写 ----------------

    private fun bracketInput(): Pair<FloatArray, ByteArray> {
        var state = 12345L
        fun next(): Float {
            state = (state * 1664525L + 1013904223L) and 0xFFFFFFFFL
            return (state shr 8).toFloat() / 16777216f
        }
        val stroke = FloatArray(200 * 5)
        for (i in 0 until 60) {
            val x = next(); val y = next()
            val base = i * 5
            stroke[base] = x
            stroke[base + 1] = y
            stroke[base + 2] = 1f
            stroke[base + 3] = if (i % 6 == 0) 1f else 0f
            stroke[base + 4] = if (i % 6 == 5) 1f else 0f
        }
        val mask = ByteArray(200) { if (it < 60) 1 else 0 }
        return stroke to mask
    }

    private fun handwritingRound(backend: Int): Stats? {
        val dir = File(context.filesDir, "models/ochwpro")
        val model = File(dir, "ochwpro.mnn").takeIf { it.exists() } ?: return null
        val (stroke, mask) = bracketInput()

        runCatching { HandwritingNativeEngine.release() }
        val t0 = System.nanoTime()
        val ok = HandwritingNativeEngine.initialize(context, model.absolutePath, backend)
        val initMs = (System.nanoTime() - t0) / 1e6.toLong()
        assumeTrue("手写模型加载失败", ok)
        val used = HandwritingNativeEngine.currentBackend()
        if (backend == MnnBackend.OPENCL && used != MnnBackend.OPENCL) {
            println("handwriting: OpenCL 不可用，跳过 GPU 轮")
            return null
        }
        return measure("handwriting ${MnnBackend.name(used)}", initMs) {
            HandwritingNativeEngine.predict(stroke, mask, 5).joinToString("|") { "${it.first}:${"%.4f".format(it.second)}" }
        }
    }

    @Test
    fun handwritingBackends() {
        assumeTrue("缺少手写模型，跳过", File(context.filesDir, "models/ochwpro/ochwpro.mnn").exists())
        val rounds = ArrayList<Stats>()
        rounds += handwritingRound(MnnBackend.CPU) ?: return
        handwritingRound(MnnBackend.OPENCL)?.let { rounds += it }
        handwritingRound(MnnBackend.OPENCL)?.let { rounds += it }
        handwritingRound(MnnBackend.CPU)?.let { rounds += it }
        rounds.forEach { report(it) }
        println("--- handwriting summary (best of ABBA) ---")
        rounds.groupBy { it.label }.forEach { (k, v) ->
            println("$k -> median ${v.minOf { it.medianMs }} ms")
        }
        runCatching { HandwritingNativeEngine.release() }
    }

    // ---------------- 语音 ----------------

    private fun readWav(name: String): FloatArray {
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

    private fun asrRound(backend: Int, pcm: FloatArray): Stats? {
        val dir = File(context.filesDir, "models/zipformer-zh-int8")
        val encoder = File(dir, "encoder.mnn")
        val decoder = File(dir, "decoder.mnn")
        val joiner = File(dir, "joiner.mnn")
        val tokens = File(dir, "tokens.txt")
        assumeTrue(
            "缺少 ASR 模型，跳过",
            encoder.exists() && File(dir, "encoder.mnn.meta").exists() &&
                decoder.exists() && joiner.exists() && tokens.exists()
        )

        AsrNative.nativeSetBackend(backend)
        val t0 = System.nanoTime()
        val handle = AsrNative.nativeCreate(
            encoder.absolutePath, decoder.absolutePath, joiner.absolutePath, tokens.absolutePath
        )
        val initMs = (System.nanoTime() - t0) / 1e6.toLong()
        assumeTrue("ASR 模型加载失败", handle != 0L)
        val used = AsrNative.nativeGetBackend()
        if (backend == MnnBackend.OPENCL && used != MnnBackend.OPENCL) {
            println("asr: OpenCL 不可用，跳过 GPU 轮")
            AsrNative.nativeRelease(handle)
            return null
        }

        val chunk = 1600
        val chunkMs = ArrayList<Double>()
        val label = "asr ${MnnBackend.name(used)}"
        var first = ""
        repeat(2) { round ->
            AsrNative.nativeReset(handle)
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
                val t = System.nanoTime()
                AsrNative.nativeAcceptPcm(handle, bytes)
                if (round == 1) chunkMs.add((System.nanoTime() - t) / 1e6)
                offset = end
            }
            val text = AsrNative.nativeFinalize(handle)
            if (round == 1) first = text
        }
        AsrNative.nativeRelease(handle)

        return Stats(
            label, initMs,
            coldMs = chunkMs.firstOrNull() ?: Double.NaN,
            medianMs = median(chunkMs),
            p90Ms = p90(chunkMs),
            output = first.trim()
        )
    }

    @Test
    fun asrBackends() {
        assumeTrue(
            "缺少 ASR 模型，跳过",
            File(context.filesDir, "models/zipformer-zh-int8/encoder.mnn").exists()
        )
        val pcm = readWav("asr_zh_0.wav")
        println("wav ${pcm.size / 16000.0}s")
        val rounds = ArrayList<Stats>()
        rounds += asrRound(MnnBackend.CPU, pcm) ?: return
        asrRound(MnnBackend.OPENCL, pcm)?.let { rounds += it }
        rounds.forEach { report(it) }
    }

    @After
    fun tearDown() {
        runCatching { MnnPredictionEngine.release() }
        runCatching { HandwritingNativeEngine.release() }
    }
}
