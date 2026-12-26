package com.kingzcheung.xime.viewmodel

import com.kingzcheung.xime.R

import com.kingzcheung.xime.i18n.tr

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kingzcheung.xime.settings.HomeIndex
import com.kingzcheung.xime.settings.XimeIndexSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MarketHomeUiState(
    val home: HomeIndex = HomeIndex(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val source: String = "",
    val toastMessage: String? = null,
)

class MarketHomeViewModel(application: Application) : AndroidViewModel(application) {
    private val context = application.applicationContext

    private val _uiState = MutableStateFlow(MarketHomeUiState())
    val uiState: StateFlow<MarketHomeUiState> = _uiState.asStateFlow()

    init {
        loadHome()
    }

    /** 加载/刷新商店首页配置。 */
    fun loadHome(manual: Boolean = false) {
        if (_uiState.value.isLoading) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            XimeIndexSource.fetchHome(context)
                .onSuccess { fetch ->
                    _uiState.update {
                        it.copy(
                            home = fetch.home,
                            isLoading = false,
                            source = fetch.source,
                            errorMessage = null,
                            toastMessage = if (manual) tr(R.string.s_yishuaxin_laiyuan, fetch.source) else it.toastMessage,
                        )
                    }
                }
                .onFailure { e ->
                    val msg = e.message ?: tr(R.string.s_jiazaishibai)
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = if (it.home.sections.isEmpty()) msg else it.errorMessage,
                            toastMessage = if (it.home.sections.isNotEmpty()) tr(R.string.s_shuaxinshibai, msg) else it.toastMessage,
                        )
                    }
                }
        }
    }

    fun clearToast() = _uiState.update { it.copy(toastMessage = null) }
}
