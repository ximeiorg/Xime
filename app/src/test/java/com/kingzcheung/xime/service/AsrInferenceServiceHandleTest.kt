package com.kingzcheung.xime.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * :asr 进程模型句柄重建判定：切换模型后必须按新目录重建句柄，
 * 否则会复用旧句柄继续跑旧模型（文件名相同的模型曾完全无感）。
 */
class AsrInferenceServiceHandleTest {

    @Test
    fun `尚未加载时需创建句柄`() {
        assertTrue(AsrInferenceService.shouldReloadHandle(null, "/models/x-asr"))
    }

    @Test
    fun `同一模型目录复用句柄`() {
        assertFalse(
            AsrInferenceService.shouldReloadHandle("/models/x-asr", "/models/x-asr")
        )
    }

    @Test
    fun `切换模型目录需重建句柄`() {
        assertTrue(
            AsrInferenceService.shouldReloadHandle("/models/zipformer-zh-int8", "/models/x-asr")
        )
    }

    @Test
    fun `跨引擎切换时双向重建`() {
        val tiny = "/models/tinyasr-zh-int4"
        val mnn = "/models/zipformer-zh-int8"
        assertTrue(AsrInferenceService.shouldReloadHandle(mnn, tiny))
        assertTrue(AsrInferenceService.shouldReloadHandle(tiny, mnn))
        assertFalse(AsrInferenceService.shouldReloadHandle(tiny, tiny))
    }
}
