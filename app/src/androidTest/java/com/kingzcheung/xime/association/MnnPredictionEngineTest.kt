package com.kingzcheung.xime.association

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.service.InferenceClient
import kotlinx.coroutines.runBlocking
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
 * 联想词模型（MNN）真机验收。
 *
 * 基准候选来自 fp32 ONNX 的离线推理：`今天天气` 的 top1 应为「晴」，
 * 前五名 = 晴 / 怎么样 / 预 / 炎 / 非常。
 *
 * 前置：files/models/predictive-text-small/{vocab.json, model.mnn}
 */
@RunWith(AndroidJUnit4::class)
class MnnPredictionEngineTest {

    private lateinit var context: Context
    private var ready = false
    private var mnnPath: String? = null
    private var vocab: Map<String, Int> = emptyMap()

    private val texts = listOf("今天天气", "我们", "谢谢", "明天见", "你好世界", "hello")
    private val goldenTop5 = setOf("晴", "怎么样", "预", "炎", "非常")

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        val dir = File(context.filesDir, "models/predictive-text-small")
        val vocabFile = firstExisting(dir, "vocab.json")
        val modelFile = firstExisting(dir, "model.mnn")
        ready = vocabFile != null && modelFile != null
        assumeTrue("缺少 vocab.json / model.mnn，跳过", ready)

        mnnPath = modelFile!!.absolutePath
        val json = JSONObject(File(vocabFile!!.absolutePath).readText())
        val vocabMap = when {
            json.has("model") -> json.getJSONObject("model").getJSONObject("vocab")
            json.has("vocab") -> json.getJSONObject("vocab")
            else -> json
        }
        vocab = vocabMap.keys().asSequence().associateWith { vocabMap.getInt(it) }
        println("vocab=${vocab.size}")

        assumeTrue("模型加载失败", MnnPredictionEngine.initialize(context, mnnPath!!))
        MnnPredictionEngine.initVocab(vocab)
    }

    private fun firstExisting(dir: File, name: String): File? =
        File(dir, name).takeIf { it.exists() } ?: File(context.filesDir, name).takeIf { it.exists() }

    @After
    fun tearDown() {
        if (ready) MnnPredictionEngine.release()
    }

    @Test
    fun candidatesMatchFp32Baseline() {
        val top = MnnPredictionEngine.predict("今天天气", 10).map { it.text }
        println("top10 = $top")
        assertEquals("top1 与 fp32 基准不一致", "晴", top.first())
        val overlap = top.take(5).toSet().intersect(goldenTop5).size
        assertTrue("top5 与基准交集仅 $overlap/5", overlap >= 4)
    }

    @Test
    fun allSampleTextsProduceCandidates() {
        for (text in texts) {
            val candidates = MnnPredictionEngine.predict(text, 10)
            println("'$text' -> ${candidates.map { it.text }}")
            assertTrue("'$text' 候选为空", candidates.isNotEmpty())
            assertTrue("分数应降序", candidates.zipWithNext().all { it.first.score >= it.second.score })
        }
    }

    @Test
    fun predictionIsDeterministic() {
        val a = MnnPredictionEngine.predict("今天天气", 10).map { it.text }
        val b = MnnPredictionEngine.predict("今天天气", 10).map { it.text }
        assertEquals(a, b)
    }

    /** 动态序列长度：连续多次推理应复用同一 session 且不崩溃、不串味 */
    @Test
    fun handlesGrowingSequence() {
        val base = "我们明天"
        for (i in base.indices) {
            val candidates = MnnPredictionEngine.predict(base.substring(0, i + 1), 5)
            assertTrue("第 ${i + 1} 个前缀候选为空", candidates.isNotEmpty())
        }
    }

    /** fp16（ARM82）与 fp32 候选应一致 */
    @Test
    fun fp16MatchesFp32() {
        val fp16 = MnnPredictionEngine.predict("今天天气", 10).map { it.text }

        MnnPredictionEngine.release()
        assumeTrue(
            "fp32 session 创建失败",
            MnnPredictionEngine.initialize(context, mnnPath!!, MnnPredictionEngine.PRECISION_NORMAL)
        )
        MnnPredictionEngine.initVocab(vocab)
        val fp32 = MnnPredictionEngine.predict("今天天气", 10).map { it.text }
        println("fp16=$fp16 fp32=$fp32")

        assertEquals("fp16 与 fp32 top1 不一致", fp32.first(), fp16.first())
        assertTrue(
            "fp16 与 fp32 top5 交集仅 ${fp16.take(5).toSet().intersect(fp32.take(5).toSet()).size}/5",
            fp16.take(5).toSet().intersect(fp32.take(5).toSet()).size >= 4
        )

        MnnPredictionEngine.release()
        MnnPredictionEngine.initialize(context, mnnPath!!)
        MnnPredictionEngine.initVocab(vocab)
    }

    /** 全链路：client → binder → :inference 进程 → MNN */
    @Test
    fun inferenceServiceServesPrediction() = runBlocking {
        val client = InferenceClient(context)
        assumeTrue("无法绑定 :inference 服务", client.ensureBound())
        try {
            val vocabPath = File(context.filesDir, "models/predictive-text-small/vocab.json")
                .takeIf { it.exists() } ?: File(context.filesDir, "vocab.json")
            assertTrue(
                "服务端加载模型失败",
                client.loadModel(InferenceClient.MODEL_PREDICTION, mnnPath!!, vocabPath.absolutePath)
            )
            val candidates = client.predict("今天天气", 10)
            println("ipc candidates = ${candidates.map { it.text }}")
            assertTrue("IPC 候选为空", candidates.isNotEmpty())
            assertEquals("晴", candidates.first().text)
        } finally {
            client.unbind()
        }
    }
}
