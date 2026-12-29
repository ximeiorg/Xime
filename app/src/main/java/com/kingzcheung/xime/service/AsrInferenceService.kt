package com.kingzcheung.xime.service

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.Log
import com.kingzcheung.xime.model.ModelStorage
import com.kingzcheung.xime.speech.AsrModelManager
import com.kingzcheung.xime.speech.models.AsrLayout
import com.kingzcheung.xime.speech.models.AsrModelRegistry
import top.jkkoi.xime.model.TinyAsrModelInstaller
import top.jkkoi.xime.speech.inference.LocalAsrEngine
import top.jkkoi.xime.speech.inference.MnnAsrEngine
import top.jkkoi.xime.speech.inference.TinyAsrEngine
import java.io.File

/** :asr 中只驻留一个模型。Binder 线程串行操作模型，回调不持锁。 */
class AsrInferenceService : Service() {
    companion object {
        private const val TAG = "AsrInferenceService"
        private const val IDLE_RELEASE_DELAY_MS = 60_000L

        internal fun shouldReloadHandle(loadedDir: String?, requestedDir: String): Boolean =
            loadedDir != requestedDir
    }

    private val lock = Any()
    private var engine: LocalAsrEngine? = null
    private var loadedDir: String? = null
    private var callback: IInferenceAsrCallback? = null
    private var keepModelAlive = false
    private val idleThread = HandlerThread("AsrIdleRelease").apply { start() }
    private val idleHandler = Handler(idleThread.looper)
    private var idleRelease: Runnable? = null

    private fun cancelIdleRelease() {
        idleRelease?.let { idleHandler.removeCallbacks(it) }
        idleRelease = null
    }

    private fun scheduleIdleRelease() {
        cancelIdleRelease()
        if (keepModelAlive || engine == null || callback != null) return
        val task = object : Runnable {
            override fun run() {
                synchronized(lock) {
                    if (idleRelease === this && callback == null && !keepModelAlive) unload()
                }
            }
        }
        idleRelease = task
        idleHandler.postDelayed(task, IDLE_RELEASE_DELAY_MS)
    }

    private fun unload() {
        cancelIdleRelease()
        callback = null
        loadedDir = null
        val old = engine
        engine = null
        old?.close()
    }

    private fun load(dir: File): LocalAsrEngine {
        require(dir == ModelStorage.getModelDir(this, dir.name) && dir.isDirectory)
        return when (val layout = AsrModelRegistry.profileOrDefault(dir.name).layout) {
            is AsrLayout.TinyAsr -> {
                TinyAsrModelInstaller.verifyForLoad(dir)
                TinyAsrEngine(dir, layout)
            }
            is AsrLayout.Mnn -> {
                ModelStorage.removeObsoleteFiles(this, dir.name)
                val manager = AsrModelManager(this)
                val files = layout.requiredFiles.associateWith { name ->
                    checkNotNull(manager.findFile(dir, name)?.takeIf { it.isFile && it.length() > 0 })
                }
                check(files.getValue(layout.metadata).path == files.getValue(layout.encoder).path + ".meta")
                MnnAsrEngine(files, layout)
            }
        }
    }

    private val binder = object : IInferenceAsrService.Stub() {
        override fun startAsr(modelDir: String, cb: IInferenceAsrCallback): Boolean = synchronized(lock) {
            if (callback != null) return@synchronized false
            cancelIdleRelease()
            try {
                if (shouldReloadHandle(loadedDir, modelDir)) {
                    unload()
                    engine = load(File(modelDir))
                    loadedDir = modelDir
                }
                checkNotNull(engine).start()
                callback = cb
                true
            } catch (e: LinkageError) {
                Log.e(TAG, "ASR native library unavailable", e)
                unload()
                false
            } catch (e: Exception) {
                Log.e(TAG, "ASR model or session creation failed", e)
                unload()
                false
            }
        }

        override fun pushAsrAudio(audioData: ByteArray) {
            val cb: IInferenceAsrCallback
            val partial: String
            synchronized(lock) {
                cb = callback ?: return
                try {
                    partial = checkNotNull(engine).push(audioData) ?: return
                } catch (e: Exception) {
                    unload()
                    throw IllegalStateException("ASR inference failed", e)
                }
            }
            cb.onPartialResult(partial)
        }

        override fun stopAsr(): String = synchronized(lock) {
            if (callback == null) return@synchronized ""
            callback = null
            try {
                checkNotNull(engine).finish()
            } catch (e: Exception) {
                unload()
                throw IllegalStateException("ASR finalization failed", e)
            } finally {
                scheduleIdleRelease()
            }
        }

        override fun cancelAsr() = synchronized(lock) {
            if (callback != null) {
                callback = null
                try {
                    engine?.cancel()
                } catch (e: Exception) {
                    unload()
                    throw IllegalStateException("ASR cancellation failed", e)
                }
            }
            scheduleIdleRelease()
        }

        override fun releaseAsr() = synchronized(lock) { unload() }

        override fun setKeepModelAlive(keepAlive: Boolean) = synchronized(lock) {
            keepModelAlive = keepAlive
            scheduleIdleRelease()
        }
    }

    override fun onBind(intent: Intent): IBinder = binder

    override fun onDestroy() {
        synchronized(lock) { unload() }
        idleThread.quitSafely()
        super.onDestroy()
    }
}
