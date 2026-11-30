package com.kingzcheung.xime.model

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 真机验证：MNN 权重就位后，旧版 .onnx 会被清理，且不影响新权重。
 *
 * 前置：files/models/ochwpro/{ochwpro.mnn, char_index.json}
 */
@RunWith(AndroidJUnit4::class)
class ModelCleanupTest {

    @Test
    fun obsoleteOnnxIsDeletedWhenMnnPresent() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dir = ModelStorage.getModelDir(context, "ochwpro")
        val newModel = File(dir, ModelStorage.HANDWRITING_MODEL_FILE)
        assumeTrue("缺少 ochwpro.mnn，跳过", newModel.exists())

        val dummy = File(dir, "ochwpro.onnx")
        dummy.writeBytes(ByteArray(1024))
        assertTrue("准备阶段应能写入旧文件", dummy.exists())

        val freed = ModelStorage.removeObsoleteFiles(context, "ochwpro")

        assertFalse("旧 .onnx 应被删除", dummy.exists())
        assertTrue("新权重不能被误删", newModel.exists())
        assertTrue("char_index.json 不能被误删", File(dir, "char_index.json").exists())
        println("freed = $freed bytes")
    }

    @Test
    fun cleanupIsNoOpWithoutNewModel() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dir = ModelStorage.getModelDir(context, "predictive-text-base")
        val hasNew = File(dir, ModelStorage.PREDICTION_MODEL_FILE).exists()
        assumeTrue("base 模型已装，跳过（本用例只验证'新权重缺失时不删'）", !hasNew)

        dir.mkdirs()
        val dummy = File(dir, "model_int8_dynamic.onnx")
        dummy.writeBytes(ByteArray(16))
        ModelStorage.removeObsoleteFiles(context, "predictive-text-base")

        assertTrue("新权重缺失时不能删除旧文件", dummy.exists())
        dummy.delete()
    }
}
