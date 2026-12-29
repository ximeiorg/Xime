package com.kingzcheung.xime.speech

import android.content.Context

/** 本地引擎由 :asr 按所选模型分派；失败时不把录音交给在线插件。 */
object AsrBackendFactory {
    fun create(context: Context): AsrBackend = AsrSupport.create(context)

    /** 本地引擎显示名（当前生效模型名；未下载任何模型时为 null）。 */
    fun getLocalName(context: Context): String? = AsrSupport.getLocalName(context)

    /** 预热本地模型并保持常驻（打开"本地识别"开关时调用）。 */
    fun warmup(context: Context) = AsrSupport.warmup(context)

    fun disableKeepAlive() = AsrSupport.disableKeepAlive()

    /** 卸载常驻模型（关闭"本地识别"开关时调用）。 */
    fun releaseModel() = AsrSupport.releaseModel()
}
