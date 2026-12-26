package com.kingzcheung.xime.viewmodel

import com.kingzcheung.xime.R

import com.kingzcheung.xime.i18n.tr

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kingzcheung.xime.BuildConfig
import com.kingzcheung.xime.settings.KeysConfigHelper
import com.kingzcheung.xime.settings.LayoutStore
import com.kingzcheung.xime.settings.MarketUpdateChecker
import com.kingzcheung.xime.settings.MarketVersionStore
import com.kingzcheung.xime.settings.MarketLayoutItem
import com.kingzcheung.xime.settings.SchemaManager
import com.kingzcheung.xime.settings.SettingsPreferences
import com.kingzcheung.xime.settings.XimeIndexSource
import com.kingzcheung.xime.ui.theme.KeyboardThemes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class LayoutMarketUiState(
    val layouts: List<MarketLayoutItem> = emptyList(),
    val isLoading: Boolean = true,
    /** 正在下载的布局 id / 进度 */
    val downloadingId: String? = null,
    val downloadProgress: Float = 0f,
    /** 正在应用的布局 id */
    val installingId: String? = null,
    /** 本次刷新/下载/应用提示 */
    val errorMessage: String? = null,
    val toastMessage: String? = null,
    /** 本次列表命中的来源端点主机名 */
    val source: String = "",
    /** 用户选择的版本：layoutId → version */
    val selectedVersions: Map<String, String> = emptyMap(),
    /** 本地已下载布局版本：layoutId → version */
    val downloadedVersions: Map<String, String> = emptyMap(),
    /** 选中的分类标签：null 表示全部 */
    val selectedTag: String? = null,
    /** 当前已应用的布局 id / 版本 */
    val appliedLayoutId: String = "",
    val appliedVersion: String = "",
    /** 当前是否存在自定义布局（市场 / 导入 / 手动 xime.custom.yaml） */
    val hasAppliedLayout: Boolean = false,
) {
    val availableTags: List<String>
        get() = layouts.flatMap { it.layout.tags }
            // 过滤 xime_index 这类仅内部使用的英文技术 tag，避免出现在筛选栏
            .filterNot { it.matches(Regex("^[a-z0-9_]+$")) }
            .distinct()
            .sorted()

    val filteredLayouts: List<MarketLayoutItem>
        get() = layouts.filter { item ->
            selectedTag == null ||
                item.layout.tags.isEmpty() ||
                item.layout.tags.any { it == selectedTag }
        }

    /** 已下载布局列表（按下载版本本地存在为准）。 */
    val downloadedLayouts: List<MarketLayoutItem>
        get() = layouts.filter { it.downloaded }
}

class LayoutMarketViewModel(application: Application) : AndroidViewModel(application) {
    private val context = application.applicationContext

    private val _uiState = MutableStateFlow(LayoutMarketUiState())
    val uiState: StateFlow<LayoutMarketUiState> = _uiState.asStateFlow()

    init {
        refreshAppliedState()
        loadLayouts()
    }

    /** 从本地偏好刷新当前应用布局状态。 */
    private fun refreshAppliedState() {
        val appliedFiles = SettingsPreferences.getAppliedLayoutFiles(context)
        val appliedId = SettingsPreferences.getAppliedLayoutId(context)
        _uiState.update {
            it.copy(
                appliedLayoutId = appliedId,
                appliedVersion = SettingsPreferences.getAppliedLayoutVersion(context),
                hasAppliedLayout = appliedId.isNotBlank() ||
                    appliedFiles.isNotEmpty() ||
                    File(context.filesDir, "rime/xime.custom.yaml").isFile,
            )
        }
    }

    /** 加载/刷新布局列表。 */
    fun loadLayouts(manual: Boolean = false) {
        if (_uiState.value.isLoading && _uiState.value.layouts.isNotEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            refreshAppliedState()
            val appliedId = _uiState.value.appliedLayoutId
            val appliedVersions = if (appliedId.isBlank()) emptyMap()
            else mapOf(appliedId to _uiState.value.appliedVersion)
            val downloadedVersions = withContext(Dispatchers.IO) {
                MarketVersionStore.getAllLayoutVersions(context)
                    .filterKeys { LayoutStore.isDownloaded(context, it) }
            }
            val installedSchemaIds = withContext(Dispatchers.IO) {
                SchemaManager.discoverSchemas(context).map { it.schemaId }.toSet()
            }
            val result = XimeIndexSource.fetchLayouts(
                context = context,
                appVersion = BuildConfig.VERSION_NAME,
                downloadedVersions = downloadedVersions,
                appliedVersions = appliedVersions,
                installedSchemaIds = installedSchemaIds,
            )
            result.onSuccess { fetch ->
                val existingSel = _uiState.value.selectedVersions
                val mergedSel = fetch.layouts.associate { item ->
                    val id = item.layout.id
                    val keep = existingSel[id]
                    if (keep != null && item.layout.versions.any { it.version == keep }) id to keep
                    else id to (item.layout.resolvedVersion()?.version ?: item.layout.currentVersion)
                }
                _uiState.update {
                    it.copy(
                        layouts = fetch.layouts,
                        isLoading = false,
                        source = fetch.source,
                        selectedVersions = mergedSel,
                        downloadedVersions = downloadedVersions,
                        toastMessage = if (manual) tr(R.string.s_yishuaxin_laiyuan, fetch.source) else it.toastMessage,
                    )
                }
            }.onFailure { e ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = if (it.layouts.isEmpty())
                            (e.message ?: tr(R.string.s_jiazaishibai_qingjianchawanglu_e6f8e)) else it.errorMessage,
                        toastMessage = if (it.layouts.isNotEmpty()) tr(R.string.s_shuaxinshibai_yibaoliudangqian_8349a) else it.toastMessage,
                    )
                }
            }
        }
    }

    fun selectVersion(layoutId: String, version: String) {
        _uiState.update {
            it.copy(selectedVersions = it.selectedVersions + (layoutId to version))
        }
    }

    fun selectTag(tag: String?) {
        _uiState.update { it.copy(selectedTag = tag) }
    }

    fun clearToast() = _uiState.update { it.copy(toastMessage = null) }

    /** 下载布局包到本地（可下载多个，不影响当前已应用布局）。 */
    fun downloadLayout(item: MarketLayoutItem, version: String? = null) {
        if (_uiState.value.downloadingId != null) {
            showToast(tr(R.string.s_youqitabuju_zhengzaixiazai))
            return
        }
        if (!item.compatible) {
            showToast(tr(R.string.s_xu_app, item.minAppVersion))
            return
        }
        val layout = item.layout
        val targetVersion = version
            ?: _uiState.value.selectedVersions[layout.id]
            ?: layout.resolvedVersion()?.version
            ?: layout.currentVersion
        if (targetVersion.isBlank()) {
            showToast(tr(R.string.s_wukeyongbanben))
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(downloadingId = layout.id, downloadProgress = 0f) }
            val result = XimeIndexSource.downloadLayout(
                context = context,
                layout = layout,
                version = targetVersion,
                onDownloadProgress = { read, total ->
                    if (total > 0) {
                        _uiState.update {
                            it.copy(downloadProgress = (read.toFloat() / total).coerceIn(0f, 1f))
                        }
                    }
                },
            )
            if (result.success) {
                withContext(Dispatchers.IO) {
                    MarketVersionStore.setLayoutVersion(
                        context, layout.id, targetVersion, layout.name.ifBlank { layout.id },
                    )
                }
                MarketUpdateChecker.refreshNow(context)
                _uiState.update { st ->
                    st.copy(
                        downloadingId = null,
                        downloadProgress = 0f,
                        downloadedVersions = st.downloadedVersions + (layout.id to targetVersion),
                        selectedVersions = st.selectedVersions + (layout.id to targetVersion),
                        layouts = st.layouts.map {
                            if (it.layout.id == layout.id) it.copy(downloadedVersion = targetVersion) else it
                        },
                        toastMessage = tr(R.string.s_yixiazai_2, layout.name.ifBlank { layout.id }),
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        downloadingId = null,
                        downloadProgress = 0f,
                        toastMessage = result.failureReason ?: tr(R.string.s_xiazaishibai_3),
                    )
                }
            }
        }
    }

    /** 应用已下载的布局包（本地解压到 rime，不联网）。 */
    fun applyLayout(item: MarketLayoutItem) = applyLayout(item.layout.id)

    fun applyLayout(layoutId: String) {
        if (_uiState.value.installingId != null) return
        val downloadedVersion = _uiState.value.downloadedVersions[layoutId]
            ?: _uiState.value.layouts.firstOrNull { it.layout.id == layoutId }?.downloadedVersion
        if (downloadedVersion.isNullOrBlank() || !LayoutStore.isDownloaded(context, layoutId)) {
            showToast(tr(R.string.s_qingxianxiazai_buju))
            return
        }
        val layoutName = _uiState.value.layouts.firstOrNull { it.layout.id == layoutId }
            ?.layout?.name?.ifBlank { layoutId } ?: layoutId
        viewModelScope.launch {
            _uiState.update { it.copy(installingId = layoutId) }
            val result = XimeIndexSource.applyDownloadedLayout(context, layoutId)
            if (result.success) {
                SettingsPreferences.setAppliedLayout(context, layoutId, downloadedVersion, result.files)
                reloadKeyboardConfig()
                MarketUpdateChecker.refreshNow(context)
                _uiState.update { state ->
                    state.copy(
                        installingId = null,
                        appliedLayoutId = layoutId,
                        appliedVersion = downloadedVersion,
                        hasAppliedLayout = true,
                        layouts = state.layouts.map {
                            it.copy(
                                appliedVersion = if (it.layout.id == layoutId) downloadedVersion else null,
                            )
                        },
                        toastMessage = tr(R.string.s_yiyingyong_2, layoutName),
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        installingId = null,
                        toastMessage = result.failureReason ?: tr(R.string.s_yingyongshibai),
                    )
                }
            }
        }
    }

    /** 恢复默认：删除当前布局写入的文件并重载；已下载布局包保留。 */
    fun resetLayout() {
        if (!_uiState.value.hasAppliedLayout && _uiState.value.appliedLayoutId.isBlank()) return
        if (_uiState.value.installingId != null) return
        viewModelScope.launch {
            val files = SettingsPreferences.getAppliedLayoutFiles(context)
            _uiState.update { it.copy(installingId = "__reset__") }
            withContext(Dispatchers.IO) { XimeIndexSource.resetLayout(context, files) }
            SettingsPreferences.clearAppliedLayout(context)
            reloadKeyboardConfig()
            // 恢复默认后原布局不再计入可更新，立即重算角标
            MarketUpdateChecker.refreshNow(context)
            _uiState.update { state ->
                state.copy(
                    installingId = null,
                    appliedLayoutId = "",
                    appliedVersion = "",
                    hasAppliedLayout = false,
                    layouts = state.layouts.map { it.copy(appliedVersion = null) },
                    toastMessage = tr(R.string.s_yihuifumoren),
                )
            }
        }
    }

    /** 重载键盘配置并通知主题刷新（同进程，configVersion 驱动键盘重组）。 */
    private fun reloadKeyboardConfig() {
        KeysConfigHelper.loadConfig(context)
        KeyboardThemes.reload(context)
    }

    private fun showToast(message: String) = _uiState.update { it.copy(toastMessage = message) }
}
