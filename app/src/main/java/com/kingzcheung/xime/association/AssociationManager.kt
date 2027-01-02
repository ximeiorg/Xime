package com.kingzcheung.xime.association

import com.kingzcheung.xime.R
import com.kingzcheung.xime.i18n.tr

import android.content.Context
import android.util.Log
import com.kingzcheung.xime.model.ModelRuntime
import com.kingzcheung.xime.settings.SettingsPreferences
import com.kingzcheung.xime.util.FileLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

object AssociationManager {
    private const val TAG = "AssociationManager"
    private const val MODEL_ID = "predictive_text"

    @Volatile
    private var isInitialized = false
    @Volatile
    private var modelWasLoaded = false
    private val mutex = Mutex()

    private var fusionEngine: NgramFusionEngine? = null
    private var context: Context? = null

    suspend fun initialize(ctx: Context): Boolean = withContext(Dispatchers.IO) {
        val appCtx = ctx.applicationContext ?: ctx
        context = appCtx
        val source = SettingsPreferences.getAssociationSource(appCtx)
        mutex.withLock {
            val engine = fusionEngine ?: NgramFusionEngine(appCtx).also { fusionEngine = it }
            val cacheInit = engine.initialize()

            if (source.usesModel) {
                if (!AssociationEngine.isInitialized()) {
                    ensureModelLoaded(appCtx)
                } else {
                    modelWasLoaded = true
                }
                if (AssociationEngine.isInitialized()) {
                    ModelRuntime.keepWarm(MODEL_ID)
                    AssociationEngine.startWarmup()
                }
            } else if (modelWasLoaded || AssociationEngine.isInitialized() ||
                ModelRuntime.isLoaded(MODEL_ID)
            ) {
                releaseModelResources()
            }

            isInitialized = when (source) {
                AssociationSource.LOCAL, AssociationSource.AUTO -> true
                AssociationSource.MODEL -> AssociationEngine.isInitialized()
            }
            FileLogger.i(
                TAG,
                "initialized: source=${source.wire}, model=${AssociationEngine.isInitialized()}, " +
                    "cache=$cacheInit, ready=$isInitialized"
            )
            isInitialized
        }
    }

    private suspend fun ensureModelLoaded(ctx: Context): Boolean {
        if (AssociationEngine.isInitialized()) {
            modelWasLoaded = true
            return true
        }
        ModelRuntime.register(
            id = MODEL_ID,
            loader = { AssociationEngine.initialize(ctx) },
            releaser = { AssociationEngine.release() },
            label = tr(R.string.s_zhinenglianxiangmoxing)
        )
        val loaded = ModelRuntime.load(MODEL_ID)
        if (loaded) {
            modelWasLoaded = true
            ModelRuntime.keepWarm(MODEL_ID)
            AssociationEngine.startWarmup()
        }
        FileLogger.i(TAG, "ModelRuntime.load($MODEL_ID) result: $loaded")
        return loaded
    }

    private fun releaseModelResources() {
        ModelRuntime.releaseWarm(MODEL_ID)
        runCatching { ModelRuntime.unload(MODEL_ID) }
        if (AssociationEngine.isInitialized()) {
            runCatching { AssociationEngine.release() }
        }
        modelWasLoaded = false
    }

    /** 会话开始/设置变更：预建本地索引并按需刷新 userdb（不可在打字路径调用）。 */
    suspend fun onSessionStart(ctx: Context) = withContext(Dispatchers.IO) {
        val appCtx = ctx.applicationContext ?: ctx
        context = appCtx
        if (!SettingsPreferences.isSmartPredictionEnabled(appCtx)) return@withContext
        val source = SettingsPreferences.getAssociationSource(appCtx)
        if (!source.usesLocal) return@withContext
        val schemaId = SettingsPreferences.getCurrentSchema(appCtx)
        LocalLexiconAssociation.onSessionStart(appCtx, schemaId)
    }

    suspend fun predict(contextText: String, topK: Int = 20): List<AssociationCandidate> = withContext(Dispatchers.Default) {
        if (!isInitialized) {
            val ctx = context
            if (ctx != null) {
                val initSuccess = withContext(Dispatchers.IO) {
                    initialize(ctx)
                }
                if (!initSuccess) {
                    Log.e(TAG, "Initialization failed, returning empty list")
                    return@withContext emptyList()
                }
            } else {
                Log.e(TAG, "Context is null, cannot initialize")
                return@withContext emptyList()
            }
        }

        val appCtx = context ?: return@withContext emptyList()
        val source = SettingsPreferences.getAssociationSource(appCtx)
        try {
            val (modelCandidates, localCandidates) = coroutineScope {
                val modelDeferred = if (source.usesModel) {
                    async {
                        if (!AssociationEngine.isInitialized() && modelWasLoaded) {
                            withContext(Dispatchers.IO) { ensureModelLoaded(appCtx) }
                        }
                        if (AssociationEngine.isInitialized()) {
                            AssociationEngine.predict(contextText, topK * 2)
                        } else {
                            emptyList()
                        }
                    }
                } else {
                    null
                }
                val localDeferred = if (source.usesLocal) {
                    async {
                        val schemaId = SettingsPreferences.getCurrentSchema(appCtx)
                        LocalLexiconAssociation.lookup(appCtx, schemaId, contextText, topK)
                    }
                } else {
                    null
                }
                (modelDeferred?.await() ?: emptyList()) to (localDeferred?.await() ?: emptyList())
            }

            val engine = fusionEngine
            if (engine != null) {
                engine.fuseCandidates(modelCandidates, contextText, topK, localCandidates)
            } else {
                (modelCandidates + localCandidates)
                    .sortedWith(
                        compareByDescending<AssociationCandidate> { it.score }
                            .thenBy { it.text }
                    )
                    .take(topK)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Prediction failed", e)
            emptyList()
        }
    }

    fun recordInput(text: String) {
        if (!isInitialized) return
        fusionEngine?.recordUserInput(text)
        val ctx = context
        if (ctx != null && SettingsPreferences.getAssociationSource(ctx).usesLocal) {
            LocalLexiconAssociation.recordCommittedWord(text)
        }
    }

    suspend fun saveUserData() {
        if (!isInitialized) return
        fusionEngine?.saveCache()
    }

    fun getCacheSize(): Int = fusionEngine?.getCacheSize() ?: 0

    fun isInitialized(): Boolean = isInitialized

    fun release() {
        releaseModelResources()
        isInitialized = false
        context = null
        LocalLexiconAssociation.release()
    }
}
