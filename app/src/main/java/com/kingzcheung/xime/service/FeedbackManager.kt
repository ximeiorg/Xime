package com.kingzcheung.xime.service

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.View
import com.kingzcheung.xime.R
import com.kingzcheung.xime.settings.KeySoundConfig
import com.kingzcheung.xime.settings.KeysConfigHelper
import com.kingzcheung.xime.settings.SettingsPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap

enum class HapticMode(val value: String) {
    FollowingSystem("following_system"),
    Enabled("enabled"),
    Disabled("disabled");

    companion object {
        fun fromValue(value: String): HapticMode =
            entries.find { it.value == value } ?: FollowingSystem
    }
}

class FeedbackManager(private val context: Context) {

    private companion object {
        const val TAG = "FeedbackManager"
        val BUILTIN_SOUND_RES: Map<String, Int> = mapOf(
            "standard" to R.raw.kb_key_standard,
            "delete" to R.raw.kb_key_delete,
            "space" to R.raw.kb_key_space,
            "enter" to R.raw.kb_key_enter,
        )
    }

    private var soundPool: SoundPool? = null

    /** 内置音效名 → SoundPool id */
    private val soundIds = ConcurrentHashMap<String, Int>()

    /** sound 配置引用 → rime/ 下已解析的规范文件路径（加载失败/无效的不入表） */
    private val customRefPaths = ConcurrentHashMap<String, String>()

    /** 规范文件路径 → SoundPool id（按文件去重） */
    private val loadedCustomIds = ConcurrentHashMap<String, Int>()

    private val failedIds = ConcurrentHashMap.newKeySet<Int>()
    private val readyIds = ConcurrentHashMap.newKeySet<Int>()
    private val badRefs = ConcurrentHashMap.newKeySet<String>()

    /** 文件路径 → 时长是否合规，避免配置重载时对同一文件反复创建 MediaMetadataRetriever。 */
    private val durationCache = ConcurrentHashMap<String, Boolean>()

    @Volatile
    private var loadedCustomRefs: Set<String> = emptySet()
    private val soundReloadLock = Any()

    private val vibrator: Vibrator by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vibratorManager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vibratorManager.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
    }

    private var hasAmplitudeControl = false

    private val feedbackScope = CoroutineScope(Dispatchers.Default)

    private var soundEnabled = true
    private var soundVolume = 50
    private var hapticMode = HapticMode.FollowingSystem
    private var hapticOnKeyUp = false
    private var pressDuration = 0L
    private var longPressDuration = 0L
    private var pressAmplitude = 0
    private var longPressAmplitude = 0

    private var prefsListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    fun initialize() {
        hasAmplitudeControl = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && vibrator.hasAmplitudeControl()
        initSoundPool()
        loadSettings()
        registerPrefsListener()
        reloadSoundConfig()
        feedbackScope.launch {
            KeysConfigHelper.configVersion.collect { reloadSoundConfig() }
        }
    }

    fun release() {
        prefsListener?.let {
            SettingsPreferences.getPrefsPublic(context).unregisterOnSharedPreferenceChangeListener(it)
        }
        prefsListener = null
        soundPool?.release()
        soundPool = null
        soundIds.clear()
        customRefPaths.clear()
        loadedCustomIds.clear()
        failedIds.clear()
        readyIds.clear()
        durationCache.clear()
        synchronized(soundReloadLock) { loadedCustomRefs = emptySet() }
        feedbackScope.cancel()
    }

    private fun initSoundPool() {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        soundPool = SoundPool.Builder()
            .setMaxStreams(8)
            .setAudioAttributes(attrs)
            .build()

        soundPool?.let { pool ->
            pool.setOnLoadCompleteListener { _, sampleId, status ->
                if (status == 0) {
                    readyIds.add(sampleId)
                } else {
                    failedIds.add(sampleId)
                    Log.w(TAG, "Sound load failed: id=$sampleId status=$status")
                }
            }
            for ((name, resId) in BUILTIN_SOUND_RES) {
                val id = pool.load(context, resId, 1)
                if (id != 0) soundIds[name] = id
            }
        }
    }

    /**
     * 按当前配置预加载所有按键引用的自定义音效文件（后台线程）。
     * 引用集合未变化时跳过；按文件路径去重，配置移除的音效会 unload。
     */
    fun reloadSoundConfig() {
        val refs = KeysConfigHelper.getSoundRefs()
        val customRefs = refs.filter {
            !KeySoundConfig.isBuiltin(it) && !KeySoundConfig.isNone(it)
        }.toSet()
        synchronized(soundReloadLock) {
            if (customRefs == loadedCustomRefs) return
            loadedCustomRefs = customRefs
        }
        feedbackScope.launch(Dispatchers.IO) {
            val pool = soundPool ?: return@launch
            val rimeDir = File(context.filesDir, "rime")
            val resolved = KeySoundConfig.resolveFiles(rimeDir, customRefs)
            if (resolved.size < customRefs.size) {
                Log.w(TAG, "Some key sound refs skipped (invalid or over limit): ${customRefs.size - resolved.size}")
            }
            val paths = HashMap<String, String>()
            val checked = HashMap<String, Boolean>()
            for ((ref, file) in resolved) {
                val path = file.absolutePath
                // 多个键/多套布局可能引用同一个文件：按唯一路径只做一次时长探测
                val allowed = checked.getOrPut(path) {
                    durationCache[path] ?: isDurationAllowed(file).also { durationCache[path] = it }
                }
                if (!allowed) {
                    if (badRefs.add(ref)) Log.w(TAG, "Key sound too long: $ref")
                    continue
                }
                paths[ref] = path
            }
            if (soundPool !== pool) return@launch

            customRefPaths.keys.retainAll(paths.keys)
            customRefPaths.putAll(paths)

            val desiredPaths = paths.values.toSet()
            for (path in desiredPaths) {
                if (loadedCustomIds.containsKey(path)) continue
                try {
                    val id = pool.load(path, 1)
                    if (id != 0) {
                        loadedCustomIds[path] = id
                    } else {
                        Log.w(TAG, "SoundPool.load returned 0: $path")
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to load sound: $path", e)
                }
            }
            val iterator = loadedCustomIds.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (entry.key !in desiredPaths) {
                    runCatching { pool.unload(entry.value) }
                    readyIds.remove(entry.value)
                    iterator.remove()
                }
            }
        }
    }

    private fun isDurationAllowed(file: File): Boolean {
        val retriever = android.media.MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val durationMs = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: return true
            durationMs <= KeySoundConfig.MAX_DURATION_MS
        } catch (_: Exception) {
            true
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun loadSettings() {
        soundEnabled = SettingsPreferences.isSoundEnabled(context)
        soundVolume = SettingsPreferences.getSoundVolume(context)
        hapticMode = HapticMode.fromValue(SettingsPreferences.getHapticMode(context))
        hapticOnKeyUp = SettingsPreferences.isHapticOnKeyUp(context)
        pressDuration = SettingsPreferences.getVibrationPressDuration(context).toLong()
        longPressDuration = SettingsPreferences.getVibrationLongPressDuration(context).toLong()
        pressAmplitude = SettingsPreferences.getVibrationPressAmplitude(context)
        longPressAmplitude = SettingsPreferences.getVibrationLongPressAmplitude(context)
    }

    private fun registerPrefsListener() {
        val prefs = SettingsPreferences.getPrefsPublic(context)
        prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                "sound_enabled" -> soundEnabled = SettingsPreferences.isSoundEnabled(context)
                "sound_volume" -> soundVolume = SettingsPreferences.getSoundVolume(context)
                "haptic_mode" -> hapticMode = HapticMode.fromValue(SettingsPreferences.getHapticMode(context))
                "haptic_on_keyup" -> hapticOnKeyUp = SettingsPreferences.isHapticOnKeyUp(context)
                "vibration_press_duration" -> pressDuration = SettingsPreferences.getVibrationPressDuration(context).toLong()
                "vibration_long_press_duration" -> longPressDuration = SettingsPreferences.getVibrationLongPressDuration(context).toLong()
                "vibration_press_amplitude" -> pressAmplitude = SettingsPreferences.getVibrationPressAmplitude(context)
                "vibration_long_press_amplitude" -> longPressAmplitude = SettingsPreferences.getVibrationLongPressAmplitude(context)
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(prefsListener)
    }

    private fun resolveSoundId(ref: String): Int? {
        if (KeySoundConfig.isNone(ref)) return null
        if (KeySoundConfig.isBuiltin(ref)) {
            val id = soundIds[ref] ?: return null
            return id.takeIf { it != 0 && it !in failedIds }
        }
        val path = customRefPaths[ref] ?: return null
        val id = loadedCustomIds[path] ?: return null
        // 自定义音效还在异步解码/解码失败时不直接 play（不会出声），交给调用方回退默认音效
        return id.takeIf { it != 0 && it !in failedIds && it in readyIds }
    }

    /**
     * 播放按键音。
     * @param soundRef 按键配置的 sound；null/无效/加载失败时回退到按 [keyType] 的内置音效。
     */
    fun playKeySound(keyType: String = "standard", soundRef: String? = null) {
        if (!soundEnabled) return
        val pool = soundPool ?: return
        val volume = soundVolume / 100f

        var triedId: Int? = null
        if (soundRef != null) {
            val ref = soundRef.trim()
            if (KeySoundConfig.isNone(ref)) return
            val id = resolveSoundId(ref)
            if (id != null) {
                triedId = id
                // 返回 0 说明未就绪/播放失败，继续尝试回退默认音效
                if (pool.play(id, volume, volume, 1, 0, 1.0f) != 0) return
            }
        }

        val fallback = resolveSoundId(keyType)?.takeIf { it != triedId }
            ?: resolveSoundId("standard")
            ?: return
        pool.play(fallback, volume, volume, 1, 0, 1.0f)
    }

    fun hapticFeedback(view: View, longPress: Boolean = false, keyUp: Boolean = false) {
        when (hapticMode) {
            HapticMode.Enabled -> {}
            HapticMode.Disabled -> return
            HapticMode.FollowingSystem -> {
                val systemEnabled = try {
                    Settings.System.getInt(
                        context.contentResolver,
                        Settings.System.HAPTIC_FEEDBACK_ENABLED,
                        1
                    ) == 1
                } catch (_: Exception) {
                    true
                }
                if (!systemEnabled) return
            }
        }
        if (keyUp && !hapticOnKeyUp) return

        val duration = if (longPress) longPressDuration else pressDuration
        val amplitude = if (longPress) longPressAmplitude else pressAmplitude
        val hfc: Int = if (longPress) {
            HapticFeedbackConstants.LONG_PRESS
        } else if (keyUp && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            HapticFeedbackConstants.KEYBOARD_RELEASE
        } else {
            HapticFeedbackConstants.KEYBOARD_TAP
        }

        if (duration != 0L) {
            if (hasAmplitudeControl && amplitude != 0) {
                vibrator.vibrate(VibrationEffect.createOneShot(duration, amplitude))
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(duration, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(duration)
            }
        } else {
            var flags = HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
            if (hapticMode == HapticMode.Enabled) {
                @Suppress("DEPRECATION")
                flags = flags or HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING
            }
            view.performHapticFeedback(hfc, flags)
        }
    }

    fun performKeyPressEffect(keyType: String = "standard", view: View) {
        playKeySound(keyType)
        hapticFeedback(view)
    }

    fun performKeyPressDownEffect(key: String, view: View, soundRef: String? = null) {
        playKeySound(KeySoundConfig.legacyKeyType(key), soundRef)
        hapticFeedback(view)
    }

    fun performVibration() {
        if (hapticMode == HapticMode.Disabled) return
        if (!vibrator.hasVibrator()) return
        val duration = if (pressDuration != 0L) pressDuration else 20L
        val amplitude = if (hasAmplitudeControl && pressAmplitude != 0) pressAmplitude else VibrationEffect.DEFAULT_AMPLITUDE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(duration, amplitude))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(duration)
        }
    }
}
