package com.kingzcheung.xime.association

import android.content.Context
import com.kingzcheung.xime.inference.MnnBackend
import com.kingzcheung.xime.util.FileLogger
import java.io.File

/**
 * 联想词预测的 MNN 推理入口。
 *
 * 模型文件为 `model.mnn`，由训练侧导出的 fp32 ONNX 经 MNNConvert 转换
 * （--weightQuantBits 8 权重量化）得到。
 */
object MnnPredictionEngine {
    private const val TAG = "MnnPredictionEngine"
    private const val LIB_NAME = "mnn_jni"

    // 输入字符上限：模型 64 token（≈ 90–100 字），native 侧按 token 再截断一次
    private const val MAX_CONTEXT_LENGTH = 96

    // 原生只按分数返回候选，标点/重复前缀需要在客户端过滤；多取一些保证过滤后有足够候选
    private const val RAW_CANDIDATE_MULTIPLIER = 4

    private val SPECIAL_TOKENS = setOf("[PAD]", "[BOS]", "[EOS]", "[UNK]")

    /** fp32：最稳但慢；fp16：ARMv8.2+ 走 fp16，其余设备自动退化到 fp32 */
    const val PRECISION_NORMAL = 0
    const val PRECISION_LOW = 2

    private var nativeLoaded = false

    fun loadNativeLibrary(context: Context): Boolean {
        if (nativeLoaded) return true
        try {
            System.loadLibrary(LIB_NAME)
            nativeLoaded = true
            FileLogger.i(TAG, "Loaded lib$LIB_NAME.so via System.loadLibrary")
            return true
        } catch (e: UnsatisfiedLinkError) {
            FileLogger.d(TAG, "System.loadLibrary failed for $LIB_NAME: ${e.message}")
        }

        val nativeLibDir = context.applicationInfo?.nativeLibraryDir
        if (nativeLibDir != null) {
            val libFile = File(nativeLibDir, "lib$LIB_NAME.so")
            if (libFile.exists()) {
                return try {
                    System.load(libFile.absolutePath)
                    nativeLoaded = true
                    FileLogger.i(TAG, "Loaded ${libFile.absolutePath}")
                    true
                } catch (e: UnsatisfiedLinkError) {
                    FileLogger.e(TAG, "Failed to load from nativeLibraryDir: ${e.message}")
                    false
                }
            }
        }
        return false
    }

    fun initVocab(vocab: Map<String, Int>) {
        nativeInitVocab(vocab.keys.toTypedArray(), vocab.values.toIntArray())
    }

    fun initialize(
        context: Context,
        modelPath: String,
        precision: Int = PRECISION_LOW,
        backend: Int = MnnBackend.CPU
    ): Boolean {
        if (!loadNativeLibrary(context)) {
            FileLogger.e(TAG, "Native library not loaded")
            return false
        }
        return try {
            nativeSetPrecision(precision)
            nativeSetBackend(backend)
            nativeInitialize(modelPath)
        } catch (e: UnsatisfiedLinkError) {
            FileLogger.e(TAG, "nativeInitialize unavailable: ${e.message}")
            nativeLoaded = false
            false
        } catch (e: Exception) {
            FileLogger.e(TAG, "nativeInitialize failed: ${e.message}", e)
            false
        }
    }

    fun predict(inputText: String, topK: Int = 20): List<AssociationCandidate> {
        val limit = topK.coerceAtLeast(1)
        val trimmed = if (inputText.length > MAX_CONTEXT_LENGTH) {
            inputText.takeLast(MAX_CONTEXT_LENGTH)
        } else {
            inputText
        }
        val inputIds = nativeEncode(trimmed) ?: return emptyList()
        if (inputIds.isEmpty()) return emptyList()
        val result = nativePredict(inputIds, limit * RAW_CANDIDATE_MULTIPLIER) ?: return emptyList()

        val candidates = mutableListOf<AssociationCandidate>()
        for (i in result.indices step 2) {
            val word = result[i]
            val score = result[i + 1].toFloatOrNull() ?: continue
            candidates.add(AssociationCandidate(word, score))
        }
        return selectCandidates(candidates, limit)
    }

    /**
     * 联想候选后处理，与训练侧推理约定保持一致：
     * 过滤特殊 token 与纯标点，并按前缀去重（模型同时给出「买」「买个」时只留高分者）。
     * 输入需按分数降序排列。
     */
    internal fun selectCandidates(
        candidates: List<AssociationCandidate>,
        limit: Int,
    ): List<AssociationCandidate> {
        if (limit <= 0) return emptyList()
        val picked = ArrayList<AssociationCandidate>(limit)
        for (candidate in candidates) {
            if (picked.size >= limit) break
            val word = candidate.text
            if (!isUsableCandidate(word)) continue
            if (picked.any { word.startsWith(it.text) || it.text.startsWith(word) }) continue
            picked.add(candidate)
        }
        return picked
    }

    internal fun isUsableCandidate(word: String): Boolean {
        if (word.isEmpty() || word in SPECIAL_TOKENS) return false
        // 纯标点/符号（如「，」「。」）不进入联想候选
        return word.any { it.isLetterOrDigit() }
    }

    /**
     * 编码时是否前置 [BOS]。
     *
     * v1 系模型（small/base）训练时带 [BOS]；v2 起的模型训练语料是连续 token 流，
     * 模型侧明确要求不加，需在加载对应模型时关掉。默认保持旧行为。
     */
    fun setBosPrefix(enabled: Boolean) {
        nativeSetBosPrefix(enabled)
    }

    /**
     * 选择推理精度：0=Normal(fp32，默认) 1=High 2=Low(ARM82 设备走 fp16)。
     * 仅在 [initialize] 之前生效，用于精度/性能对照。
     */
    fun setPrecision(mode: Int) {
        nativeSetPrecision(mode)
    }

    /**
     * 选择后端：0=CPU（默认）1=OpenCL。仅在 [initialize] 之前生效；
     * GPU 不可用时 native 自动回落，实际值见 [currentBackend]。
     */
    fun setBackend(type: Int) {
        nativeSetBackend(type)
    }

    fun currentBackend(): Int = nativeGetBackend()

    fun release() {
        nativeRelease()
    }

    fun isInitialized(): Boolean = nativeIsInitialized()

    fun releaseSharedEnv() {
        if (!nativeLoaded) return
        nativeReleaseSharedEnv()
    }

    private external fun nativeInitVocab(keys: Array<String>, values: IntArray)
    private external fun nativeEncode(text: String): LongArray?
    private external fun nativeInitialize(modelPath: String): Boolean
    private external fun nativePredict(inputIds: LongArray, topK: Int): Array<String>?
    private external fun nativeRelease()
    private external fun nativeSetBosPrefix(enabled: Boolean)
    private external fun nativeSetPrecision(mode: Int)
    private external fun nativeSetBackend(type: Int)
    private external fun nativeGetBackend(): Int
    private external fun nativeIsInitialized(): Boolean
    private external fun nativeReleaseSharedEnv()
}
