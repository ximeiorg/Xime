package com.kingzcheung.xime.association

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 联想词 base 模型（MNN）真机验收。
 *
 * 基准来自 fp32 ONNX 的离线推理：`今天天气` 的 top1 应为「怎么样」，
 * top5 = 怎么样 / 晴 / 真 / 很 / 非常。
 *
 * 前置：files/models/predictive-text-base/{vocab.json, model.mnn}
 */
@RunWith(AndroidJUnit4::class)
class MnnPredictionBaseModelTest {

    private lateinit var context: Context
    private var mnnPath: String? = null

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        val dir = File(context.filesDir, "models/predictive-text-base")
        val vocabFile = File(dir, "vocab.json").takeIf { it.exists() }
        val modelFile = File(dir, "model.mnn").takeIf { it.exists() }
        assumeTrue("缺少 base 模型的 vocab.json / model.mnn，跳过", vocabFile != null && modelFile != null)

        mnnPath = modelFile!!.absolutePath
        val json = JSONObject(vocabFile!!.readText())
        val vocabMap = when {
            json.has("model") -> json.getJSONObject("model").getJSONObject("vocab")
            json.has("vocab") -> json.getJSONObject("vocab")
            else -> json
        }
        val vocab = vocabMap.keys().asSequence().associateWith { vocabMap.getInt(it) }

        assumeTrue("base 模型加载失败", MnnPredictionEngine.initialize(context, mnnPath!!))
        MnnPredictionEngine.initVocab(vocab)
    }

    @After
    fun tearDown() {
        if (mnnPath != null) MnnPredictionEngine.release()
    }

    @Test
    fun candidatesMatchFp32Baseline() {
        val top = MnnPredictionEngine.predict("今天天气", 10).map { it.text }
        println("base top10 = $top")
        assertEquals("top1 与 fp32 基准不一致", "怎么样", top.first())
        val overlap = top.take(5).toSet().intersect(setOf("怎么样", "晴", "真", "很", "非常")).size
        assertTrue("top5 与基准交集仅 $overlap/5", overlap >= 4)
    }

    /** base 比 small 大，打印稳态耗时便于和 small 对照（不设阈值，避免机型差异误报） */
    @Test
    fun latencyIsReported() {
        repeat(5) { MnnPredictionEngine.predict("今天天气", 10) }
        val times = ArrayList<Double>(20)
        repeat(20) {
            val t0 = System.nanoTime()
            MnnPredictionEngine.predict("今天天气", 10)
            times.add((System.nanoTime() - t0) / 1e6)
        }
        times.sort()
        println("base latency median=${times[times.size / 2]} ms p90=${times[(times.size * 0.9).toInt()]} ms")
        assertTrue(times.first() > 0)
    }
}
