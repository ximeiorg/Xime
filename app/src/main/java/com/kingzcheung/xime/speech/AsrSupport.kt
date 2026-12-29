package com.kingzcheung.xime.speech

import android.content.Context
import com.kingzcheung.xime.model.ModelStorage
import com.kingzcheung.xime.service.AsrInferenceClient
import com.kingzcheung.xime.settings.SettingsPreferences
import com.kingzcheung.xime.speech.models.AsrLayout
import com.kingzcheung.xime.util.FileLogger

/** 复用一个 :asr 连接，而非持有录音回调的后端。同步操作均在后台线程执行。 */
internal object AsrSupport {
    private var client: AsrInferenceClient? = null
    private var loadedId: String? = null
    private var owner: OfflineAsrBackend? = null
    private var releasePending = false

    fun create(context: Context) = OfflineAsrBackend(context.applicationContext)

    fun getLocalName(context: Context): String? =
        AsrModelManager(context.applicationContext).getSelectedModelInfo()?.name

    private fun connection(context: Context): AsrInferenceClient =
        client ?: AsrInferenceClient(context.applicationContext).also { client = it }

    @Synchronized
    fun bind(context: Context): Boolean = connection(context).ensureBound()

    @Synchronized
    fun start(context: Context, backend: OfflineAsrBackend): AsrLayout? {
        if (owner != null) return null
        val model = AsrModelManager(context).getSelectedModelInfo() ?: return null
        val dir = ModelStorage.getModelDir(context, model.id)
        val ok = try {
            connection(context).startAsr(
                dir.absolutePath, SettingsPreferences.isSttKeepEngineAlive(context), backend,
            )
        } catch (e: Exception) {
            releaseModel()
            throw e
        }
        if (!ok) {
            releaseModel()
            return null
        }
        loadedId = dir.name
        owner = backend
        return model.layout
    }

    @Synchronized
    fun push(backend: OfflineAsrBackend, pcm: ByteArray) {
        if (owner === backend) checkNotNull(client).pushAsrAudio(pcm)
    }

    @Synchronized
    fun end(backend: OfflineAsrBackend, cancel: Boolean): String {
        if (owner !== backend) return ""
        owner = null
        return try {
            val current = checkNotNull(client)
            if (cancel) {
                current.cancelAsr()
                ""
            } else current.stopAsr()
        } catch (e: Exception) {
            releaseModel()
            throw e
        } finally {
            if (releasePending) releaseModel()
        }
    }

    private fun prepare(context: Context, id: String): Boolean {
        val dir = ModelStorage.getModelDir(context, id)
        val current = connection(context)
        if (!current.startAsr(dir.absolutePath, SettingsPreferences.isSttKeepEngineAlive(context), null)) {
            releaseModel()
            return false
        }
        current.cancelAsr() // 预热不产生 final，也不需要二次解码。
        loadedId = id
        return true
    }

    @Synchronized
    fun warmup(context: Context) {
        if (!SettingsPreferences.isSttUseLocal(context)) return
        try {
            if (owner != null) {
                client?.setKeepAlive(SettingsPreferences.isSttKeepEngineAlive(context))
                return
            }
            val id = AsrModelManager(context).getSelectedModelInfo()?.id ?: return
            if (!prepare(context, id)) FileLogger.w("AsrSupport", "Cannot warm up $id")
        } catch (e: Exception) {
            FileLogger.e("AsrSupport", "warmup failed", e)
            releaseModel()
        }
    }

    @Synchronized
    fun disableKeepAlive() {
        try {
            client?.setKeepAlive(false)
        } catch (e: Exception) {
            FileLogger.w("AsrSupport", "keepAlive: ${e.message}")
            releaseModel()
        }
    }

    /** 试加载成功后才写选择；失败时旧偏好不变。 */
    @Synchronized
    fun select(context: Context, id: String): Boolean {
        val manager = AsrModelManager(context)
        if (owner != null || !manager.isModelInstalled(id)) return false
        return try {
            if (!prepare(context, id)) return false
            manager.setModel(id)
            true
        } catch (e: Exception) {
            FileLogger.e("AsrSupport", "select failed", e)
            releaseModel()
            false
        }
    }

    @Synchronized
    fun changeModelFiles(id: String, change: () -> Boolean): Boolean {
        if (loadedId == id) {
            if (owner != null) return false
            releaseModel()
        }
        return change()
    }

    @Synchronized
    fun releaseModel() {
        releasePending = owner != null
        if (releasePending) return
        client?.releaseAsr()
        client = null
        loadedId = null
    }
}
