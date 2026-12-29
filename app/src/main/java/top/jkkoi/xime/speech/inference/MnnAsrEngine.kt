package top.jkkoi.xime.speech.inference

import com.kingzcheung.xime.speech.AsrNative
import com.kingzcheung.xime.speech.models.AsrLayout
import java.io.File

internal class MnnAsrEngine(files: Map<String, File>, layout: AsrLayout.Mnn) : LocalAsrEngine {
    private var handle = AsrNative.nativeCreate(
        files.getValue(layout.encoder).absolutePath,
        files.getValue(layout.decoder).absolutePath,
        files.getValue(layout.joiner).absolutePath,
        files.getValue(layout.tokens).absolutePath,
    ).also { check(it != 0L) { "MNN ASR load failed" } }

    override fun start() = AsrNative.nativeReset(handle)

    override fun push(pcm: ByteArray): String? {
        AsrNative.nativeAcceptPcm(handle, pcm)
        return AsrNative.nativeGetPartial(handle).takeIf { it.isNotEmpty() }
    }

    override fun finish(): String = AsrNative.nativeFinalize(handle)
    override fun cancel() = AsrNative.nativeReset(handle)

    override fun close() {
        if (handle != 0L) AsrNative.nativeRelease(handle)
        handle = 0L
    }
}
