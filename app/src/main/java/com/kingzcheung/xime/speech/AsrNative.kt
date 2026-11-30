package com.kingzcheung.xime.speech

/**
 * JNI bridge to the self-implemented streaming zipformer2 ASR
 * (libasr_jni.so). Reference algorithm: sherpa-onnx (Apache-2.0);
 * feature extraction: kaldi-native-fbank (Apache-2.0).
 */
object AsrNative {
    init {
        System.loadLibrary("asr_jni")
    }

    external fun nativeCreate(
        encoder: String,
        decoder: String,
        joiner: String,
        tokens: String
    ): Long

    external fun nativeReset(handle: Long)

    external fun nativeAcceptPcm(handle: Long, pcm: ByteArray)

    external fun nativeGetPartial(handle: Long): String

    external fun nativeFinalize(handle: Long): String

    external fun nativeRelease(handle: Long)

    /** 0=CPU 1=OpenCL；必须在 [nativeCreate] 之前设置 */
    external fun nativeSetBackend(type: Int)

    /** 实际生效的后端（GPU 不可用时回落 0） */
    external fun nativeGetBackend(): Int
}
