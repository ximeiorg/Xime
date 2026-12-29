package com.kingzcheung.xime.speech

import com.kingzcheung.xime.R

import com.kingzcheung.xime.i18n.tr

import android.Manifest
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.util.Log

import androidx.annotation.RequiresPermission
import com.kingzcheung.xime.plugin.ActivePluginSelection
import com.kingzcheung.xime.plugin.ExtensionManager
import com.kingzcheung.xime.settings.SettingsPreferences
import com.kingzcheung.xime.util.FileLogger

class SpeechRecognitionManager(private val context: Context) {

    companion object {
        private const val TAG = "SpeechRecognitionManager"
        private const val SAMPLE_RATE = 16000
        private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
        private const val BUFFER_SIZE_SECONDS = 0.1f
        private const val SPEECH_THRESHOLD = 25

        /** 停止时等待录音线程退出的超时：覆盖 backend.stop() 同步等待最终结果的耗时。 */
        private const val JOIN_TIMEOUT_MS = 5000L

        /**
         * 停止后延迟释放后端的窗口：在线插件 stop() 只发送结束信号，最终结果由
         * 服务端处理完尾点后经 WebSocket 异步回调（1~2s），需比
         * VoiceRecognitionHandler.FINISH_TIMEOUT_MS 更长，保证回调通道存活。
         */
        private const val BACKEND_RELEASE_DELAY_MS = 3500L
    }

    @Volatile private var backend: AsrBackend? = null
    @Volatile private var released = false
    private var recordingThread: RecordingThread? = null
    private var endingLocal: RecordingThread? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    // 会话序号：用于区分连续语音会话，防止旧会话的回收线程误释放新会话的后端
    @Volatile private var sessionId = 0
    // 待执行的延迟释放所对应的会话序号（-1 表示无待释放）
    @Volatile
    private var pendingReleaseSession = -1
    private val pendingBackendRelease = Runnable {
        val session = pendingReleaseSession
        pendingReleaseSession = -1
        // 主线程只取引用；release() 含跨进程 IPC/断连，放后台线程执行
        val b = synchronized(preloadLock) {
            if (session != -1 && sessionId == session) {
                val tmp = backend
                backend = null
                tmp
            } else null
        }
        if (b != null) {
            Thread { b.release() }.start()
        }
    }
    // 后台加载 ASR 模型的进行中标记与取消标记
    @Volatile
    private var loadingInProgress = false
    @Volatile
    private var loadingCancelled = false

    private var resultCallback: ((String) -> Unit)? = null
    private var partialResultCallback: ((String) -> Unit)? = null
    private var stateCallback: ((RecognitionState) -> Unit)? = null
    @Volatile
    private var currentState: RecognitionState = RecognitionState.IDLE
    private var errorCallback: ((String, Boolean) -> Unit)? = null
    private var amplitudeCallback: ((Float) -> Unit)? = null
    private var spectrumCallback: ((FloatArray) -> Unit)? = null

    // 预启动的 AudioRecord：手指按下 150ms 后启动，语音激活时直接交给录音线程
    private var preStartedRecord: AudioRecord? = null
    private val preStartTimeoutRunnable = Runnable { cancelPreStart() }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun startRecognition() {
        if (released) return
        if (recordingThread != null) {
            FileLogger.w(TAG, "Recognition already running, ignoring start request")
            return
        }

        // 新请求立即作废旧会话的回调，不等后台绑定完成。
        sessionId++
        val useLocal = SettingsPreferences.isSttUseLocal(context)
        val cached = backend
        if (cached != null && (cached is OfflineAsrBackend) != useLocal) {
            backend = null
            Thread { cached.release() }.start()
        }
        mainHandler.removeCallbacks(pendingBackendRelease)
        pendingReleaseSession = -1
        FileLogger.i(TAG, "Starting speech recognition")
        setState(RecognitionState.PROCESSING)

        if (loadingInProgress) {
            loadingCancelled = false
            return
        }
        if (backend != null) {
            startRecording()
            return
        }
        loadingInProgress = true
        loadingCancelled = false
        Thread {
            val ok = try {
                preload()
            } catch (e: Exception) {
                FileLogger.e(TAG, "ASR initialization failed", e)
                false
            }
            mainHandler.post {
                loadingInProgress = false
                if (released) return@post
                when {
                    loadingCancelled -> {
                        if (backend !is OfflineAsrBackend) scheduleBackendRelease(sessionId)
                        setState(RecognitionState.IDLE)
                    }
                    !ok || backend == null -> {
                        errorCallback?.invoke(tr(R.string.s_wufachushihuayuyinyinqing_qing_18041), true)
                        setState(RecognitionState.ERROR)
                    }
                    (backend is OfflineAsrBackend) != SettingsPreferences.isSttUseLocal(context) -> startRecognition()
                    recordingThread == null -> startRecording()
                }
            }
        }.start()
    }

    private fun startRecording() {
        val currentBackend = synchronized(preloadLock) { backend } ?: return

        // 新会话复用后端：取消上一次会话遗留的延迟释放
        mainHandler.removeCallbacks(pendingBackendRelease)
        pendingReleaseSession = -1

        // 预启动的 AudioRecord 已运行 ~250ms，直接交给录音线程
        var preStarted: AudioRecord? = null
        synchronized(this) {
            preStarted = preStartedRecord
            preStartedRecord = null
        }
        mainHandler.removeCallbacks(preStartTimeoutRunnable)

        // 本地会话持有独立回调；复用的是连接和模型，而不是旧会话。
        val previous = if (currentBackend is OfflineAsrBackend) endingLocal else null
        recordingThread = RecordingThread(currentBackend, preStarted, sessionId, previous)
        if (currentBackend is OfflineAsrBackend) backend = null
        recordingThread!!.start()
    }

    /**
     * 延迟释放后端：给在线插件的异步最终结果留出送达窗口。窗口内新会话开始
     * （startRecording）会取消释放并复用后端；释放前校验会话序号，避免误释放
     * 新会话正在使用的后端。
     * "引擎常驻"开启时不安排释放——后端跨会话保留，闲置后再用免重建
     * （重新加载模型/重建 Lua 后端与连接正是"闲置后首次使用慢"的根源）；
     * 关闭设置后自然回退为延迟释放，无需主动清理。
     */
    private fun scheduleBackendRelease(session: Int) {
        if (SettingsPreferences.isSttKeepEngineAlive(context)) return
        pendingReleaseSession = session
        mainHandler.removeCallbacks(pendingBackendRelease)
        mainHandler.postDelayed(pendingBackendRelease, BACKEND_RELEASE_DELAY_MS)
    }

    fun stopRecognition() = endRecognition(cancel = false)

    fun cancelRecognition() = endRecognition(cancel = true)

    private fun endRecognition(cancel: Boolean) {
        val thread = recordingThread
        if (thread == null) {
            if (cancel) endingLocal?.cancelled = true
            if (loadingInProgress) loadingCancelled = true
            return
        }
        recordingThread = null
        if (thread.local) endingLocal = thread
        thread.cancelled = cancel
        thread.stopRequested = true
        val session = sessionId
        // 不 interrupt 正在等待 final 的线程；先令 AudioRecord.read 返回。
        thread.forceStopAudio()
        Thread {
            try {
                thread.join(JOIN_TIMEOUT_MS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            if (thread.isAlive) thread.interrupt()
            mainHandler.post {
                if (endingLocal === thread && !thread.isAlive) endingLocal = null
                if (!released && sessionId == session && !loadingInProgress) {
                    if (!thread.local) scheduleBackendRelease(session)
                    setState(RecognitionState.IDLE)
                }
            }
        }.start()
    }

    fun getState(): RecognitionState = currentState

    private fun setState(state: RecognitionState) {
        currentState = state
        stateCallback?.invoke(state)
    }

    fun setCallbacks(
        onResult: (String) -> Unit,
        onPartialResult: ((String) -> Unit)? = null,
        onStateChange: (RecognitionState) -> Unit,
        onError: (message: String, userVisible: Boolean) -> Unit,
        onAmplitude: ((Float) -> Unit)? = null,
        onSpectrum: ((FloatArray) -> Unit)? = null
    ) {
        resultCallback = onResult
        partialResultCallback = onPartialResult
        stateCallback = onStateChange
        errorCallback = onError
        amplitudeCallback = onAmplitude
        spectrumCallback = onSpectrum
    }

    fun startPreStart() {
        cancelPreStart()
        val record = createAudioRecord() ?: return
        record.startRecording()
        synchronized(this) {
            preStartedRecord = record
        }
        mainHandler.removeCallbacks(preStartTimeoutRunnable)
        mainHandler.postDelayed(preStartTimeoutRunnable, 2000)
    }

    fun cancelPreStart() {
        mainHandler.removeCallbacks(preStartTimeoutRunnable)
        synchronized(this) {
            val record = preStartedRecord
            preStartedRecord = null
            if (record != null) {
                try { record.stop() } catch (_: Exception) { }
                record.release()
            }
        }
    }

    fun release() {
        Log.d(TAG, "Releasing speech recognition")
        released = true
        cancelPreStart()
        mainHandler.removeCallbacks(pendingBackendRelease)
        pendingReleaseSession = -1
        cancelRecognition()
        val b = synchronized(preloadLock) {
            val tmp = backend
            backend = null
            tmp
        }
        if (b != null) {
            // release() 含跨进程 IPC，放到后台线程执行，避免阻塞主线程（onDestroy 等场景）
            Thread {
                b.release()
            }.start()
        }
    }

    private val preloadLock = Any()

    private val loadMutex = Any()

    fun preload(): Boolean = synchronized(loadMutex) {
        if (released) return false
        if (synchronized(preloadLock) { backend != null }) return true
        val newBackend = createBackend() ?: return false
        if (newBackend !is OfflineAsrBackend) {
            newBackend.setCallbacks(
                onResult = { text -> handleResult(text) },
                onPartialResult = { text -> handlePartialResult(text) },
                onStateChange = { state -> setState(state) },
                onError = { error -> handleError(error) }
            )
        }
        var retained = false
        try {
            if (!newBackend.initialize()) return false
            synchronized(preloadLock) {
                if (!released) {
                    backend = newBackend
                    retained = true
                }
            }
            retained
        } finally {
            if (!retained) newBackend.release()
        }
    }

    private fun createBackend(): AsrBackend? {
        // 用户开启"本地识别"时才使用离线后端，否则走在线插件
        val useLocal = SettingsPreferences.isSttUseLocal(context)
        return if (useLocal) {
            AsrBackendFactory.create(context)
        } else {
            createOnlineAsrBackend()
        }
    }

    private fun createOnlineAsrBackend(): AsrBackend? {
        val enabledPlugins = ExtensionManager.getEnabledAsrPlugins(context)
        if (enabledPlugins.isEmpty()) return null

        val selectedId = SettingsPreferences.getSttOnlinePluginId(context)
        // 与插件管理页共用同一判定规则（ActivePluginSelection）：偏好不可用时回退首个已启用插件，
        // 并回填偏好，避免"识别在跑、插件页显示未使用"
        val resolvedId = ActivePluginSelection.resolve(selectedId, enabledPlugins.map { it.first })
        if (resolvedId != selectedId) SettingsPreferences.setSttOnlinePluginId(context, resolvedId)
        val selected = enabledPlugins.firstOrNull { it.first == resolvedId }
            ?: enabledPlugins.firstOrNull()
        val (_, plugin) = selected ?: return null

        val backend = plugin.createBackend(context.applicationContext)
        val pluginName = ExtensionManager.getAllInstalledPlugins()
            .firstOrNull { it.id == selected?.first }?.name ?: selected?.first ?: tr(R.string.s_yuyinshibie)
        return PluginAsrBackendAdapter(pluginName, backend)
    }

    private fun createAudioRecord(bufferSecs: Float = 2.0f): AudioRecord? {
        val bufferSize = (SAMPLE_RATE * bufferSecs).toInt()
        return try {
            val record = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT,
                bufferSize * 2
            )
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                record.release()
                null
            } else {
                record
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create AudioRecord", e)
            null
        }
    }

    private inner class RecordingThread(
        private val currentBackend: AsrBackend,
        private val preStarted: AudioRecord?,
        private val session: Int,
        private var previous: RecordingThread?,
    ) : Thread("AsrRecording") {

        val local = currentBackend is OfflineAsrBackend
        @Volatile var cancelled = false
        private val spectrumAnalyzer = SpectrumAnalyzer()

        private fun deliver(block: () -> Unit) {
            mainHandler.post {
                if (!released && session == sessionId && !cancelled) block()
            }
        }

        /**
         * 停止请求标志：不能只依赖线程中断标志停止循环。
         *
         * processAudioChunk 会经 JsScriptRuntime.runGuarded 的 FutureTask.get 执行，
         * FutureTask.awaitDone 内部用 Thread.interrupted() 检查中断状态并**清除中断标志**，
         * 随后 JsScriptRuntime.call 吞掉 InterruptedException 正常返回 NIL——
         * 于是中断标志被消费后 while (!interrupted()) 永远为真，录音线程无法停止，
         * stopRecognition 的 join() 永不返回，后端（WebSocket）与麦克风一直后台占用。
         */
        @Volatile
        var stopRequested = false

        @Volatile
        private var audioRecord: AudioRecord? = null

        override fun run() {
            val audioRecord = preStarted ?: (createAudioRecord() ?: run {
                deliver {
                    errorCallback?.invoke(tr(R.string.s_wufaqidongluyin), false)
                    setState(RecognitionState.ERROR)
                }
                return
            })
            this.audioRecord = audioRecord

            if (local) {
                currentBackend.setCallbacks(
                    onResult = { text -> deliver { resultCallback?.invoke(text) } },
                    onPartialResult = { text ->
                        deliver { if (!stopRequested) partialResultCallback?.invoke(text) }
                    },
                    onStateChange = { state -> deliver { setState(state) } },
                    onError = { error -> deliver { errorCallback?.invoke(error, true) } },
                )
            }
            try {
                previous?.join(JOIN_TIMEOUT_MS)
                previous = null
                if (cancelled || (local && stopRequested)) {
                    forceStopAudio()
                    return
                }
                if (!currentBackend.start()) {
                    forceStopAudio()
                    val message = if (local && !currentBackend.isAvailable()) {
                        tr(R.string.s_lixianyuyinmoxingweixiazai_qin_5346e)
                    } else tr(R.string.s_qidongyinqingshibai)
                    deliver {
                        errorCallback?.invoke(message, local)
                        setState(RecognitionState.ERROR)
                    }
                    return
                }
                if (stopRequested) {
                    if (cancelled && local) currentBackend.cancel() else currentBackend.stop()
                    forceStopAudio()
                    return
                }
                if (audioRecord.recordingState != AudioRecord.RECORDSTATE_RECORDING) audioRecord.startRecording()
                deliver { setState(RecognitionState.LISTENING) }
            } catch (e: Exception) {
                forceStopAudio()
                if (local) currentBackend.cancel()
                if (!stopRequested) deliver { errorCallback?.invoke(tr(R.string.s_wufaqidongluyin), true) }
                return
            }

            val buffer = ShortArray((SAMPLE_RATE * BUFFER_SIZE_SECONDS).toInt())
            val byteBuffer = ByteArray(buffer.size * 2)
            var speechDetected = false
            // 语音前缓冲：保存检测到语音前的若干块，检测到后一起送入 ASR，
            // 避免"你/觉"等弱开头的语音块因音量低于阈值被当作静音丢弃
            val preSpeechBuffer = ArrayDeque<ByteArray>()
            val maxPreSpeechChunks = 4  // 0.4s 语音前缓冲

            try {
                while (!interrupted() && !stopRequested) {
                    val nread = audioRecord.read(buffer, 0, buffer.size)
                    if (nread > 0) {
                        var peak = 0
                        for (i in 0 until nread) {
                            val s = buffer[i].toInt()
                            byteBuffer[i * 2] = (s and 0xFF).toByte()
                            byteBuffer[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
                            val abs = if (s < 0) -s else s
                            if (abs > peak) peak = abs
                        }
                        // 归一化振幅（0~1）与频段频谱，驱动频谱可视化
                        val normalized = (peak / 32768f).coerceIn(0f, 1f)
                        val spectrum = spectrumAnalyzer.analyze(buffer, nread)
                        deliver {
                            amplitudeCallback?.invoke(normalized)
                            spectrumCallback?.invoke(spectrum)
                        }
                        val chunk = byteBuffer.copyOf(nread * 2)
                        if (!speechDetected) {
                            preSpeechBuffer.addLast(chunk)
                            // 缓冲满仍未检测到语音：放弃 VAD，直接开始识别，
                            // 保证整段弱音内容也能送入 ASR（开头静音已被缓冲丢弃）
                            if (preSpeechBuffer.size >= maxPreSpeechChunks) {
                                speechDetected = true
                                while (preSpeechBuffer.isNotEmpty()) {
                                    currentBackend.processAudioChunk(preSpeechBuffer.removeFirst())
                                }
                            } else if (isSpeech(chunk)) {
                                speechDetected = true
                                // 把语音前缓冲的块按顺序送入 ASR，保证开头不丢失
                                while (preSpeechBuffer.isNotEmpty()) {
                                    currentBackend.processAudioChunk(preSpeechBuffer.removeFirst())
                                }
                            }
                        } else {
                            currentBackend.processAudioChunk(chunk)
                        }
                    } else if (nread < 0) {
                        check(!local || stopRequested) { "AudioRecord.read failed: $nread" }
                        break
                    }
                }
            } catch (e: Exception) {
                if (local && !stopRequested) {
                    FileLogger.e(TAG, "Local ASR interrupted", e)
                    currentBackend.cancel()
                    deliver { errorCallback?.invoke(tr(R.string.s_shibiechucuo), true) }
                    return
                }
            } finally {
                // forceStopAudio 可能已从外部 stop/release，这里需容错（重复释放不抛异常中断后续流程）
                try { audioRecord.stop() } catch (_: Exception) { }
                try { audioRecord.release() } catch (_: Exception) { }
            }

            if (local && cancelled) currentBackend.cancel() else currentBackend.stop()
            Log.d(TAG, "Recognition thread ended")
        }

        /** 从外部强制停止录音：录音线程阻塞在 read() 等不可中断调用时，释放 AudioRecord 使其立即返回错误并退出。 */
        fun forceStopAudio() {
            audioRecord?.let { record ->
                try { record.stop() } catch (_: Exception) { }
                try { record.release() } catch (_: Exception) { }
            }
        }

        private fun isSpeech(chunk: ByteArray): Boolean {
            var peak = 0
            for (i in 0 until chunk.size / 2) {
                val low = chunk[i * 2].toInt() and 0xFF
                val high = chunk[i * 2 + 1].toInt()
                val sample = ((high shl 8) or low).toShort().toInt()
                val abs = kotlin.math.abs(sample)
                if (abs > peak) peak = abs
            }
            return peak > SPEECH_THRESHOLD
        }
    }

    private fun handleResult(text: String) {
        mainHandler.post {
            resultCallback?.invoke(text)
        }
    }

    private fun handlePartialResult(text: String) {
        mainHandler.post {
            if (text.isNotEmpty()) {
                partialResultCallback?.invoke(text)
            }
        }
    }

    private fun handleError(error: String) {
        Log.e(TAG, "Recognition error: $error")
        mainHandler.post {
            errorCallback?.invoke(error, true)
        }
    }
}
