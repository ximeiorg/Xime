package com.kingzcheung.xime.association

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 联想词 base v2 模型（MNN）真机验收。
 *
 * 基准来自模型 README 的 fp32 示例：`今天天气` 应为「不错 / 还 / 不好 / 很 / 太」，
 * 且 v2 训练语料无句边界，编码时**不能**前置 [BOS]（v1 系相反）。
 *
 * 前置：files/models/predictive-text-base-v2/{vocab.json, model.mnn}
 */
@RunWith(AndroidJUnit4::class)
class MnnPredictionV2ModelTest {

    private lateinit var context: Context
    private var mnnPath: String? = null

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        val dir = File(context.filesDir, "models/predictive-text-base-v2")
        val vocabFile = File(dir, "vocab.json").takeIf { it.exists() }
        val modelFile = File(dir, "model.mnn").takeIf { it.exists() }
        assumeTrue("缺少 v2 模型的 vocab.json / model.mnn，跳过", vocabFile != null && modelFile != null)

        mnnPath = modelFile!!.absolutePath
        val json = JSONObject(vocabFile!!.readText())
        val vocabMap = when {
            json.has("model") -> json.getJSONObject("model").getJSONObject("vocab")
            json.has("vocab") -> json.getJSONObject("vocab")
            else -> json
        }
        val vocab = vocabMap.keys().asSequence().associateWith { vocabMap.getInt(it) }
        assertEquals("v2 词表大小与模型 embedding 不一致", 14000, vocab.size)

        assumeTrue("native 库加载失败", MnnPredictionEngine.loadNativeLibrary(context))
        MnnPredictionEngine.setBosPrefix(false)
        assumeTrue("v2 模型加载失败", MnnPredictionEngine.initialize(context, mnnPath!!))
        MnnPredictionEngine.initVocab(vocab)
    }

    @After
    fun tearDown() {
        if (mnnPath != null) MnnPredictionEngine.release()
    }

    @Test
    fun candidatesMatchReadme() {
        val top = MnnPredictionEngine.predict("今天天气", 10).map { it.text }
        println("v2 top10 = $top")
        assertEquals("top1 与 README 示例不一致", "不错", top.first())
        val overlap = top.take(5).toSet().intersect(setOf("不错", "还", "不好", "很", "太")).size
        assertTrue("top5 与 README 示例交集仅 $overlap/5: $top", overlap >= 4)
    }

    /** 加了 [BOS] 会看到没训过的 embedding，候选应有可见差异：用于验证开关真的生效 */
    @Test
    fun bosPrefixChangesCandidates() {
        val withoutBos = MnnPredictionEngine.predict("我觉得", 5).map { it.text }
        MnnPredictionEngine.setBosPrefix(true)
        val withBos = MnnPredictionEngine.predict("我觉得", 5).map { it.text }
        MnnPredictionEngine.setBosPrefix(false)
        println("v2 我觉得 noBOS=$withoutBos withBOS=$withBos")
        assertNotEquals("[BOS] 开关未生效", withoutBos.joinToString(), withBos.joinToString())
    }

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
        println("v2 latency median=${times[times.size / 2]} ms p90=${times[(times.size * 0.9).toInt()]} ms")
        assertTrue(times.first() > 0)
    }
}
