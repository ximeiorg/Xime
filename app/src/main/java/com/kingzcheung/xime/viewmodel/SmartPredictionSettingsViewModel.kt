package com.kingzcheung.xime.viewmodel

import com.kingzcheung.xime.R

import com.kingzcheung.xime.i18n.tr

import android.app.Application
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kingzcheung.xime.association.AssociationManager
import com.kingzcheung.xime.association.AssociationSource
import com.kingzcheung.xime.model.ModelManager
import com.kingzcheung.xime.model.ModelRuntime
import com.kingzcheung.xime.model.ModelStorage
import com.kingzcheung.xime.settings.SettingsPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class SmartPredictionUiState(
    val isEnabled: Boolean = false,
    val isInitialized: Boolean = false,
    val cacheSize: Int = 0,
    val isSaving: Boolean = false,
    val isLoading: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val downloadStatus: String = "",
    val modelRepo: String = "",
    val hasModel: Boolean = false,
    val showRepoDialog: Boolean = false,
    val tempRepo: String = "",
    val toastMessage: String? = null,
    val associationSource: AssociationSource = AssociationSource.AUTO,
    /** 本地模型状态刷新计数：驱动模型卡片重新检查下载状态 */
    val modelStateVersion: Int = 0
)

class SmartPredictionSettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val context = application.applicationContext
    
    private val _uiState = MutableStateFlow(SmartPredictionUiState(
        isEnabled = SettingsPreferences.isSmartPredictionEnabled(context),
        isInitialized = AssociationManager.isInitialized(),
        modelRepo = SettingsPreferences.getPredictionModelRepo(context),
        associationSource = SettingsPreferences.getAssociationSource(context)
    ))
    val uiState: StateFlow<SmartPredictionUiState> = _uiState.asStateFlow()
    
    init {
        checkModelState()
        loadCacheSize()
        validateModelState()
        loadRemoteModels()
    }

    private fun loadRemoteModels() {
        viewModelScope.launch {
            ModelManager.loadFromRemote(context)
        }
    }
    
    private fun checkModelState() {
        val modelId = SettingsPreferences.getPredictionSelectedModel(context)
        val modelDir = ModelStorage.getModelDir(context, modelId)
        val vocabFile = modelDir.resolve("vocab.json")
        val modelFile = modelDir.resolve(ModelStorage.PREDICTION_MODEL_FILE)
        val hasModel = vocabFile.exists() && modelFile.exists()
        _uiState.update {
            it.copy(hasModel = hasModel, modelStateVersion = it.modelStateVersion + 1)
        }
    }

    /** 进入/返回页面或切换所选模型后重新检查本地模型状态 */
    fun refreshModelState() {
        checkModelState()
        validateModelState()
    }
    
    private fun loadCacheSize() {
        viewModelScope.launch {
            val size = withContext(Dispatchers.IO) {
                AssociationManager.getCacheSize()
            }
            _uiState.update { it.copy(cacheSize = size) }
        }
    }
    
    private fun validateModelState() {
        val state = _uiState.value
        if (state.isEnabled && !state.hasModel && state.associationSource == AssociationSource.MODEL) {
            _uiState.update { it.copy(isEnabled = false) }
            SettingsPreferences.setSmartPredictionEnabled(context, false)
            _uiState.update { it.copy(toastMessage = tr(R.string.s_moxingwenjianbucunzai_yizidong_00a8e)) }
        }
    }
    
    fun setEnabled(enabled: Boolean) {
        val state = _uiState.value
        if (enabled && state.associationSource == AssociationSource.MODEL && !state.hasModel) {
            _uiState.update { it.copy(toastMessage = tr(R.string.s_qingxianxiazaimoxingwenjian)) }
            return
        }
        
        SettingsPreferences.setSmartPredictionEnabled(context, enabled)
        _uiState.update { it.copy(isEnabled = enabled) }
        
        if (enabled && !_uiState.value.isInitialized) {
            loadModel()
        } else if (enabled) {
            viewModelScope.launch(Dispatchers.IO) {
                AssociationManager.onSessionStart(context)
            }
        } else if (_uiState.value.isInitialized) {
            ModelRuntime.releaseWarm("predictive_text")
            releaseModel()
        }
    }

    fun setAssociationSource(source: AssociationSource) {
        val state = _uiState.value
        if (state.associationSource == source) return
        SettingsPreferences.setAssociationSource(context, source)
        _uiState.update { it.copy(associationSource = source) }

        if (source == AssociationSource.MODEL && !state.hasModel) {
            if (state.isEnabled) {
                validateModelState()
                releaseModel()
            } else {
                _uiState.update { it.copy(toastMessage = tr(R.string.s_qingxianxiazaimoxingwenjian)) }
            }
            return
        }
        if (state.isEnabled) {
            viewModelScope.launch {
                _uiState.update { it.copy(isLoading = true) }
                val success = withContext(Dispatchers.IO) {
                    val ok = AssociationManager.initialize(context)
                    if (ok) AssociationManager.onSessionStart(context)
                    ok
                }
                _uiState.update { it.copy(isInitialized = success, isLoading = false) }
                if (!success) {
                    validateModelState()
                    _uiState.update { it.copy(toastMessage = tr(R.string.s_moxingjiazaishibai_qingjiancha_f290f)) }
                }
            }
        }
    }
    
    private fun loadModel() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            
            val success = withContext(Dispatchers.IO) {
                val ok = AssociationManager.initialize(context)
                if (ok) AssociationManager.onSessionStart(context)
                ok
            }
            
            _uiState.update { it.copy(
                isInitialized = success,
                isLoading = false
            )}
            
            if (success) {
                if (_uiState.value.associationSource.usesModel) {
                    ModelRuntime.keepWarm("predictive_text")
                }
            } else {
                _uiState.update { it.copy(toastMessage = tr(R.string.s_moxingjiazaishibai_qingjiancha_f290f)) }
            }
        }
    }
    
    private fun releaseModel() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                AssociationManager.release()
            }
            _uiState.update { it.copy(isInitialized = false) }
        }
    }
    
    fun saveUserData() {
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            
            withContext(Dispatchers.IO) {
                AssociationManager.saveUserData()
            }
            
            _uiState.update { it.copy(isSaving = false) }
        }
    }
    
    fun refreshCacheSize() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                AssociationManager.saveUserData()
            }
            val size = AssociationManager.getCacheSize()
            _uiState.update { it.copy(cacheSize = size) }
        }
    }
    
    fun downloadModelFiles() {
        viewModelScope.launch {
            _uiState.update { it.copy(
                isDownloading = true,
                downloadProgress = 0f,
                downloadStatus = tr(R.string.s_zhunbeixiazai)
            )}
            
            try {
                val baseUrl = _uiState.value.modelRepo.trimEnd('/')
                val modelId = SettingsPreferences.getPredictionSelectedModel(context)

                val modelDir = ModelStorage.getModelDir(context, modelId)
                modelDir.mkdirs()
                // 兼容旧版：下载前先把旧路径模型迁移到统一目录
                ModelStorage.migrateLegacyForModel(context, modelId)

                val filesToDownload = listOf(
                    "vocab.json" to File(modelDir, "vocab.json"),
                    ModelStorage.PREDICTION_MODEL_FILE to File(modelDir, ModelStorage.PREDICTION_MODEL_FILE)
                )
                
                val totalFiles = filesToDownload.size
                
                filesToDownload.forEachIndexed { index, (fileName, targetFile) ->
                    _uiState.update { it.copy(
                        downloadStatus = tr(R.string.s_xiazai_2, fileName, index + 1, totalFiles)
                    )}
                    
                    withContext(Dispatchers.IO) {
                        val downloadUrl = when {
                            baseUrl.contains("modelscope.cn") -> {
                                val cleanUrl = baseUrl.trimEnd('/')
                                "$cleanUrl/resolve/master/$fileName"
                            }
                            else -> "$baseUrl/$fileName"
                        }
                        
                        val conn = URL(downloadUrl).openConnection() as HttpURLConnection
                        conn.connectTimeout = 30000
                        conn.readTimeout = 120000
                        conn.inputStream.use { input ->
                            FileOutputStream(targetFile).use { output ->
                                input.copyTo(output)
                            }
                        }
                    }
                    
                    _uiState.update { it.copy(
                        downloadProgress = (index + 1).toFloat() / totalFiles
                    )}
                }
                
                _uiState.update { it.copy(
                    downloadStatus = tr(R.string.s_xiazaiwancheng),
                    hasModel = true,
                    modelStateVersion = it.modelStateVersion + 1,
                    toastMessage = tr(R.string.s_moxingxiazaichenggong)
                )}
                
                if (_uiState.value.associationSource.usesModel) {
                    if (_uiState.value.isInitialized) {
                        releaseModel()
                    }
                    if (_uiState.value.isEnabled) {
                        loadModel()
                    }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(
                    downloadStatus = tr(R.string.s_xiazaishibai, e.message),
                    toastMessage = tr(R.string.s_xiazaishibai, e.message)
                )}
            } finally {
                _uiState.update { it.copy(
                    isDownloading = false,
                    downloadProgress = 0f,
                    downloadStatus = ""
                )}
            }
        }
    }
    
    fun deleteModel() {
        val modelId = SettingsPreferences.getPredictionSelectedModel(context)
        val modelDir = ModelStorage.getModelDir(context, modelId)
        val vocabFile = modelDir.resolve("vocab.json")
        val modelFile = modelDir.resolve(ModelStorage.PREDICTION_MODEL_FILE)
        vocabFile.delete()
        modelFile.delete()

        val keepRunning = _uiState.value.associationSource.usesLocal && _uiState.value.isEnabled
        if (!keepRunning) {
            SettingsPreferences.setSmartPredictionEnabled(context, false)
        }

        viewModelScope.launch {
            val stillInitialized = withContext(Dispatchers.IO) {
                if (!keepRunning) {
                    if (_uiState.value.isInitialized || AssociationManager.isInitialized()) {
                        AssociationManager.release()
                    }
                    false
                } else {
                    // 模型被删后 auto 模式回退本地词库，local 模式本身不依赖模型
                    AssociationManager.release()
                    val ok = AssociationManager.initialize(context)
                    if (ok) AssociationManager.onSessionStart(context)
                    ok
                }
            }

            _uiState.update { it.copy(
                hasModel = false,
                isEnabled = keepRunning,
                isInitialized = stillInitialized,
                modelStateVersion = it.modelStateVersion + 1,
                toastMessage = tr(R.string.s_moxingyishanchu)
            )}
        }
    }
    
    fun showRepoDialog() {
        _uiState.update { it.copy(
            showRepoDialog = true,
            tempRepo = it.modelRepo
        )}
    }
    
    fun hideRepoDialog() {
        _uiState.update { it.copy(showRepoDialog = false) }
    }
    
    fun setTempRepo(repo: String) {
        _uiState.update { it.copy(tempRepo = repo) }
    }
    
    fun saveRepo() {
        SettingsPreferences.setPredictionModelRepo(context, _uiState.value.tempRepo)
        _uiState.update { it.copy(
            modelRepo = it.tempRepo,
            showRepoDialog = false
        )}
    }
    
    fun clearToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }
    
    fun showToast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }
}