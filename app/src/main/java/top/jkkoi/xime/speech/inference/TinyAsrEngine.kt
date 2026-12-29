package top.jkkoi.xime.speech.inference

import com.kingzcheung.xime.speech.models.AsrLayout
import top.jkkoi.xime.speech.TinyAsrNative
import top.jkkoi.xime.speech.TinyAsrResultAccumulator
import java.io.File

internal class TinyAsrEngine(dir: File, private val layout: AsrLayout.TinyAsr) : LocalAsrEngine {
    private var model = TinyAsrNative.load(
        File(dir, layout.recognizer).absolutePath,
        File(dir, layout.vad).absolutePath,
    ).also { check(it != 0L) }
    private var session = 0L
    private var result = TinyAsrResultAccumulator()

    override fun start() {
        check(model != 0L && session == 0L)
        result = TinyAsrResultAccumulator()
        session = TinyAsrNative.start(model, layout.languageCode).also { check(it != 0L) }
    }

    override fun push(pcm: ByteArray): String? {
        check(session != 0L)
        return result.partial(TinyAsrNative.push(session, pcm).decodeToString())
    }

    override fun finish(): String {
        if (session == 0L) return ""
        return try {
            result.finish(TinyAsrNative.finish(session).decodeToString())
        } finally {
            cancel()
        }
    }

    override fun cancel() {
        if (session != 0L) TinyAsrNative.freeSession(session)
        session = 0L
        result = TinyAsrResultAccumulator()
    }

    override fun close() {
        cancel()
        if (model != 0L) TinyAsrNative.release(model)
        model = 0L
    }
}
