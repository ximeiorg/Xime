package com.kingzcheung.xime.inference

/**
 * MNN 推理后端。取值与 native 侧 `xime_mnn::BackendType` 一致。
 *
 * OpenCL 走运行时 dlopen，设备没有可用驱动时 native 会自动回落 CPU，
 * 实际生效值用各引擎的 `currentBackend()` 查询。
 */
object MnnBackend {
    const val CPU = 0
    const val OPENCL = 1

    fun name(type: Int): String = if (type == OPENCL) "opencl" else "cpu"
}
