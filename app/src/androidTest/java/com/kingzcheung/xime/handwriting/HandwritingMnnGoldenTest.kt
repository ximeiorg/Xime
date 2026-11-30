package com.kingzcheung.xime.handwriting

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 手写模型（ochwpro）迁移到 MNN 后的真机验收。
 *
 * 输入由固定 LCG 生成，与 Mac 上用 ONNX fp32 跑出的基准一致：
 * top5 = [1044, 63, 111, 6582, 1587]。设备上走 fp16，允许名次轻微抖动。
 *
 * 前置：files/models/ochwpro/{ochwpro.mnn, char_index.json}
 */
@RunWith(AndroidJUnit4::class)
class HandwritingMnnGoldenTest {

    private lateinit var context: Context
    private var modelPath: String? = null

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        val dir = File(context.filesDir, "models/ochwpro")
        val model = File(dir, "ochwpro.mnn").takeIf { it.exists() }
            ?: File(context.filesDir, "ochwpro.mnn").takeIf { it.exists() }
        assumeTrue("缺少 ochwpro.mnn，跳过", model != null)
        modelPath = model!!.absolutePath
        assumeTrue("MNN 手写模型加载失败", HandwritingNativeEngine.initialize(context, modelPath!!))
    }

    @After
    fun tearDown() {
        if (modelPath != null) HandwritingNativeEngine.release()
    }

    /** 与基准脚本逐位一致：24 位整数转 float，避免浮点累积误差 */
    private fun generate(n: Int = 60): Pair<FloatArray, ByteArray> {
        var state = 12345L
        fun next(): Float {
            state = (state * 1664525L + 1013904223L) and 0xFFFFFFFFL
            return (state shr 8).toFloat() / 16777216f
        }
        val stroke = FloatArray(200 * 5)
        for (i in 0 until n) {
            val x = next()
            val y = next()
            val base = i * 5
            stroke[base] = x
            stroke[base + 1] = y
            stroke[base + 2] = 1f
            stroke[base + 3] = if (i % 6 == 0) 1f else 0f
            stroke[base + 4] = if (i % 4 == 0) 1f else 0f
        }
        val mask = ByteArray(200)
        for (i in 0 until n) mask[i] = 1
        return stroke to mask
    }

    @Test
    fun goldenTop5MatchesOnnxBaseline() {
        val (stroke, mask) = generate()
        val result = HandwritingNativeEngine.predict(stroke, mask, 5)
        val ids = result.map { it.first }
        println("handwriting mnn top5 = $ids")

        assertTrue("候选为空", result.isNotEmpty())
        assertEquals("top1 与 ONNX fp32 基准不一致", 1044, ids.first())
        val expected = listOf(1044, 63, 111, 6582, 1587)
        val overlap = ids.take(5).toSet().intersect(expected.toSet()).size
        assertTrue("top5 与基准交集仅 $overlap/5", overlap >= 4)
        // softmax 后应当是合法概率且降序
        for (i in 0 until result.size - 1) {
            assertTrue("候选未按分数降序", result[i].second >= result[i + 1].second)
        }
        assertTrue("分数不在 (0,1] 区间", result.first().second in 0f..1f)
    }

    @Test
    fun predictionIsDeterministic() {
        val (stroke, mask) = generate()
        val a = HandwritingNativeEngine.predict(stroke, mask, 5).map { it.first }
        val b = HandwritingNativeEngine.predict(stroke, mask, 5).map { it.first }
        assertEquals(a, b)
    }

    /** mask 必须真正生效：屏蔽后半段笔画后结果应当变化 */
    @Test
    fun maskAffectsResult() {
        val (stroke, mask) = generate()
        val full = HandwritingNativeEngine.predict(stroke, mask, 5).map { it.first }

        val shortMask = ByteArray(200)
        for (i in 0 until 20) shortMask[i] = 1
        val short = HandwritingNativeEngine.predict(stroke, shortMask, 5).map { it.first }

        println("mask full=$full short=$short")
        assertTrue("mask 变化未影响输出，boolean 输入可能未生效", full != short)
    }
}
