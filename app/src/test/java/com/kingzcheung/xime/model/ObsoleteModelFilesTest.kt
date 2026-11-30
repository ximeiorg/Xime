package com.kingzcheung.xime.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ObsoleteModelFilesTest {

    @Test
    fun `removes onnx after mnn model is in place`() {
        val toDelete = ModelStorage.obsoleteToDelete(
            "predictive-text-small",
            present = setOf("vocab.json", "model.mnn", "model_int8_dynamic.onnx"),
            newModelPresent = true
        )
        assertEquals(listOf("model_int8_dynamic.onnx"), toDelete)
    }

    @Test
    fun `keeps files when new model is missing`() {
        val toDelete = ModelStorage.obsoleteToDelete(
            "predictive-text-small",
            present = setOf("vocab.json", "model_int8_dynamic.onnx"),
            newModelPresent = false
        )
        assertTrue("新权重不在时不能删旧文件", toDelete.isEmpty())
    }

    @Test
    fun `handwriting drops only the old onnx`() {
        val toDelete = ModelStorage.obsoleteToDelete(
            "ochwpro",
            present = setOf("ochwpro.mnn", "ochwpro.onnx", "char_index.json"),
            newModelPresent = true
        )
        assertEquals(listOf("ochwpro.onnx"), toDelete)
    }

    @Test
    fun `asr drops the old onnx triple`() {
        val toDelete = ModelStorage.obsoleteToDelete(
            "zipformer-zh-int8",
            present = setOf(
                "encoder.mnn", "decoder.mnn", "joiner.mnn", "tokens.txt",
                "encoder.int8.onnx", "decoder.onnx", "joiner.int8.onnx"
            ),
            newModelPresent = true
        )
        assertEquals(
            setOf("encoder.int8.onnx", "decoder.onnx", "joiner.int8.onnx"),
            toDelete.toSet()
        )
    }

    @Test
    fun `unknown model id deletes nothing`() {
        val toDelete = ModelStorage.obsoleteToDelete(
            "qwen3-asr-0.6b",
            present = setOf("encoder.mnn", "encoder.int8.onnx"),
            newModelPresent = true
        )
        assertTrue(toDelete.isEmpty())
    }

    @Test
    fun `already clean directory yields nothing`() {
        val toDelete = ModelStorage.obsoleteToDelete(
            "ochwpro",
            present = setOf("ochwpro.mnn", "char_index.json"),
            newModelPresent = true
        )
        assertTrue(toDelete.isEmpty())
    }
}
