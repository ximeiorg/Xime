package com.kingzcheung.xime.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import com.kingzcheung.xime.speech.OfflineAsrBackend
import com.kingzcheung.xime.util.FileLogger
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** 只在后台线程发起绑定和同步 IPC；系统连接回调由主线程投递。 */
internal class AsrInferenceClient(private val context: Context) {
    @Volatile private var service: IInferenceAsrService? = null
    @Volatile private var connection: ServiceConnection? = null
    @Volatile private var callback: IInferenceAsrCallback? = null

    // 活动会话不能跟随系统自动重连到一个尚未加载模型的新进程。
    private var sessionService: IInferenceAsrService? = null

    fun ensureBound(): Boolean {
        if (service != null) return true
        unbind()
        val ready = CountDownLatch(1)
        val binding = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                if (connection === this) service = IInferenceAsrService.Stub.asInterface(binder)
                ready.countDown()
            }

            override fun onServiceDisconnected(name: ComponentName) {
                if (connection === this) {
                    service = null
                    callback = null
                }
                ready.countDown()
            }

            override fun onBindingDied(name: ComponentName) = onServiceDisconnected(name)
            override fun onNullBinding(name: ComponentName) = onServiceDisconnected(name)
        }
        connection = binding
        val intent = Intent(context, AsrInferenceService::class.java)
        var ok = false
        try {
            ok = context.bindService(intent, binding, Context.BIND_AUTO_CREATE) &&
                ready.await(5, TimeUnit.SECONDS) && service != null
            return ok
        } finally {
            if (!ok) unbind()
        }
    }

    private fun unbind() {
        sessionService = null
        val old = connection
        connection = null
        callback = null
        service = null
        if (old != null) {
            try {
                context.unbindService(old)
            } catch (_: IllegalArgumentException) {
                // 绑定尚未完成或已经失效。
            }
        }
    }

    private fun activeSession(): IInferenceAsrService {
        val target = checkNotNull(sessionService) { "ASR session not started" }
        check(target === service) { "ASR service disconnected" }
        return target
    }

    fun startAsr(modelDir: String, keepAlive: Boolean, backend: OfflineAsrBackend?): Boolean {
        if (!ensureBound()) return false
        val target = checkNotNull(service)
        target.setKeepModelAlive(keepAlive)
        // 每次会话使用独立 Binder，迟到的 oneway 消息不能进入下一次会话。
        val cb = object : IInferenceAsrCallback.Stub() {
            override fun onPartialResult(text: String) {
                if (callback === this) backend?.partial(text)
            }
            override fun onFinalResult(text: String) {
                if (callback === this) backend?.finalResult(text)
            }
            override fun onError(message: String) {
                if (callback === this) backend?.error(message)
            }
        }
        if (!target.startAsr(modelDir, cb)) return false
        sessionService = target
        callback = cb
        return true
    }

    fun pushAsrAudio(audioData: ByteArray) = activeSession().pushAsrAudio(audioData)

    private fun endSession(): IInferenceAsrService = try {
        activeSession()
    } finally {
        callback = null
        sessionService = null
    }

    fun stopAsr(): String = endSession().stopAsr()

    fun cancelAsr() = endSession().cancelAsr()

    fun setKeepAlive(enabled: Boolean) {
        service?.setKeepModelAlive(enabled)
    }

    fun releaseAsr() {
        try {
            service?.releaseAsr()
        } catch (e: Exception) {
            FileLogger.w("AsrInferenceClient", "release: ${e.message}")
        } finally {
            unbind()
        }
    }
}
