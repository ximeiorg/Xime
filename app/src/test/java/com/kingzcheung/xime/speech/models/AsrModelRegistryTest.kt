package com.kingzcheung.xime.speech.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AsrModelRegistryTest {

    @Test
    fun `profiles have unique ids`() {
        val ids = AsrModelRegistry.profiles.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun `first profile is the default model`() {
        assertEquals("zipformer-zh-int8", AsrModelRegistry.default.id)
        assertEquals(AsrModelRegistry.profiles.first(), AsrModelRegistry.default)
    }

    @Test
    fun `findById returns registered profile`() {
        val profile = AsrModelRegistry.findById("zipformer-zh-int8")
        assertNotNull(profile)
        val layout = profile!!.layout as AsrLayout.Mnn
        assertEquals("encoder.mnn", layout.encoder)
        assertEquals("decoder.mnn", layout.decoder)
        assertEquals("joiner.mnn", layout.joiner)
        assertEquals("tokens.txt", layout.tokens)
        assertEquals("encoder.mnn.meta", layout.metadata)
    }

    @Test
    fun `findById returns null for unknown id`() {
        assertEquals(null, AsrModelRegistry.findById("not-registered"))
    }

    @Test
    fun `profileOrDefault keeps known profile unchanged`() {
        val known = AsrModelRegistry.findById("zipformer-zh-int8")!!
        assertEquals(known, AsrModelRegistry.profileOrDefault("zipformer-zh-int8"))
    }

    @Test
    fun `profileOrDefault falls back to default layout for unknown id`() {
        val fallback = AsrModelRegistry.profileOrDefault("index-only-model")
        assertEquals("index-only-model", fallback.id)
        // 与旧版硬编码布局一致，保证索引先行、App 未更新时模型仍可加载
        val layout = fallback.layout as AsrLayout.Mnn
        assertEquals("encoder.mnn", layout.encoder)
        assertEquals("decoder.mnn", layout.decoder)
        assertEquals("joiner.mnn", layout.joiner)
        assertEquals("tokens.txt", layout.tokens)
    }

    @Test
    fun `all profiles declare required inference files`() {
        AsrModelRegistry.profiles.forEach { profile ->
            assertTrue(profile.layout.requiredFiles.isNotEmpty())
            assertTrue(profile.layout.requiredFiles.all { it.isNotBlank() })
            assertTrue(profile.downloadUrl.isNotBlank())
        }
    }

    @Test
    fun `x-asr punct profile declares its package layout`() {
        val profile = AsrModelRegistry.findById("x-asr-480ms-zh-en-punct-int8")
        assertNotNull(profile)
        val layout = profile!!.layout as AsrLayout.Mnn
        assertEquals("encoder.mnn", layout.encoder)
        assertEquals("decoder.mnn", layout.decoder)
        assertEquals("joiner.mnn", layout.joiner)
        assertEquals("tokens.txt", layout.tokens)
        assertEquals("encoder.mnn.meta", layout.metadata)
        assertEquals("zh-en", profile.language)
        // 该包为带标点变体：词表含标点 token，描述须注明
        assertTrue(profile.description.contains("标点"))
    }

    @Test
    fun `tinyasr appends a separate two file layout without changing defaults`() {
        assertEquals(
            listOf("zipformer-zh-int8", "x-asr-480ms-zh-en-punct-int8", "tinyasr-zh-int4"),
            AsrModelRegistry.profiles.take(3).map { it.id },
        )
        val layout = AsrModelRegistry.profileOrDefault("tinyasr-zh-int4").layout as AsrLayout.TinyAsr
        assertEquals(listOf("zh.tzf", "silero_vad.onnx"), layout.requiredFiles)
        assertEquals("zh-Hans", layout.languageCode)
    }
}
