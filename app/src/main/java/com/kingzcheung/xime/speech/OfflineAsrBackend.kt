package com.kingzcheung.xime.speech

import android.content.Context
import com.kingzcheung.xime.R
import com.kingzcheung.xime.i18n.tr
import com.kingzcheung.xime.speech.models.AsrLayout
import com.kingzcheung.xime.util.FileLogger

/** 每个包装器只管理自己的会话，常驻模型及连接由 AsrSupport 管理。 */
class OfflineAsrBackend(private val context: Context) : AsrBackend {
    override val name: String
        get() = AsrSupport.getLocalName(context)?.let { tr(R.string.s_lixian, it) }
            ?: tr(R.string.s_bendilixianshibie)

    private var layout: AsrLayout? = null
    private var resultCallback: ((String) -> Unit)? = null
    private var partialResultCallback: ((String) -> Unit)? = null
    private var stateCallback: ((RecognitionState) -> Unit)? = null
    private var errorCallback: ((String) -> Unit)? = null

    override fun setCallbacks(
        onResult: (String) -> Unit,
        onPartialResult: ((String) -> Unit)?,
        onStateChange: (RecognitionState) -> Unit,
        onError: (String) -> Unit,
    ) {
        resultCallback = onResult
        partialResultCallback = onPartialResult
        stateCallback = onStateChange
        errorCallback = onError
    }

    internal fun partial(text: String) { partialResultCallback?.invoke(text) }
    internal fun finalResult(text: String) { resultCallback?.invoke(text) }
    internal fun error(message: String) { errorCallback?.invoke(message) }

    override fun initialize(): Boolean = try {
        AsrSupport.bind(context)
    } catch (e: Exception) {
        FileLogger.e("OfflineAsrBackend", "bind failed", e)
        false
    }

    override fun start(): Boolean = try {
        layout = AsrSupport.start(context, this)
        layout != null
    } catch (e: Exception) {
        FileLogger.e("OfflineAsrBackend", "start failed", e)
        false
    }

    override fun processAudioChunk(buffer: ByteArray) = AsrSupport.push(this, buffer)

    override fun stop() {
        val active = layout ?: return
        layout = null
        try {
            val text = AsrSupport.end(this, cancel = false)
            if (text.isNotEmpty() || active is AsrLayout.TinyAsr) finalResult(text)
            stateCallback?.invoke(RecognitionState.IDLE)
        } catch (e: Exception) {
            FileLogger.e("OfflineAsrBackend", "stop failed", e)
            error(tr(R.string.s_shibiechucuo))
        }
    }

    override fun cancel() {
        layout = null
        try {
            AsrSupport.end(this, cancel = true)
        } catch (e: Exception) {
            FileLogger.w("OfflineAsrBackend", "cancel: ${e.message}")
        }
    }

    override fun release() = cancel()
    override fun isAvailable(): Boolean = AsrModelManager(context).isModelReady()
}
