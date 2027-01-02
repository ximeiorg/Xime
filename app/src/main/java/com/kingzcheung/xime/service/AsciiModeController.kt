package com.kingzcheung.xime.service

import com.kingzcheung.xime.R

import com.kingzcheung.xime.i18n.tr

import android.view.inputmethod.EditorInfo
import com.kingzcheung.xime.rime.RimeEngine
import com.kingzcheung.xime.settings.SchemaManager
import com.kingzcheung.xime.settings.SettingsPreferences
import com.kingzcheung.xime.ui.keyboard.KeyboardViewState
import com.kingzcheung.xime.util.FileLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 中/西文模式纯函数决策，供 [AsciiModeController] 调用并支持无 Android 依赖的单元测试。
 */
internal object AsciiModePolicy {

    /** 基准目标态（无密码框覆盖时）：纯英文方案恒英文；开启持久化时取用户记忆，否则默认中文。 */
    fun baselineAscii(
        schemaDefaultsToAscii: Boolean,
        rememberEnabled: Boolean,
        persistedAscii: Boolean,
    ): Boolean = schemaDefaultsToAscii || (rememberEnabled && persistedAscii)

    /** 新输入会话启动态：密码框临时强制英文，否则取基准目标态。 */
    fun resolveStartAscii(
        isPasswordEditor: Boolean,
        schemaDefaultsToAscii: Boolean,
        rememberEnabled: Boolean,
        persistedAscii: Boolean,
    ): Boolean = isPasswordEditor || baselineAscii(schemaDefaultsToAscii, rememberEnabled, persistedAscii)

    /**
     * 本次切换是否写入持久化记忆：仅用户显式切换、开关开启、且当前不在密码框、
     * 数字面板或纯英文方案内时落盘，避免临时场景污染全局偏好。
     */
    fun shouldPersistToggle(
        reason: AsciiModeController.Reason,
        rememberEnabled: Boolean,
        isPasswordEditor: Boolean,
        schemaDefaultsToAscii: Boolean,
        inNumberPanel: Boolean,
    ): Boolean = reason == AsciiModeController.Reason.USER_TOGGLE &&
        rememberEnabled &&
        !isPasswordEditor &&
        !schemaDefaultsToAscii &&
        !inNumberPanel
}

/**
 * ascii（中/西文）模式唯一控制入口。
 *
 * 状态权威：rime 引擎的 ascii_mode option。
 * - 默认（关闭「记住中英文状态」）：会话级状态——打开键盘默认中文，收起/切应用归位中文。
 * - 开启「记住中英文状态」：全局持久化用户显式切换结果到 [SettingsPreferences]，
 *   跨应用与进程重启保持；密码框临时强制英文且不覆盖记忆；纯英文方案恒保持英文。
 * - 不读写 user.yaml 中的历史 var/option/ascii_mode 残留值。
 *
 * 引擎 ascii 的写入场景（均收敛到本类）：
 * - [switchAscii]：切换（用户显式 / 面板同步）
 * - [applySchemaDefault]：切方案/重部署后的基准态应用
 * - [applyStartDecision]：新输入会话的确定性决策
 * - [restoreDefaultChoice]：会话结束归位（临时态不残留）
 */
internal class AsciiModeController(private val service: XimeInputMethodService) {

    /** 切换原因：区分用户显式操作与面板临时同步 */
    enum class Reason {
        /** 用户显式中英切换（主键盘切换键、菜单中西开关、物理 Shift 单击） */
        USER_TOGGLE,

        /** 面板上下文同步（进/出数字面板） */
        PANEL_SYNC,
    }

    /**
     * 切换引擎 ascii 模式（toggle 语义），完成后权威同步 uiState 与键盘布局。
     * 由 ImeKeyRouter 在 key-processing 线程调用：toggleAsciiMode 阻塞等待 rimeLock
     * （部署/维护持锁时排队，完成后自动切换），不静默失败、不阻塞主线程。
     * 返回 false 仅表示引擎不可用（session 创建失败）。
     */
    internal suspend fun switchAscii(reason: Reason): Boolean {
        val candState = service.candidateState.value
        val pendingEnglish = candState.pendingEnglishText
        FileLogger.i(
            XimeInputMethodService.TAG,
            "switchAscii[$reason]: start, pendingEnglish='${if (pendingEnglish.isEmpty()) "-" else pendingEnglish}', " +
                "isComposing=${candState.isComposing}, candidates=${candState.candidates.size}"
        )
        if (pendingEnglish.isNotEmpty()) {
            // 英文直接上屏模式：编码字符已逐字落盘，切模式只需结束本轮输入（清状态），
            // 不可再 commitText 否则会重复输出整个词。
            withContext(Dispatchers.Main) {
                service.candidateState.value = service.candidateState.value.copy(
                    pendingEnglishText = "",
                    associationCandidates = emptyList()
                )
            }
        } else if (candState.isComposing) {
            if (candState.candidates.isNotEmpty()) {
                service.keyRouter.selectCandidateAsync(0)
            } else {
                val input = candState.inputText
                if (input.isNotEmpty()) {
                    withContext(Dispatchers.Main) {
                        service.commitText(input)
                    }
                    service.rimeEngine.clearComposition()
                }
            }
        }
        val t0 = System.nanoTime()
        if (!service.rimeEngine.toggleAsciiMode()) {
            FileLogger.e(XimeInputMethodService.TAG, "switchAscii[$reason]: toggleAsciiMode FAILED (engine unavailable)")
            withContext(Dispatchers.Main) {
                android.widget.Toast.makeText(service, tr(R.string.s_shurufayinqingbukeyong_qingsha_73e8c), android.widget.Toast.LENGTH_SHORT).show()
            }
            return false
        }
        val ascii = service.rimeEngine.isAsciiMode()
        val rememberEnabled = SettingsPreferences.isRememberAsciiModeEnabled(service)
        val inNumberPanel = service.keyboardViewModel.viewState.value is KeyboardViewState.NumberPanel
        val persisted = AsciiModePolicy.shouldPersistToggle(
            reason = reason,
            rememberEnabled = rememberEnabled,
            isPasswordEditor = service.editorPassword,
            schemaDefaultsToAscii = schemaDefaultsToAscii(),
            inNumberPanel = inNumberPanel,
        )
        if (persisted) {
            SettingsPreferences.setPersistedAsciiMode(service, ascii)
        }
        FileLogger.i(
            XimeInputMethodService.TAG,
            "switchAscii[$reason]: toggleAsciiMode ok, took ${(System.nanoTime() - t0) / 1_000_000}ms, " +
                "rime ascii=$ascii, persisted=$persisted"
        )
        withContext(Dispatchers.Main) {
            // 显式同步 uiState.isAsciiMode（权威源 = rime 引擎状态），
            // 不依赖 updateUI 链路异步回写，避免键盘 UI 与 rime 状态脱钩。
            FileLogger.i(XimeInputMethodService.TAG, "switchAscii[$reason]: rime ascii=$ascii, ui before=${service.uiState.value.isAsciiMode}")
            service.uiState.value = service.uiState.value.copy(isAsciiMode = ascii)
            service.updateUI()
            // 主线程直接权威下发键盘布局切换（与 rime 状态一致），
            // 不依赖 Compose LaunchedEffect 侦测 uiState 后再异步 dispatch（部分机型调度延迟导致 UI 不更新）。
            val schemaId = service.rimeEngine.getCurrentSchema()
            service.keyboardViewModel.dispatch(
                com.kingzcheung.xime.ui.keyboard.KeyboardDispatchAction.AsciiModeChanged(ascii, schemaId)
            )
        }
        return true
    }

    /**
     * 当前方案是否声明默认英文（`ascii_mode reset: 1`，如内置纯英文方案）。
     * 这类方案在会话开始/结束时都必须保持英文，不能套用「默认中文」策略。
     */
    private fun schemaDefaultsToAscii(): Boolean {
        val schemaId = service.rimeEngine.getCurrentSchema()
        return schemaId.isNotEmpty() && SchemaManager.isAsciiDefaultSchema(service, schemaId)
    }

    /**
     * 切换方案或重新部署后套用该方案的 ascii 基准态。
     *
     * 纯英文方案立刻进入英文；普通方案在开启「记住中英文状态」时保持用户记忆，
     * 关闭时回落中文。
     */
    internal fun applySchemaDefault(schemaId: String): Boolean {
        if (!RimeEngine.isInitialized()) return service.uiState.value.isAsciiMode
        val schemaAscii = schemaId.isNotEmpty() &&
            SchemaManager.isAsciiDefaultSchema(service, schemaId)
        val target = AsciiModePolicy.baselineAscii(
            schemaDefaultsToAscii = schemaAscii,
            rememberEnabled = SettingsPreferences.isRememberAsciiModeEnabled(service),
            persistedAscii = SettingsPreferences.getPersistedAsciiMode(service),
        )
        if (service.rimeEngine.isAsciiMode() != target) {
            service.rimeEngine.setOption("ascii_mode", target)
            FileLogger.i(
                XimeInputMethodService.TAG,
                "applySchemaDefault: schema=$schemaId, ascii ${!target} -> $target"
            )
        }
        return target
    }

    /**
     * 新输入会话的 ascii 决策：密码框临时强制英文（不覆盖记忆）；纯英文方案保持英文；
     * 普通方案在开启「记住中英文状态」时恢复记忆态，否则默认中文。
     * 设置引擎选项并返回目标模式，供调用方同步 uiState 与键盘布局。
     */
    internal fun applyStartDecision(attribute: EditorInfo?): Boolean {
        if (!RimeEngine.isInitialized()) return service.uiState.value.isAsciiMode
        val password = EditorInfoClassifier.isPasswordEditor(attribute)
        val schemaAscii = schemaDefaultsToAscii()
        val rememberEnabled = SettingsPreferences.isRememberAsciiModeEnabled(service)
        val persistedAscii = SettingsPreferences.getPersistedAsciiMode(service)
        val target = AsciiModePolicy.resolveStartAscii(
            isPasswordEditor = password,
            schemaDefaultsToAscii = schemaAscii,
            rememberEnabled = rememberEnabled,
            persistedAscii = persistedAscii,
        )
        if (service.rimeEngine.isAsciiMode() != target) {
            service.rimeEngine.setOption("ascii_mode", target)
            FileLogger.i(
                XimeInputMethodService.TAG,
                "applyStartDecision: ascii ${!target} -> $target " +
                    "(password=$password, schemaAscii=$schemaAscii, remember=$rememberEnabled, persisted=$persistedAscii)"
            )
        }
        return target
    }

    /**
     * 会话结束归位：引擎 ascii 回落到基准态（关闭记忆时为方案默认值，开启记忆时为方案默认值或用户记忆），
     * 防止密码框/面板同步产生的临时态跨会话残留。
     */
    internal fun restoreDefaultChoice() {
        if (!RimeEngine.isInitialized()) return
        val target = AsciiModePolicy.baselineAscii(
            schemaDefaultsToAscii = schemaDefaultsToAscii(),
            rememberEnabled = SettingsPreferences.isRememberAsciiModeEnabled(service),
            persistedAscii = SettingsPreferences.getPersistedAsciiMode(service),
        )
        if (service.rimeEngine.isAsciiMode() != target) {
            service.rimeEngine.setOption("ascii_mode", target)
            FileLogger.i(XimeInputMethodService.TAG, "restoreDefaultChoice: ascii ${!target} -> $target")
        }
    }
}
