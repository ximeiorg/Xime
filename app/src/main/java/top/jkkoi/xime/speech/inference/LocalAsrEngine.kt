package top.jkkoi.xime.speech.inference

/** 所有调用由 :asr 串行执行。模型可复用，每次 start 都是一个新会话。 */
internal interface LocalAsrEngine : AutoCloseable {
    fun start()
    fun push(pcm: ByteArray): String?
    fun finish(): String
    fun cancel()
}
