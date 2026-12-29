package top.jkkoi.xime.speech

internal object TinyAsrNative {
    init {
        System.loadLibrary("tinyasr_jni")
    }

    external fun load(model: String, vad: String): Long
    external fun start(model: Long, language: String): Long
    external fun push(session: Long, pcm: ByteArray): ByteArray
    external fun finish(session: Long): ByteArray
    external fun freeSession(session: Long)
    external fun release(model: Long)
}
