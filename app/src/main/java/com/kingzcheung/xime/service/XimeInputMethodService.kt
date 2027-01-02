package com.kingzcheung.xime.service

import com.kingzcheung.xime.R

import com.kingzcheung.xime.i18n.tr

import android.content.Context
import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height

import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import com.kingzcheung.xime.ui.keyboard.LocalStretchFactor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kingzcheung.xime.ui.keyboard.FloatingCardGeometry
import com.kingzcheung.xime.ui.keyboard.FloatingExitGlow
import com.kingzcheung.xime.ui.keyboard.KeyboardResizeOverlay
import com.kingzcheung.xime.ui.keyboard.KeyboardResizeBounds
import com.kingzcheung.xime.ui.keyboard.KeyboardHostFit
import com.kingzcheung.xime.ui.keyboard.HardwareKeyboardCandidateBar
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.asCoroutineDispatcher
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.kingzcheung.xime.MainActivity
import com.kingzcheung.xime.association.AssociationManager
import com.kingzcheung.xime.ui.keyboard.KeyboardCallbacks
import com.kingzcheung.xime.ui.keyboard.KeyboardLayoutState
import com.kingzcheung.xime.viewmodel.KeyboardUiState
import com.kingzcheung.xime.viewmodel.KeyboardViewModel
import com.kingzcheung.xime.association.AssociationService
import com.kingzcheung.xime.clipboard.ClipboardCandidate
import com.kingzcheung.xime.clipboard.ClipboardCandidateBuilder
import com.kingzcheung.xime.clipboard.ClipboardEntityExtractor
import com.kingzcheung.xime.clipboard.ClipboardItem
import com.kingzcheung.xime.clipboard.ClipboardManager
import com.kingzcheung.xime.clipboard.sync.ChannelPolicy
import com.kingzcheung.xime.clipboard.sync.ClipboardSyncBridge
import com.kingzcheung.xime.clipboard.sync.P2pClipboardPlugin
import com.kingzcheung.xime.clipboard.sync.SyncHealth
import com.kingzcheung.xime.p2p.P2pSyncController
import com.kingzcheung.xime.plugin.ActivePluginSelection
import com.kingzcheung.xime.plugin.ExtensionManager
import com.kingzcheung.xime.plugin.core.api.ToolPlugin
import com.kingzcheung.xime.plugin.core.api.ToolResult
import com.kingzcheung.xime.plugin.core.js.PluginEvent
import com.kingzcheung.xime.plugin.core.runtime.PluginManager
import com.kingzcheung.xime.speech.AsrBackendFactory
import com.kingzcheung.xime.speech.RecognitionState
import com.kingzcheung.xime.rime.RimeConfigHelper
import com.kingzcheung.xime.rime.RimeEngine
import com.kingzcheung.xime.rime.T9InputController
import com.kingzcheung.xime.rime.buildT9DisplayState
import com.kingzcheung.xime.rime.RimeCandidate
import com.kingzcheung.xime.rime.resolveRimeCandidateIndex

import com.kingzcheung.xime.correction.KeyTapLogger
import com.kingzcheung.xime.settings.AppLocale
import com.kingzcheung.xime.settings.SchemaConfigHelper
import com.kingzcheung.xime.settings.SchemaManager
import com.kingzcheung.xime.settings.SettingsPreferences
import com.kingzcheung.xime.scheme.SchemeStore
import com.kingzcheung.xime.settings.SyncManager
import com.kingzcheung.xime.ui.keyboard.KeyboardView
import com.kingzcheung.xime.ui.keyboard.isT9Schema
import com.kingzcheung.xime.ui.keyboard.isHandwritingSchema
import com.kingzcheung.xime.ui.theme.KeyboardGlass
import com.kingzcheung.xime.ui.theme.KeyboardThemes
import com.kingzcheung.xime.ui.theme.keyboardBackground
import kotlin.math.abs
import kotlin.math.roundToInt
import com.kingzcheung.xime.settings.KeysConfigHelper
import com.kingzcheung.xime.ui.theme.XimeTheme
import com.kingzcheung.xime.util.FileLogger
import com.kingzcheung.xime.util.PreeditMergeHelper
import com.kingzcheung.xime.BuildConfig
import com.kingzcheung.xime.keyboard.ActionExecutor
import com.kingzcheung.xime.keyboard.KeyboardPage
import com.kingzcheung.xime.keyboard.OverlayRoute
import com.kingzcheung.xime.keyboard.ToolbarButtonItem
import com.kingzcheung.xime.plugin.core.api.PluginResultItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import android.os.Bundle
import android.view.inputmethod.InlineSuggestion
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.view.Window
import androidx.annotation.RequiresApi
import androidx.core.view.updateLayoutParams
import java.io.File
import java.io.FileInputStream

object QuickSendFormEditTextHolder {
    var editText: android.widget.EditText? = null
}

/** 快捷发送表单的触发编码输入框 holder（与内容输入框独立）。 */
object QuickSendFormCodeEditTextHolder {
    var editText: android.widget.EditText? = null
}

/** 通用工具面板输入框 holder（与快捷发送独立，避免互相覆盖）。 */
object ToolPanelEditTextHolder {
    /** 当前聚焦的输入框（软/硬按键路由目标；主输入框与控件行字段共用，谁聚焦指向谁）。 */
    var editText: android.widget.EditText? = null

    /** 主输入框（预填与生成取词的锚点；控件行字段聚焦时与 editText 不同）。 */
    var main: android.widget.EditText? = null

    /** 用户是否手动编辑过主输入框：true 后宿主不再回填 prefill（防覆盖用户正在输入的内容）。 */
    var userEdited: Boolean = false

    /** 宿主程序化写入输入框期间的抑制标志：写入不标记 userEdited。 */
    var applyingProgrammatically: Boolean = false
}

/**
 * T9 九键 partial commit 段：右选部分提交时累积的（文本, 拼音）对。
 * 文本用于 preedit 拼接与上屏，拼音用于用户词典调频/回滚，两者同源同步维护。
 */
data class T9PartialSegment(val text: String, val pinyin: String)

class XimeInputMethodService : InputMethodService(), LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner, ActionExecutor {

    override fun attachBaseContext(newBase: Context) {
        // 键盘与设置页共用同一语言（zh-MO 归一化到 zh-HK）。
        // 不能包装 service 的 base context：框架 IME 底部导航的 KeyButtonView 依赖 decor 的
        // Context 是 InputMethodService 实例，包装后系统返回键回调会静默失效（ColorOS 收起键）。
        localeBaseContext = newBase
        super.attachBaseContext(newBase)
    }

    /** 语言覆盖前的原始 Context，用于切换语言后重建 Compose 资源。 */
    private var localeBaseContext: Context? = null

    /** 按当前语言重新包装 Context（语言切换后 Compose 需要新资源）。 */
    private fun localizedContext(): Context = AppLocale.wrap(localeBaseContext ?: this)

    private var lastLocales: android.os.LocaleList = android.os.LocaleList.getDefault()

    companion object {
        internal const val TAG = "XimeInputMethodService"
        private const val DARK_MODE_LIGHT = 0
        private const val DARK_MODE_DARK = 1
        private const val DARK_MODE_SYSTEM = 2
        private const val HARDWARE_CANDIDATE_BAR_HEIGHT = 72
        internal const val SAFE_TEXT_LIMIT = 262144
        /** 联想上下文取输入框光标前多少字（v2 的 64 token ≈ 90–100 字） */
        internal const val PREDICTION_CONTEXT_CHARS = 96

        /**
         * 撤回快照 / 落点校验读取输入框的窗口（code unit，2026-10-02）。
         * 足够覆盖单次删除会话（长按连删），避免按 [SAFE_TEXT_LIMIT] 整段读取时
         * 每次手势都拷贝几百 KB 字符串。
         */
        internal const val UNDO_TEXT_WINDOW = 4096

        /** 面板 loading 延迟显示阈值：此时间内完成的动作不显示进度条（面板高度也不变，防闪烁）。 */
        private const val TOOL_PANEL_LOADING_SHOW_DELAY_MS = 250L
    }

    /** release 构建不输出调试日志，减少 logcat 写入开销。 */
    private fun debugLog(msg: String) {
        if (BuildConfig.DEBUG) {
            Log.d(TAG, msg)
        }
    }

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateRegistryController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle
        get() = lifecycleRegistry

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateRegistryController.savedStateRegistry

    internal val rimeEngine = RimeEngine.getInstance()
    
    internal lateinit var clipboardManager: ClipboardManager

    internal var clipboardSyncBridge: ClipboardSyncBridge? = null
    /** 局域网直连的 2 秒拉取循环（插件通道不跑这个循环）。 */
    private var p2pPullJob: Job? = null

    // ── 同步通道（剪贴板同步启用哪些通道，首个优先）──
    /** 决策 tick：每 2 秒采一次健康度并按通道列表决定是否切换。 */
    private var channelJob: Job? = null
    /** 当前活跃通道 id；`null` 表示还没建起来。 */
    private var activeChannel: String? = null
    /** 上次切换时间（最短驻留判定）。 */
    private var channelSwitchedAt = 0L
    private val channelHealth = SyncHealth()
    
    internal lateinit var keyboardContainer: VoiceKeyboardContainer
    
    internal val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    internal val keyProcessingDispatcher = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "key-process").also { it.isDaemon = true }
    }.asCoroutineDispatcher()
    
    internal val keyJobs = Channel<Job>(Channel.UNLIMITED)
    internal val uiEventChannel = Channel<suspend () -> Unit>(Channel.CONFLATED)

    /**
     * 长按退格合并锁/状态。
     *
     * 长按退格以约 80ms 的固定频率重复派发，而 rime 退格（JNI + 输入重组）耗时可能
     * 超过 80ms。若每次重复都排队，keyJobs 会堆积，候选栏 UI 更新变成"迟到的跳帧"
     * 突发式刷新（一闪一闪）。这里把高频重复的退格合并为单个 job：处理完一次后
     * 立即消费累积的 [pendingDeleteCount]，删除速率被 rime 吞吐自然限制，
     * UI 更新平滑，抬手后也不会洪水式多删。
     */
    internal val deleteCoalesceLock = Any()
    internal var deleteJobActive = false
    internal var pendingDeleteCount = 0

    init {
        serviceScope.launch {
            keyJobs.consumeEach { job ->
                try {
                    job.join()
                } catch (e: CancellationException) {
                    // 服务销毁时正常取消：必须继续向上抛出，否则消费者会吞掉取消信号
                    throw e
                } catch (e: Throwable) {
                    // 单个按键任务失败不能让消费者协程退出，否则后续按键/候选点选会永久堆积失效
                    FileLogger.e(TAG, "key job failed, keep consuming", e)
                }
            }
        }
        serviceScope.launch(Dispatchers.Main) {
            uiEventChannel.consumeEach { work -> work() }
        }
    }
    
    internal val mainHandler = Handler(Looper.getMainLooper())
    
    internal val uiState = mutableStateOf(InputUIState())
    /** 悬浮键盘拖到底部"松手切换非悬浮"的提示态：拖动回调边沿写入（进入时震动一次），
     *  松手在 onFloatingKeyboardDragEnd 消费；底部光效（FloatingExitGlow）按它显隐 */
    internal val floatingExitHintState = mutableStateOf(false)
    internal val candidateState = mutableStateOf(CandidateState())
    private val clipboardItemsState = mutableStateOf<List<com.kingzcheung.xime.clipboard.ClipboardItem>>(emptyList())
    private val voiceAmplitudeState = mutableFloatStateOf(0f)
    private val voiceSpectrumState = mutableStateOf(FloatArray(16))
    private val quickSendItemsState = mutableStateOf<List<com.kingzcheung.xime.clipboard.ClipboardItem>>(emptyList())
    internal val recentClipboardCandidatesState = mutableStateOf<List<ClipboardCandidate>>(emptyList())


    private val bottomInsetPxState = mutableStateOf(0)
    /** 左右 inset（px）：手机上键盘内容避让挖孔/横屏导航栏，平板不做避让（候选栏按钮靠边）。 */
    private val horizontalInsetPxState = mutableStateOf(0 to 0)
    /**
     * 宿主承载区（`android.R.id.inputArea`）实测高度 px；0 = 尚未测得。
     *
     * 手机/平板上它等于整屏高度，键盘恒装得下；独立 IME 面板（如 Horizon OS）
     * 只给键盘一段区域，而 `configuration` 上报的屏高是整块虚拟屏，
     * 键盘高度必须按这个实测值夹取（见 [KeyboardHostFit]）。
     */
    private val hostAreaHeightPxState = mutableStateOf(0)
    /** 键盘内容高度（px）。开窗口模糊时窗口高度必须等于它。 */
    private var keyboardContentHeightPx = 0
    /** 已下发的背景模糊半径，避免每帧重复调 Window。 */
    private var appliedBlurRadius = -1
    /** 已下发的玻璃着色，避免每帧重建 drawable。 */
    private var appliedTint = Int.MIN_VALUE
    /** 系统窗口模糊开关监听（Android 12+），销毁时注销。 */
    private var blurEnabledListener: java.util.function.Consumer<Boolean>? = null
    private val hostAreaLayoutListener =
        View.OnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
            val h = bottom - top
            if (h <= 0) return@OnLayoutChangeListener
            // 模糊态窗口高度由内容撑起，inputArea 报的是窗口自身高度，
            // 不是宿主可用高度；若拿它做预算，快捷发送面板会被重复扣一次，键盘塌到 120dp。
            val selfSized = com.kingzcheung.xime.ui.keyboard.KeyboardHostFit.isSelfSizedWindowHeight(
                hostHeightPx = h,
                requestedWindowHeightPx = window.window?.attributes?.height ?: 0,
            )
            if (!selfSized && h != hostAreaHeightPxState.value) {
                hostAreaHeightPxState.value = h
                // 承载区比键盘还小（独立 IME 面板）：上次会话留下的浮动键盘无处安放，
                // 直接退回停靠态，否则用户找不到退出悬浮的入口（入口已隐藏）
                if (uiState.value.isFloatingMode && isHostConstrained()) {
                    schemaController.toggleFloatingMode(false)
                }
            }
        }
    private var hostAreaView: View? = null
    private var hasHardwareKeyboard = false
    /** 物理 Shift 按下到抬起之间是否有其他按键（组合输入大写等），抬起时据此决定是否切换中英文。 */
    private var shiftComboDetected = false
    /** 当前输入框是否受限（密码/终端/NO_SUGGESTIONS，见 EditorInfoClassifier）。
     *  主线程写（onStartInput）、key-processing 线程读（英文联想短路），volatile 保证可见性。 */
    @Volatile
    private var editorRestricted: Boolean = false
    /** 秘密输入框（密码/TYPE_NULL）：英文联想与回删替换的统一禁用线 */
    private var editorSecret: Boolean = false
    /** 密码类输入框标记：主线程写（onStartInput）、key-processing 线程读（禁止持久化污染），volatile 保证可见性。 */
    @Volatile
    internal var editorPassword: Boolean = false

    internal var isTrackingVoiceButtons = false
    internal var voiceRecordingStarted = false
    private var pendingVoiceAction: (() -> Unit)? = null
    internal var composeViewRef: View? = null
    /**
     * 撤销槽：最近一次「上滑清空 / 删除」掉的内容，下滑撤回（undo_clear）时回插。
     * 单槽语义 —— 后一次清空/删除会覆盖前一次（= 撤回最近一次操作）。
     */
    internal var lastClearedText: String = ""
    /**
     * 撤销落点锚：删除会话入账（[finishDeleteSession]）时光标前的文本（窗口读取，
     * 见 [UNDO_TEXT_WINDOW]）。下滑撤回前校验光标前文本未变，避免用户随后打过字 /
     * 移过光标时把旧内容插到错误位置。
     *
     * null = 无锚（清空入账，或读不到输入框文本）→ 不做校验，保持改动前的撤回行为。
     */
    internal var lastUndoAnchorText: String? = null
    /**
     * 删除会话状态（下滑撤回删除，2026-10-02）。
     *
     * 长按连删以 30ms 频率重复派发（KeyButton 长按重复），逐次记账会在热路径上
     * 引入 InputConnection 往返，故只在会话首尾各读一次光标前文本：
     *   · [beginDeleteSession]（删除键按下 / 首次派发退格）：快照光标前文本 +
     *     候选栏模式下的编码串；
     *   · [finishDeleteSession]（下滑撤回请求 / 按了别的键）：两次读取之差即本次
     *     删掉的内容，写入 [lastClearedText]，复用既有 undo_clear 回插通道。
     *
     * 结算**不挂在按键抬起**上：抬手时退格 job 可能仍在 keyJobs 队列里（还没落到
     * 输入框），过早读取会少记内容并让落点锚失配。撤回请求与其它按键都排在退格 job
     * 之后（同一 keyJobs FIFO），读到的是删干净之后的状态。
     */
    private var deleteSessionActive = false
    private var deleteSessionBeforeText = ""
    private var deleteSessionBeforeCode = ""
    /** 累积的 partial commit 段列表（多段选词场景下逐段追加，文本+拼音同源，供调频/回滚） */
    internal val t9PartialSegments = mutableListOf<T9PartialSegment>()
    /**
     * 组合态编码编辑光标（raw input 字符偏移，-1 = 位于末尾/非编辑态）。
     * 仅全键盘（非 T9）使用：滑动移动此位置，退格/字母键在编辑态由宿主直接改
     * 编码串后 setInput 整串重建——librime caret 恒在编码末尾，候选始终针对
     * 整个编码转换，编辑位置只影响插入/删除点。
     * 主线程（滑动）写、key-processing 线程（编辑拦截）读写，人手操作天然串行。
     */
    @Volatile
    internal var editingCaretPos: Int = -1
    /** 编辑态建立时的编码快照：displayCaretOffset 比对检测非编辑路径的编码变化
     *  （Shift+字母清组合、选词、外部清空等），不一致即复位编辑态（失同步自愈）。 */
    @Volatile
    internal var editingCaretInput: String = ""
    /** 键盘回调引用，用于在 RIME selectCandidate 前同步通知 T9 控制器 */
    internal var keyboardCallbacks: KeyboardCallbacks? = null
    internal var isChineseMode = true
    /** 悬浮卡片实测矩形（窗口坐标，px）：FloatingKeyboardContainer 布局后回传，
     *  触摸区（onComputeInsets）的唯一真源；null = 尚未实测（走 FloatingCardGeometry 兜底） */
    internal var floatingCardBounds: FloatingCardGeometry.CardBounds? = null
    /** 悬浮卡片实测高（dp）；0 = 尚未实测（拖动钳制此时用 FloatingCardGeometry 兜底） */
    internal var currentFloatingCardHeightDp: Int = 0
    internal var previousSchemaId: String = ""
    
    internal val calculatorEngine = com.kingzcheung.xime.calculator.CalculatorEngine()

    private val _viewModelStore = ViewModelStore()
    override val viewModelStore: ViewModelStore get() = _viewModelStore

    internal val keyboardViewModel: KeyboardViewModel by lazy {
        ViewModelProvider(
            _viewModelStore,
            androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory(applicationContext as android.app.Application)
        ).get(KeyboardViewModel::class.java)
    }

    /** 候选展开页自动收起：候选与联想均空（编码删空）时收起在位展开页，不留空页。
     *  在状态生产端调用（而非依赖 UI 重组观察）——候选变化时键盘区作用域被设计为跳过重组。 */
    internal fun maybeCollapseCandidatePage() {
        if (!keyboardViewModel.candidatePageExpanded.value) return
        val cs = candidateState.value
        if (cs.candidates.isEmpty() && cs.associationCandidates.isEmpty()) {
            keyboardViewModel.setCandidatePageExpanded(false)
        }
    }

    /** 刷新展开页的跨页全量候选；非展开态清空以省内存。编码变化与展开动作时调用 */
    internal fun refreshExpandedCandidates() {
        if (!keyboardViewModel.candidatePageExpanded.value) {
            if (candidateState.value.expandedCandidates.isNotEmpty()) {
                candidateState.value = candidateState.value.copy(
                    expandedCandidates = emptyList(),
                    expandedActions = emptyList()
                )
            }
            return
        }
        val perfT0 = android.os.SystemClock.elapsedRealtime()
        // 纠错候选由 librime 插件（correction_translator）直接产出并参与引擎排序，
        // 展开页只需拉取引擎的跨页全量候选，不再在 Kotlin 侧合成候选。
        val all = rimeEngine.getAllCandidates().toList()
        candidateState.value = candidateState.value.copy(
            expandedCandidates = all,
            expandedActions = emptyList()
        )
        android.util.Log.d(
            "CandidatePerf",
            "refreshExpandedCandidates: count=${all.size} cost=${android.os.SystemClock.elapsedRealtime() - perfT0}ms"
        )
    }

    /** 硬件键盘在展开态按 DPAD_DOWN/UP：展开页滚动一屏（经事件流驱动 UI） */
    private fun expandedPageScroll(direction: Int) {
        keyboardViewModel.requestExpandedPageScroll(direction)
    }
    
    internal val predictionManager = PredictionManager(
        context = this,
        serviceScope = serviceScope,
        onPredictionResult = { candidates ->
            candidateState.value = candidateState.value.copy(
                associationCandidates = candidates
            )
        },
    )
    
    internal val voiceRecognitionHandler = VoiceRecognitionHandler(
        context = this,
        onStateChanged = { newState -> uiState.value = newState },
        getState = { uiState.value },
        getInputConnection = { currentInputConnection },
        onVoiceComplete = {
            val action = pendingVoiceAction
            pendingVoiceAction = null
            action?.invoke()

            restoreAfterVoiceFinish()
        },
        onAmplitudeChanged = { amplitude ->
            voiceAmplitudeState.floatValue = amplitude
        },
        onSpectrumChanged = { spectrum ->
            voiceSpectrumState.value = spectrum
        },
        onComposingWritten = { markInputBoxComposing() }
    )

    /**
     * 结束语音会话的统一出口：停止预启动并进入收尾——等待引擎最终结果后提交，
     * 超时回退提交部分结果（见 VoiceRecognitionHandler.finishRecognition）。
     * 键盘状态在收尾完成时经 onVoiceComplete → [restoreAfterVoiceFinish] 恢复，
     * 期间语音面板保持"正在识别..."显示，避免用户感知到结果被截断。
     * 幂等：收尾已在进行中时重复调用自动跳过。
     */
    internal fun endVoiceSession() {
        voiceRecognitionHandler.cancelPreStart()
        voiceRecognitionHandler.finishRecognition()
    }

    /**
     * 发送类动作前的语音会话收尾：立即冲刷已识别文本并丢弃迟到结果
     * （见 [VoiceRecognitionHandler.sealPendingForSend]），随后结束会话。
     *
     * 与 [endVoiceSession] 的区别是"不等引擎最终结果"——宿主动作（聊天应用的回车即"发送"）
     * 马上就要执行，等来的最终结果只会落在动作之后，造成输入框内容重复或错位。
     */
    internal fun sealVoiceSessionForSend() {
        voiceRecognitionHandler.sealPendingForSend()
        endVoiceSession()
    }

    /** 语音会话真正完成（最终结果已提交/超时兜底/出错）后恢复键盘状态。幂等。 */
    internal fun restoreAfterVoiceFinish() {
        // 兜底：会话结束的任何路径都确保录音已请求停止（幂等，正常松手路径
        // recordingThread 已置空时直接返回）。UI 状态一旦清零，松手停止链就失效，
        // 这里漏一次 stop 麦克风/引擎连接就会一直后台占用。
        voiceRecognitionHandler.stopRecognition()
        keyboardViewModel.exitVoice()
        isTrackingVoiceButtons = false
        voiceRecordingStarted = false
        voiceAmplitudeState.floatValue = 0f
        uiState.value = uiState.value.copy(
            isVoiceMode = false,
            voiceSticky = false,
            voiceButtonState = VoiceButtonState(),
            voiceRecognitionState = RecognitionState.IDLE,
            voiceRecognizedText = "",
            voiceAmplitude = 0f
        )
    }
    
    private var sharedPrefsListener: android.content.SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var clipboardCollectorJob: kotlinx.coroutines.Job? = null
    private var clipboardEntityJob: Job? = null
    
    internal val feedbackManager = FeedbackManager(this)

    internal val keyRouter = ImeKeyRouter(this)

    internal val sessionController = ImeSessionController(this)

    internal val schemaController = ImeSchemaController(this)

    /** ascii（中/西文）模式唯一控制入口：切换/会话决策/归位均收敛于此 */
    internal val asciiModeController = AsciiModeController(this)

    internal val textCommit = ImeTextCommit(this)
    
    private val inlineSuggestionManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        InlineSuggestionManager(this)
    } else null
    
    private fun loadDarkModePreference() {
        val isLandscape = resources.configuration.screenWidthDp > resources.configuration.screenHeightDp
        val isFloatingMode = SettingsPreferences.isFloatingMode(this, isLandscape)
        val loadedX = SettingsPreferences.getFloatingOffsetX(this, isLandscape)
        val loadedY = SettingsPreferences.getFloatingOffsetY(this, isLandscape)
        val screenW = resources.configuration.screenWidthDp
        val screenH = resources.configuration.screenHeightDp
        val portraitWidth = minOf(screenW, screenH)
        val halfMargin = FloatingCardGeometry.halfMarginDp(screenW, portraitWidth)
        val kbH = SettingsPreferences.getKeyboardHeightDp(this, isLandscape)
        val cappedKbH = kbH.coerceAtMost((screenH * 8) / 10)
        val cardH = FloatingCardGeometry.fallbackCardHeightDp(
            cappedKbH,
            SettingsPreferences.getKeyboardBottomPaddingDp(this),
        )
        val navBarDp = tryGetNavBarHeightDp(this, window.window)
        val minY = if (isFloatingMode) navBarDp else 0
        val effectiveH = if (isFloatingMode) screenH - tryGetStatusBarHeightDp(this, window.window) else screenH
        val maxY = maxOf(minY, effectiveH - cardH - 20)
        val clampedX = loadedX.coerceIn(-halfMargin, halfMargin)
        val clampedY = loadedY.coerceIn(minY, maxY)
        if (clampedX != loadedX || clampedY != loadedY) {
            SettingsPreferences.setFloatingOffsetX(this, clampedX, isLandscape)
            SettingsPreferences.setFloatingOffsetY(this, clampedY, isLandscape)
        }
        // 边距按当前屏宽收紧：横竖屏/折叠屏切换后旧值可能超出上限（键盘会收到负宽）
        val maxMargin = KeyboardResizeBounds.maxHorizontalMarginDp(screenW)
        uiState.value = uiState.value.copy(
            darkMode = SettingsPreferences.getDarkMode(this),
            themeId = SettingsPreferences.getKeyboardTheme(this),
            isSttEnabled = SettingsPreferences.isSttEnabled(this@XimeInputMethodService),
            keyboardHeightDp = SettingsPreferences.getKeyboardHeightDp(this, isLandscape),
            keyboardBottomPaddingDp = SettingsPreferences.getKeyboardBottomPaddingDp(this),
            keyboardFlushBottom = SettingsPreferences.isKeyboardFlushBottom(this),
            keyboardMarginStartDp = SettingsPreferences.getKeyboardMarginStartDp(this).coerceIn(0, maxMargin),
            keyboardMarginEndDp = SettingsPreferences.getKeyboardMarginEndDp(this).coerceIn(0, maxMargin),
            // 调节进行中的预览值同样收紧（旋转/折叠切换后可能超出新屏宽上限）
            resizePreviewMarginStartDp = uiState.value.resizePreviewMarginStartDp.coerceIn(0, maxMargin),
            resizePreviewMarginEndDp = uiState.value.resizePreviewMarginEndDp.coerceIn(0, maxMargin),
            toolbarButtons = SettingsPreferences.getToolbarButtons(this),
            isFloatingMode = isFloatingMode,
            floatingOffsetX = clampedX,
            floatingOffsetY = clampedY,
        )
    }
    
    private fun registerSharedPrefsListener() {
        val prefs = SettingsPreferences.getPrefsPublic(this)
        sharedPrefsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                "dark_mode", "keyboard_theme", "show_bottom_buttons", "keyboard_height_dp", "keyboard_bottom_padding_dp", "keyboard_flush_bottom" -> {
                    loadDarkModePreference()
                    applyWindowBackground()
                }
                "floating_mode", "floating_mode_landscape" -> {
                    loadDarkModePreference()
                    applyWindowBackground()
                }
                "stt_enabled" -> {
                    val sttEnabled = SettingsPreferences.isSttEnabled(this@XimeInputMethodService)
                    uiState.value = uiState.value.copy(isSttEnabled = sttEnabled)
                    // 关闭开关时结束进行中的语音会话
                    if (!sttEnabled && (uiState.value.isVoiceMode || voiceRecordingStarted)) {
                        endVoiceSession()
                    }
                }
                SettingsPreferences.KEY_STT_KEEP_ENGINE_ALIVE -> {
                    // 开启时立即预热模型常驻待命（走 AsrSupport.warmup 注册常驻后端）；
                    // 关闭时不主动销毁，:asr 服务端按同步到的设置恢复空闲回收，
                    // 且下一会话开始时 OfflineAsrBackend 会重新同步设置
                    if (SettingsPreferences.isSttKeepEngineAlive(this@XimeInputMethodService)) {
                        Thread { AsrBackendFactory.warmup(this@XimeInputMethodService) }.start()
                    }
                }
                SettingsPreferences.KEY_SMART_PREDICTION_ENABLED,
                SettingsPreferences.KEY_ASSOCIATION_SOURCE -> onPredictionSettingChanged()
                SettingsPreferences.KEY_CLIPBOARD_SYNC_ENABLED -> updateClipboardSync()
                SettingsPreferences.KEY_CLIPBOARD_SYNC_PLUGIN_ID -> {
                    stopClipboardSync()
                    updateClipboardSync()
                }
                SettingsPreferences.KEY_CLIPBOARD_SYNC_CHANNELS,
                SettingsPreferences.KEY_CLIPBOARD_SYNC_PEERS_REVISION -> {
                    stopClipboardSync()
                    updateClipboardSync()
                }
                SettingsPreferences.KEY_HARDWARE_KEYBOARD_DETECTION_ENABLED -> {
                    hasHardwareKeyboard = SettingsPreferences.isHardwareKeyboardDetectionEnabled(this@XimeInputMethodService) &&
                        resources.configuration.keyboard != android.content.res.Configuration.KEYBOARD_NOKEYS
                    applyCompactMode()
                    applyWindowBackground()
                    updateCursorUpdateMonitoring()
                }
                SettingsPreferences.KEY_KEYBOARD_LAYOUT_MODE -> {
                    serviceScope.launch(Dispatchers.IO) {
                        KeysConfigHelper.loadConfig(this@XimeInputMethodService)
                    }
                }
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(sharedPrefsListener)
    }

    /** 设置驱动：智能联想开启时按来源加载模型/本地词库，关闭时卸载。 */
    private fun onPredictionSettingChanged() {
        val enabled = SettingsPreferences.isSmartPredictionEnabled(this)
        if (enabled) {
            serviceScope.launch(Dispatchers.IO) {
                val ok = com.kingzcheung.xime.association.AssociationManager.initialize(this@XimeInputMethodService)
                if (ok) {
                    com.kingzcheung.xime.association.AssociationManager.onSessionStart(this@XimeInputMethodService)
                }
            }
        } else {
            com.kingzcheung.xime.association.AssociationManager.release()
        }
    }
    
    private fun saveDarkModePreference(mode: Int) {
        SettingsPreferences.setDarkMode(this, mode)
        uiState.value = uiState.value.copy(darkMode = mode)
    }
    
    fun toggleDarkMode() {
        val currentMode = uiState.value.darkMode
        val newMode = when (currentMode) {
            DARK_MODE_LIGHT -> DARK_MODE_DARK
            DARK_MODE_DARK -> DARK_MODE_LIGHT
            else -> { // DARK_MODE_SYSTEM: 切换到当前系统主题的反面
                if (isDarkTheme()) DARK_MODE_LIGHT else DARK_MODE_DARK
            }
        }
        saveDarkModePreference(newMode)
    }
    
    fun isDarkTheme(): Boolean {
        return when (uiState.value.darkMode) {
            DARK_MODE_DARK -> true
            DARK_MODE_SYSTEM -> {
                val nightModeFlags = resources.configuration.uiMode and
                        android.content.res.Configuration.UI_MODE_NIGHT_MASK
                nightModeFlags == android.content.res.Configuration.UI_MODE_NIGHT_YES
            }
            else -> false
        }
    }

    override fun onCreate() {
        super.onCreate()
        // 允许 IME 窗口绘制到摄像头挖孔/刘海区域（横屏时背景覆盖全屏）
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            window.window?.attributes?.layoutInDisplayCutoutMode =
                android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        if (KeyboardGlass.isSupported()) {
            // 省电模式、开发者选项、机型策略都会随时关掉窗口模糊：跟上，别让半透明底压在清晰画面上
            val wm = getSystemService(android.view.WindowManager::class.java)
            val listener = java.util.function.Consumer<Boolean> {
                serviceScope.launch(Dispatchers.Main) { applyGlassWindow() }
            }
            wm?.addCrossWindowBlurEnabledListener(listener)
            blurEnabledListener = listener
        }
        savedStateRegistryController.performRestore(null)
        window.window?.decorView?.setViewTreeLifecycleOwner(this)
        window.window?.decorView?.setViewTreeSavedStateRegistryOwner(this)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        
        
        FileLogger.init(this)
        KeyTapLogger.init(this)
        KeyTapLogger.enabled = SettingsPreferences.isKeyTapLogEnabled(this)
        KeyTapLogger.schemaProvider = { uiState.value.currentSchemaId }
        FileLogger.i(TAG, "XimeInputMethodService created")
        FileLogger.i(
            TAG,
            "Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}), " +
                "screen=${resources.displayMetrics.widthPixels}x${resources.displayMetrics.heightPixels}@${resources.displayMetrics.density}"
        )
        
        feedbackManager.initialize()
        
        loadDarkModePreference()
        registerSharedPrefsListener()
        
        initRimeEngine()
        
        serviceScope.launch(Dispatchers.IO) {
            try {
                initClipboardManager()
                initAssociationEngine()
                initSpeechRecognition()

                withContext(Dispatchers.Main) {
                    FileLogger.i(TAG, "Service initialization completed")
                }
            } catch (e: Exception) {
                FileLogger.e(TAG, "Initialization failed: ${e.message}")
            }
        }
    }
    
    private fun initSpeechRecognition() {
        voiceRecognitionHandler.initialize()
    }
    
    private fun initAssociationEngine() {
        predictionManager.initialize()
    }
    
    
    private fun getPredictionFromPlugin(contextText: String) {
        predictionManager.getPrediction(contextText)
    }
    
    private fun initRimeEngine() {
        Log.d(TAG, "initRimeEngine: Starting initialization...")
        
        // 首次运行必须在组合前装载键盘按键配置，否则 KeyboardLayout 组合时
        // swipeUp/swipeDown 配置尚未就绪，按键符号/手势不显示。
        // 正常进程由 Application 预热，这里通常直接命中已装载状态。
        val configStartAt = android.os.SystemClock.elapsedRealtime()
        if (!KeysConfigHelper.isConfigLoaded()) {
            runBlocking(Dispatchers.IO) {
                KeysConfigHelper.ensureConfigLoaded(this@XimeInputMethodService)
            }
        }
        // 冷启动性能基线：超过 100ms 说明配置解析/资产读取又想主线程要时间了
        val configCost = android.os.SystemClock.elapsedRealtime() - configStartAt
        if (configCost > 100L) {
            FileLogger.w(TAG, "initRimeEngine: keys config load blocked main thread ${configCost}ms")
        }

        // 引擎异步就绪前先以持久化方案填充 UI 状态：键盘首帧事件链（InputSessionStarted/
        // AsciiModeChanged）即携带正确 schemaId 推导布局，避免弹出时先渲染全键盘、
        // 引擎就绪后才切九键/笔画的闪烁。引擎实际方案随后由 updateSchemaName 权威覆盖
        uiState.value = uiState.value.copy(
            currentSchemaId = SettingsPreferences.getCurrentSchema(this)
        )
        
        RimeEngine.setDeploymentCallback { isDeploying, message ->
            serviceScope.launch(Dispatchers.Main) {
                uiState.value = uiState.value.copy(
                    isDeploying = isDeploying,
                    deploymentMessage = message
                )
            }
        }
        
        val initJob = serviceScope.launch(Dispatchers.IO) {
            try {
                notifyDeploymentStatus(true, tr(R.string.s_zhengzaichushihua))
                
                val (userDataDir, sharedDataDir) = RimeConfigHelper.initializeRimeDataAsync(this@XimeInputMethodService)
                
                notifyDeploymentStatus(true, tr(R.string.s_zhengzaijiazaishurufayinqing))
                rimeEngine.initialize(userDataDir, sharedDataDir)

                // 冷启动自检：每进程一次；首次安装/产物缺失时内部自动升级为
                // fullCheck 维护，无改动时按顶层 yaml 的 mtime 立即返回。
                // 只有确实缺产物时才提示“正在编译词库”，避免每次冷启动闪一下遮罩。
                val needsBuild = !RimeConfigHelper.isDeploymentComplete(this@XimeInputMethodService)
                if (needsBuild) {
                    notifyDeploymentStatus(true, tr(R.string.s_zhengzaibianyiciku))
                }
                if (!RimeConfigHelper.ensureDeployment(this@XimeInputMethodService)) {
                    FileLogger.e(TAG, "initRimeEngine: ensureDeployment failed, deployment may not have completed")
                }

                // 部署末尾已重建会话；这里只兜底等待（维护超时/引擎未就绪场景）
                val sessionReady = rimeEngine.ensureSession(180_000L)
                if (sessionReady) {
                    Log.d(TAG, "initRimeEngine: Session ready")
                } else {
                    FileLogger.w(TAG, "initRimeEngine: Session not ready after 180s, continuing in background")
                }
                notifyDeploymentStatus(false, "")

                // 恢复备份时若引擎未就绪，自造词快照只落了盘没合并：此处补做一次
                // （librime 按时间戳合并，不会吃掉本机新词）。失败保留标记，下次引擎就绪再试。
                if (SettingsPreferences.isPendingDictMerge(this@XimeInputMethodService)) {
                    val merged = SyncManager.mergePendingSnapshots(this@XimeInputMethodService)
                    FileLogger.i(
                        TAG,
                        "initRimeEngine: pending 自造词快照合并=${merged.getOrNull() ?: "失败"}"
                    )
                    if (merged.isSuccess) SettingsPreferences.setPendingDictMerge(this@XimeInputMethodService, false)
                }

                val savedSchema = SettingsPreferences.getCurrentSchema(this@XimeInputMethodService)
                val availableSchemas = rimeEngine.getAvailableSchemas()
                val currentSchema = rimeEngine.getCurrentSchema()
                withContext(Dispatchers.Main) {
                    Log.d(TAG, "initRimeEngine: currentSchema=$currentSchema, savedSchema=$savedSchema, availableSchemas=${availableSchemas.joinToString()}")
                    
                    when {
                        isHandwritingSchema(savedSchema) -> {
                            // 手写方案：不要调 rimeEngine.switchSchema（Rime 没有手写引擎），
                            // 也不要覆盖 savedSchema（由 onStartInput 恢复 UI）
                            Log.d(TAG, "initRimeEngine: savedSchema is handwriting, keeping current Rime schema")
                            // UI 布局恢复：冷启动时第一次 onStartInput 先于引擎初始化完成，
                            // RimeEngine.isInitialized()=false 会跳过 handwriting UI 恢复，
                            // 此处必须补切，否则第一次弹出键盘停留在默认全键盘
                            val hwDir = com.kingzcheung.xime.model.ModelStorage.getModelDir(
                                this@XimeInputMethodService, "ochwpro"
                            )
                            com.kingzcheung.xime.model.ModelStorage.migrateLegacyForModel(
                                this@XimeInputMethodService, "ochwpro"
                            )
                            val modelOk = java.io.File(hwDir, com.kingzcheung.xime.model.ModelStorage.HANDWRITING_MODEL_FILE).exists() &&
                                java.io.File(hwDir, "char_index.json").exists()
                            if (modelOk) {
                                val page = keyboardViewModel.page.value
                                val alreadyHandwriting = page is com.kingzcheung.xime.keyboard.KeyboardPage.Main &&
                                    page.type == com.kingzcheung.xime.keyboard.MainType.HANDWRITING
                                if (!alreadyHandwriting) {
                                    keyboardViewModel.switchMain(com.kingzcheung.xime.keyboard.MainType.HANDWRITING)
                                }
                                // 手写模型按"用键盘时加载"管理：不在此预载，
                                // HandwritingKeyboardLayout 创建时（LaunchedEffect）负责加载
                            } else {
                                FileLogger.w(TAG, "initRimeEngine: handwriting model missing, keep full keyboard")
                                android.widget.Toast.makeText(
                                    this@XimeInputMethodService,
                                    tr(R.string.s_qingxianxiazaishouxiemoxing),
                                    android.widget.Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                        savedSchema in availableSchemas -> {
                            // 即使 savedSchema == currentSchema 也要调用 switchSchema，
                            // 因为 nativeCreateSession 后 schema 的 processor/translator 等
                            // 可能未完全初始化，switchSchema 会触发完整的初始化流程
                            Log.d(TAG, "initRimeEngine: Switching to saved schema: $savedSchema")
                            // 大方案 select_schema 会加载词典/表，放到 IO 线程，避免主线程掉帧
                            withContext(Dispatchers.IO) {
                                schemaController.applyPageSizeSetting(savedSchema)
                                rimeEngine.switchSchema(savedSchema)
                            }
                        }
                        SchemaManager.isSchemaCompiled(this@XimeInputMethodService, savedSchema) -> {
                            Log.d(TAG, "initRimeEngine: Schema compiled but not in get_schema_list, switching anyway")
                            withContext(Dispatchers.IO) {
                                schemaController.applyPageSizeSetting(savedSchema)
                                rimeEngine.switchSchema(savedSchema)
                            }
                        }
                        availableSchemas.isNotEmpty() -> {
                            // savedSchema 不可用且未编译，退而求其次用第一个可用方案
                            val fallbackSchema = availableSchemas.first()
                            Log.d(TAG, "initRimeEngine: savedSchema '$savedSchema' not available, falling back to '$fallbackSchema'")
                            withContext(Dispatchers.IO) {
                                schemaController.applyPageSizeSetting(fallbackSchema)
                                rimeEngine.switchSchema(fallbackSchema)
                                SchemeStore.setCurrent(this@XimeInputMethodService, fallbackSchema)
                            }
                        }
                    }
                    
                    sessionController.updateSchemaName()
                    // onStartInput 在部署进行中会跳过 schema 切换与选项恢复，
                    // 部署完成后在 IO 线程补齐方案选项与 ascii 决策，避免主线程调 JNI
                    val editorInfo = currentInputEditorInfo
                    val (startAscii, initSchemaId) = withContext(Dispatchers.IO) {
                        sessionController.restorePersistedSchemaOptions()
                        val ascii = asciiModeController.applyStartDecision(editorInfo)
                        val sid = if (isHandwritingSchema(savedSchema)) {
                            savedSchema
                        } else {
                            rimeEngine.getCurrentSchema().ifBlank { savedSchema }
                        }
                        ascii to sid
                    }
                    if (editorInfo != null && (startAscii != uiState.value.isAsciiMode || startAscii)) {
                        uiState.value = uiState.value.copy(isAsciiMode = startAscii)
                        val forceNumberPanel = EditorInfoClassifier.isNumberEditor(editorInfo) &&
                            SettingsPreferences.isAutoNumberKeyboardEnabled(this@XimeInputMethodService)
                        keyboardViewModel.resetKeyboard(startAscii, initSchemaId, forceNumberPanel)
                    } else if (startAscii != uiState.value.isAsciiMode) {
                        uiState.value = uiState.value.copy(isAsciiMode = startAscii)
                    }
                    updateUI()
                    Log.d(TAG, "initRimeEngine: Rime engine initialized successfully")
                }
            } catch (e: Exception) {
                FileLogger.e(TAG, "initRimeEngine: Failed to initialize Rime engine", e)
                notifyDeploymentStatus(false, tr(R.string.s_chushihuashibai))
            }
        }
        
        // Watchdog: force-clear loading state after 190s
        // withTimeout cannot cancel native JNI calls; if rimeEngine.initialize() hangs
        // in librime, the IO coroutine would block forever. This watchdog ensures the
        // user is never permanently stuck on the loading screen.
        // 首次编译最多等 120s + ensureSession 60s + 10s 缓冲
        serviceScope.launch(Dispatchers.Main) {
            delay(190_000L)
            if (uiState.value.isDeploying) {
                FileLogger.w(TAG, "initRimeEngine: Watchdog triggered - native init appears stuck, forcing loading state cleared")
                uiState.value = uiState.value.copy(
                    isDeploying = false,
                    deploymentMessage = tr(R.string.s_chushihuachaoshi_qingzhongqish_4e17f)
                )
            }
        }
    }
    
    internal fun notifyDeploymentStatus(isDeploying: Boolean, message: String) {
        serviceScope.launch(Dispatchers.Main) {
            uiState.value = uiState.value.copy(
                isDeploying = isDeploying,
                deploymentMessage = message
            )
        }
    }
    
    private fun initClipboardManager() {
        Log.d(TAG, "initClipboardManager: Starting initialization...")
        try {
            clipboardManager = ClipboardManager.getInstance(this)
            clipboardItemsState.value = clipboardManager.clipboardItems.value
            quickSendItemsState.value = clipboardManager.quickSendItems.value

            serviceScope.launch {
                clipboardManager.clipboardItems.collect { items ->
                    clipboardItemsState.value = items
                }
            }
            serviceScope.launch {
                clipboardManager.quickSendItems.collect { items ->
                    quickSendItemsState.value = items
                    // 快捷发送列表变更 → 插件事件（仅投递给 manifest 声明
                    // capabilities.events 含 quick_send_changed 的插件）
                    PluginManager.dispatchEvent(
                        com.kingzcheung.xime.plugin.core.js.PluginEvent(
                            com.kingzcheung.xime.plugin.core.js.PluginEvent.TYPE_QUICK_SEND_CHANGED,
                            mapOf(com.kingzcheung.xime.plugin.core.js.PluginEvent.FIELD_COUNT to items.size)
                        )
                    )
                }
            }
            startClipboardSyncIfEnabled()
            serviceScope.launch {
                PluginManager.pluginInstancesFlow.collect {
                    updateClipboardSync()
                    refreshToolbarPluginButtons()
                    closeToolPanelIfPluginGone()
                }
            }
            Log.d(TAG, "initClipboardManager: Clipboard manager initialized successfully")
        } catch (e: Exception) {
            FileLogger.e(TAG, "initClipboardManager: Failed to initialize clipboard manager", e)
        }
    }

    private fun startClipboardSyncIfEnabled() {
        if (channelJob != null) return
        try {
            if (!SettingsPreferences.isClipboardSyncEnabled(this)) {
                Log.d(TAG, "Clipboard sync disabled in settings")
                return
            }
            val channels = SettingsPreferences.getClipboardSyncChannels(this)
            if (channels.isEmpty()) {
                Log.d(TAG, "未选择同步通道")
                return
            }
            // 有 p2p 通道才需要起节点：插件通道自带 HTTP，与配对无关
            if (channels.contains(ChannelPolicy.CHANNEL_P2P)) {
                P2pSyncController.start(this)
            }
            channelHealth.started(System.currentTimeMillis())
            activeChannel = null
            channelSwitchedAt = 0L
            channelJob = serviceScope.launch {
                while (isActive) {
                    delay(2_000)
                    tickChannels()
                }
            }
            // 首通道不必等第一个 tick：启动即决策，否则前 2 秒是空窗
            tickChannels()
            Log.d(TAG, "Clipboard sync started: channels=$channels")
        } catch (e: Exception) {
            FileLogger.e(TAG, "Failed to start clipboard sync", e)
        }
    }

    /**
     * 按插件 id 建 bridge；不传 id 时用当前偏好的插件。
     *
     * 通道与功能解耦后，插件只是「通道」的一种实现：同一份构造逻辑既要给
     * 「用户只选了一个插件」用，也要给「多通道切换」用。
     */
    private fun createPluginClipboardBridge(pluginId: String? = null): ClipboardSyncBridge? {
        val enabled = ExtensionManager.getEnabledClipboardSyncPlugins(this)
        if (enabled.isEmpty()) return null
        val preferredId = pluginId ?: SettingsPreferences.getClipboardSyncPluginId(this)
        // 与插件管理页共用同一判定规则（ActivePluginSelection），避免"引擎在跑、页面显示未使用"
        val resolvedId = ActivePluginSelection.resolve(preferredId, enabled.map { it.first })
        val selected = enabled.firstOrNull { it.first == resolvedId } ?: enabled.first()
        if (pluginId == null && resolvedId != preferredId) {
            SettingsPreferences.setClipboardSyncPluginId(this, selected.first)
            Log.d(TAG, "Clipboard sync plugin id resolved: '$preferredId' -> '${selected.first}'")
        }
        // 能力声明校验：未声明同步协议的插件不启动（manifest.capabilities.clipboard_sync.protocols）
        val clipboardSyncCapabilities = ExtensionManager.getAllInstalledPlugins()
            .firstOrNull { it.id == selected.first }
            ?.capabilities?.clipboardSync
        if (clipboardSyncCapabilities?.protocols.isNullOrEmpty()) {
            FileLogger.w(TAG, "Clipboard sync plugin ${selected.first} 未声明同步协议，拒绝启动")
            return null
        }
        val syncConfigStore = PluginManager.configStoreFactory
            .create(applicationContext as android.app.Application, selected.first)
        return ClipboardSyncBridge(
            clipboardManager,
            selected.second,
            pluginId = selected.first,
            // 未声明 attachments 的插件自动降级为仅文本同步（图片不推送、远端图片不落盘）
            supportsAttachments = clipboardSyncCapabilities.attachments,
            pullIntervalSeconds = {
                syncConfigStore.get(ClipboardSyncBridge.CONFIG_KEY_PULL_INTERVAL_SECONDS)
            }
        )
    }

    /** 每 2 秒采一次健康度，按通道列表决定是否换通道。 */
    private fun tickChannels() {
        val now = System.currentTimeMillis()
        val channels = SettingsPreferences.getClipboardSyncChannels(this)
        if (channels.isEmpty()) {
            stopClipboardSync()
            return
        }
        // 非 p2p 活跃时 P2P 事件没人消费：主动排空只为刷新连接状态，内容丢弃
        if (activeChannel != ChannelPolicy.CHANNEL_P2P) {
            P2pSyncController.pollRemote()
        }
        channelHealth.note(P2pSyncController.isConnected, now)
        val dwellOk = channelSwitchedAt == 0L ||
            now - channelSwitchedAt >= ChannelPolicy.MIN_DWELL_MS
        val want = ChannelPolicy.decide(channels, activeChannel, channelHealth, dwellOk, now)
        if (want == null || want == activeChannel) return
        val from = activeChannel ?: "无"
        if (switchChannel(want)) {
            channelSwitchedAt = now
            Log.d(TAG, "同步通道 $from → $want")
        } else {
            Log.d(TAG, "同步通道 $from → $want 建立失败，下一轮重试")
        }
    }

    /** 切换通道：释放旧 bridge（杜绝双推）→ 建新的 → 补拉一次并把当前剪贴板补推出去。 */
    private fun switchChannel(channel: String): Boolean {
        p2pPullJob?.cancel()
        p2pPullJob = null
        clipboardSyncBridge?.release()
        clipboardSyncBridge = null

        val bridge = if (channel == ChannelPolicy.CHANNEL_P2P) {
            ClipboardSyncBridge(
                clipboardManager,
                P2pClipboardPlugin(),
                pluginId = P2pSyncController.PLUGIN_ID,
                supportsAttachments = false,
                // 直连没有插件配置：2 秒轮询一次事件队列
                pullIntervalSeconds = { "2" }
            )
        } else {
            createPluginClipboardBridge(channel)
        } ?: return false

        bridge.start()
        clipboardSyncBridge = bridge
        activeChannel = channel
        if (channel == ChannelPolicy.CHANNEL_P2P) startP2pPullLoop()
        // 新通道还没见过当前内容：不补推的话，切换瞬间正在同步的那一条会漏在旧通道上
        bridge.pushCurrent()
        uiState.value = uiState.value.copy(clipboardSyncEnabled = true)
        return true
    }

    private fun stopClipboardSync() {
        channelJob?.cancel()
        channelJob = null
        activeChannel = null
        channelSwitchedAt = 0L
        p2pPullJob?.cancel()
        p2pPullJob = null
        clipboardSyncBridge?.release()
        clipboardSyncBridge = null
        P2pSyncController.stop()
        uiState.value = uiState.value.copy(clipboardSyncEnabled = false)
    }

    private fun startP2pPullLoop() {
        p2pPullJob?.cancel()
        p2pPullJob = serviceScope.launch {
            while (isActive) {
                delay(2_000)
                val bridge = clipboardSyncBridge ?: break
                if (bridge.pluginId != P2pSyncController.PLUGIN_ID) break
                bridge.pullOnce()
            }
        }
    }

    /** 剪贴板同步设置或插件状态变化时调用，按条件动态启停。 */
    private fun updateClipboardSync() {
        if (!::clipboardManager.isInitialized) return
        val enabled = SettingsPreferences.isClipboardSyncEnabled(this)
        val channels = SettingsPreferences.getClipboardSyncChannels(this)
        if (!enabled || channels.isEmpty()) {
            stopClipboardSync()
            return
        }
        // 通道集合变了（勾选/取消、插件装卸）→ 整体重建，避免留下半套状态
        val needRestart = channelJob == null ||
            activeChannel == null ||
            !channels.contains(activeChannel) ||
            (activeChannel != ChannelPolicy.CHANNEL_P2P &&
                ExtensionManager.getEnabledClipboardSyncPlugins(this).none { it.first == activeChannel })
        if (needRestart) {
            stopClipboardSync()
            startClipboardSyncIfEnabled()
        }
    }

    /**
     * 刷新已启用插件声明的工具栏按钮到 uiState（插件启用/加载/卸载变化时调用）。
     * 两层显示控制的第一层：只有启用插件的按钮进入候选池；toolbar_buttons 偏好决定最终显示。
     */
    private fun refreshToolbarPluginButtons() {
        serviceScope.launch(Dispatchers.IO) {
            val buttons = ExtensionManager.getAllInstalledPlugins()
                .filter { SettingsPreferences.isPluginEnabled(this@XimeInputMethodService, it.id) }
                .flatMap { info ->
                    info.toolbarButtons.map { btn ->
                        ToolbarButtonItem.Plugin(
                            id = btn.id,
                            label = btn.label.ifBlank { btn.id },
                            icon = ExtensionManager.extractToolbarButtonIcon(
                                this@XimeInputMethodService, info.id, info, btn.icon
                            ) ?: ExtensionManager.extractPluginManifestIcon(this@XimeInputMethodService, info),
                            pluginId = info.id,
                            action = btn.action,
                        )
                    }
                }
            withContext(Dispatchers.Main) {
                uiState.value = uiState.value.copy(toolbarPluginButtons = buttons)
            }
        }
    }

    /** 面板打开时记录的输入框选区起止（上屏前恢复以替换原选区）。 */
    private var toolPanelSelection: Pair<Int, Int>? = null

    /** 面板生成轮询任务（流式生成期间持续刷新候选）。 */
    private var toolPanelPollJob: Job? = null

    /** 面板 loading 延迟显示任务：快速动作（互换语言等）不闪进度条、面板高度不跳动。 */
    private var toolPanelLoadingJob: Job? = null

    /**
     * 延迟显示面板 loading 指示（标题栏小圈）：阈值内完成的快速动作（本地互换、快速插件）
     * 全程不显示，避免指示器闪烁；慢动作（网络类 onAction / 生成）超时后照常反馈。
     * 面板重开（epoch 递增）后过期自动作废。
     */
    private fun scheduleToolPanelLoading(epoch: Long) {
        toolPanelLoadingJob?.cancel()
        toolPanelLoadingJob = serviceScope.launch {
            delay(TOOL_PANEL_LOADING_SHOW_DELAY_MS)
            if (uiState.value.toolPanelRequestEpoch == epoch && uiState.value.toolPanelVisible) {
                uiState.value = uiState.value.copy(toolPanelLoading = true)
            }
        }
    }

    /**
     * 插件工具栏按钮 action=open_panel 的宿主入口：打开该插件的通用面板。
     * 记录选区、按优先级收集上下文预填、向插件取初始面板状态并渲染。
     */
    internal fun openToolPanel(pluginId: String) {
        if (uiState.value.isFloatingMode ||
            resources.configuration.screenWidthDp > resources.configuration.screenHeightDp
        ) {
            Toast.makeText(this, tr(R.string.s_gongjumianbanbuzhichizaixuanfu_69e6b), Toast.LENGTH_SHORT).show()
            return
        }
        if (uiState.value.showQuickSendForm) {
            uiState.value = uiState.value.copy(
                showQuickSendForm = false,
                quickSendFormFocused = false,
                quickSendCodeFocused = false,
                quickSendEditingItemId = null,
                quickSendEditingItemText = "",
                quickSendEditingItemCode = "",
            )
            QuickSendFormEditTextHolder.editText = null
            QuickSendFormCodeEditTextHolder.editText = null
        }
        // 打开面板前清理宿主输入框残留输入态（未上屏的拼音/英文），
        // 避免旧组合混入面板输入、或面板关闭后覆盖宿主输入框中段文字。
        val pending = candidateState.value
        if (pending.isComposing || pending.inputText.isNotEmpty() || pending.pendingEnglishText.isNotEmpty()) {
            rimeEngine.clearComposition()
            endComposingInputBox()
            candidateState.value = candidateState.value.copy(
                candidates = emptyList(),
                candidateComments = emptyList(),
                associationCandidates = emptyList(),
                pendingEnglishText = "",
                inputText = "",
                candidateActions = emptyList(),
                preeditText = "",
                isComposing = false,
                isShowingRecentClipboard = false,
                hasNextPage = false,
                hasPrevPage = false
            )
        }
        toolPanelSelection = readCurrentSelection()
        // 每次打开都是新会话：清空用户编辑标记，允许宿主回填一次 prefill
        ToolPanelEditTextHolder.userEdited = false
        val contextText = collectToolPanelContext()
        val pluginName = ExtensionManager.getAllInstalledPlugins()
            .firstOrNull { it.id == pluginId }?.name ?: pluginId
        val display = ExtensionManager.getAllInstalledPlugins()
            .firstOrNull { it.id == pluginId }?.capabilities?.tool?.display
        val epoch = uiState.value.toolPanelRequestEpoch + 1
        uiState.value = uiState.value.copy(
            toolPanelVisible = true,
            toolPanelInputFocused = display != ToolResult.PASSIVE,
            toolPanelPluginId = pluginId,
            toolPanelTitle = pluginName,
            toolPanelPrefillText = contextText,
            toolPanelItems = emptyList(),
            toolPanelDisplay = display?.name,
            toolPanelUiNodes = null,
            toolPanelLoading = false,
            toolPanelRequestEpoch = epoch,
            enterKeyText = if (display == ToolResult.PASSIVE) tr(R.string.s_fasong) else tr(R.string.s_shengcheng),
        )
        scheduleToolPanelLoading(epoch)
        serviceScope.launch(Dispatchers.IO) {
            // runCatching：插件异常（超时/中毒/网络失败）时不卡 loading，面板恢复可交互
            val state = runCatching {
                (ExtensionManager.getPluginById(pluginId) as? ToolPlugin)
                    ?.getPanelState(contextText)
            }.getOrNull()
            // inputText 契约：插件未返回 = 沿用上下文（适配器已解析）；
            // 返回空串 = 插件明确要求空输入框（如翻译插件拒绝剪贴板预填）
            val prefill = state?.inputText ?: contextText
            withContext(Dispatchers.Main) {
                if (uiState.value.toolPanelRequestEpoch != epoch || !uiState.value.toolPanelVisible) {
                    return@withContext
                }
                toolPanelLoadingJob?.cancel()
                uiState.value = uiState.value.copy(
                    toolPanelPrefillText = prefill,
                    toolPanelItems = state?.items ?: emptyList(),
                    toolPanelUiNodes = state?.ui,
                    toolPanelLoading = false,
                )
            }
        }
        if (display == ToolResult.PASSIVE) {
            // 纯展示面板与表情/符号同级：Overlay 全屏覆盖键盘，不撑高候选栏上方区域
            keyboardViewModel.showOverlay(OverlayRoute.ToolPanel)
        }
    }

    /**
     * 面板 action（InfoPanel 按钮 / direct 控件行按钮，如互换语言）：通知插件后单次重拉
     * getPanelState 刷新 ui 节点（action 改变数据后面板立即反映）。
     * 先置 loading 再执行：同步生成（插件 onPanelAction 阻塞返回）期间面板显示加载态。
     * 上下文与打开面板/生成时同口径（最近一次 prefill），避免 ai-reply 这类
     * "inputText 变化即重置缓存"的插件在按钮动作后被空上下文清状态。
     */
    internal fun dispatchToolPanelAction(actionId: String) {
        val pluginId = uiState.value.toolPanelPluginId
        val epoch = uiState.value.toolPanelRequestEpoch
        val contextText = uiState.value.toolPanelPrefillText
        // 延迟显示 loading：本地快动作（如互换语言）不闪指示器
        scheduleToolPanelLoading(epoch)
        serviceScope.launch(Dispatchers.IO) {
            val plugin = ExtensionManager.getPluginById(pluginId) as? ToolPlugin ?: return@launch
            // runCatching：插件异常（超时/中毒）时不卡 loading，面板恢复可交互
            val state = runCatching {
                plugin.onPanelInput("", contextText)
                plugin.onPanelAction(actionId)
                plugin.getPanelState(contextText)
            }.getOrNull()
            toolPanelLoadingJob?.cancel()
            withContext(Dispatchers.Main) {
                if (uiState.value.toolPanelRequestEpoch == epoch && uiState.value.toolPanelVisible) {
                    uiState.value = uiState.value.copy(
                        toolPanelUiNodes = state?.ui,
                        toolPanelItems = state?.items ?: uiState.value.toolPanelItems,
                        toolPanelLoading = state?.loading ?: false,
                    )
                }
            }
        }
    }

    /**
     * 控件行字段变更（文本输入/下拉选择）：实时通知插件（key = ui 节点 key）。
     * 插件自行保存状态，宿主不代存；UI 同步返回，插件侧由 JsScriptRuntime 全量捕获异常。
     */
    internal fun onToolPanelFieldInput(key: String, value: String) {
        val pluginId = uiState.value.toolPanelPluginId
        serviceScope.launch(Dispatchers.IO) {
            runCatching {
                (ExtensionManager.getPluginById(pluginId) as? ToolPlugin)?.onPanelInput(key, value)
            }
        }
    }

    internal fun closeToolPanel() {        toolPanelSelection = null
        stopToolPanelPoll()
        // 面板相关 Overlay 页面（ToolPanel 纯展示页）开着时联动关闭
        val page = keyboardViewModel.page.value
        if (page is com.kingzcheung.xime.keyboard.KeyboardPage.Overlay &&
            page.route == OverlayRoute.ToolPanel
        ) {
            keyboardViewModel.closeOverlay()
        }
        uiState.value = uiState.value.copy(
            toolPanelVisible = false,
            toolPanelInputFocused = false,
            toolPanelPluginId = "",
            toolPanelTitle = "",
            toolPanelPrefillText = "",
            toolPanelItems = emptyList(),
            toolPanelDisplay = null,
            toolPanelUiNodes = null,
            toolPanelLoading = false,
            enterKeyText = tr(R.string.s_fasong),
        )
        ToolPanelEditTextHolder.editText = null
        ToolPanelEditTextHolder.main = null
        ToolPanelEditTextHolder.userEdited = false
        toolPanelLoadingJob?.cancel()
    }

    /**
     * 面板候选条目上屏：有选区时先恢复选区再提交（替换原选区），无选区时光标处追加。
     * 直接经 InputConnection 提交，不走 commitText 重定向（避免注入回面板输入框）。
     */
    internal fun commitToolPanelItem(text: String) {
        val pluginId = uiState.value.toolPanelPluginId
        val itemId = uiState.value.toolPanelItems.firstOrNull { it.text == text }?.id ?: text
        serviceScope.launch(Dispatchers.IO) {
            (ExtensionManager.getPluginById(pluginId) as? ToolPlugin)?.onPanelItemClick(itemId)
        }
        val ic = currentInputConnection ?: return
        toolPanelSelection?.let { (start, end) ->
            runCatching { ic.setSelection(start, end) }
        }
        ic.commitText(text, 1)
        if (isChineseMode) {
            predictionManager.appendCommittedText(text)
            predictionManager.recordInput(text)
        }
        closeToolPanel()
    }

    /**
     * 面板触发生成：通知插件输入变化并触发 generate，异步轮询取回最新面板状态。
     * 同步生成（智能回复）阻塞返回后一次取回；流式生成（帮写）期间插件 loading=true，
     * 宿主持续轮询刷新，直到 loading 结束或面板关闭。
     * 代际号防旧结果回填：新请求/重开会递增 epoch，旧结果回来时检测到已过期则丢弃。
     */
    internal fun triggerToolPanelGenerate() {
        val pluginId = uiState.value.toolPanelPluginId
        // passive 纯展示面板：无生成语义，enter 不触发（数据由事件驱动 + InfoPanel 点击 action 刷新）
        if (uiState.value.toolPanelDisplay == ToolResult.PASSIVE.name) {
            return
        }
        // 使用前授权检测：插件有未授权网络域名时先引导授权，不发起请求
        if (!com.kingzcheung.xime.plugin.PluginNetworkAuthHelper.ensureAuthorized(this, pluginId)) {
            return
        }
        // 生成取词固定读主输入框（控件行字段聚焦时按键路由指向字段本身，不影响生成上下文）
        val inputText = ToolPanelEditTextHolder.main?.text?.toString() ?: ""
        // 捕获当前代际号（openToolPanel 时递增）。轮询期间持续对比：
        // 面板被重新打开（epoch 递增）即视为过期，丢弃本轮结果。
        val epoch = uiState.value.toolPanelRequestEpoch
        val epochStartTime = System.currentTimeMillis()
        toolPanelPollJob?.cancel()
        toolPanelPollJob = serviceScope.launch(Dispatchers.IO) {
            val plugin = ExtensionManager.getPluginById(pluginId) as? ToolPlugin
            plugin?.onPanelInput("", inputText)
            plugin?.onPanelAction("generate")
            while (uiState.value.toolPanelVisible) {
                val state = plugin?.getPanelState(inputText) ?: break
                val items = state.items
                val loading = state.loading
                withContext(Dispatchers.Main) {
                    if (uiState.value.toolPanelRequestEpoch == epoch) {
                        // 轮询接管 loading（插件报告），取消尚未触发的延迟显示
                        toolPanelLoadingJob?.cancel()
                        uiState.value = uiState.value.copy(
                            toolPanelItems = items,
                            toolPanelLoading = loading,
                        )
                    }
                }
                if (!loading) break
                delay(200)
            }
            // 结果交互：生成结束后按结果显示方式决策——
            //   display=DIRECT → 直接上屏替换选区并关闭面板（AI 翻译/帮写等单结果场景，无需点击）
            //   display=PASSIVE → 面板本身全屏展示 items（InfoPanel 点选上屏），无需分派
            //   display=null（未声明）→ 直接上屏（旧行为为按数量兜底开页面，页面已并入 passive 面板）
            //   空结果 → 保持面板（用户可重新生成）
            withContext(Dispatchers.Main) {
                if (uiState.value.toolPanelVisible) {
                    val items = uiState.value.toolPanelItems
                    when {
                        items.isEmpty() -> {
                            // 空结果：静默失败。原因已记录到 PluginErrorLog
                            // （插件中心错误弹窗 / 设置→日志查看器可查看），不打断用户。
                            com.kingzcheung.xime.plugin.core.security.PluginErrorLog
                                .getLastError(pluginId)
                                ?.let { lastError ->
                                    FileLogger.w(
                                        TAG,
                                        "tool panel generate empty result, plugin error: ${
                                            com.kingzcheung.xime.plugin.core.security.PluginErrorLog
                                                .userMessage(lastError)
                                        } ${lastError.message}"
                                    )
                                }
                        }
                        else -> commitToolPanelItem(items[0].text)
                    }
                }
            }
        }
    }

    private fun stopToolPanelPoll() {
        toolPanelPollJob?.cancel()
        toolPanelPollJob = null
    }

    /**
     * 面板所属插件被禁用/卸载时自动关闭面板（工具栏按钮候选池同步移除，
     * toolbar_buttons 偏好中残留 id 匹配不到自然不显示，无需清理偏好）。
     */
    private fun closeToolPanelIfPluginGone() {
        val state = uiState.value
        if (!state.toolPanelVisible) return
        val pluginId = state.toolPanelPluginId
        if (pluginId.isBlank()) return
        val stillEnabled = ExtensionManager.getAllInstalledPlugins().any {
            it.id == pluginId && SettingsPreferences.isPluginEnabled(this, it.id)
        }
        if (!stillEnabled) {
            closeToolPanel()
        }
    }

    /** 读取当前输入框选区（起止不等时返回，供上屏替换原选区）。 */
    private fun readCurrentSelection(): Pair<Int, Int>? {
        val ic = currentInputConnection ?: return null
        return runCatching {
            val req = android.view.inputmethod.ExtractedTextRequest()
            val extracted = ic.getExtractedText(req, 0)
            if (extracted != null && extracted.selectionStart >= 0 && extracted.selectionEnd > extracted.selectionStart) {
                Pair(extracted.selectionStart, extracted.selectionEnd)
            } else null
        }.getOrNull()
    }

    /** 收集面板上下文：仅选中文本；未选中时返回空串（不预填输入框全文/剪贴板，待用户自行输入）。 */
    /**
     * 工具面板上下文收集（选区 > 输入框选区 > 剪贴板）：
     * 对方消息通常来自聊天 App 复制而非输入框选区，剪贴板兜底是 AI 回复等
     * 插件拿到上下文的关键路径（插件契约见 plugins/ai-reply/main.ts）。
     */
    private fun collectToolPanelContext(): String {
        val ic = currentInputConnection
        if (ic != null) {
            runCatching {
                val sel = ic.getSelectedText(0)?.toString()
                if (!sel.isNullOrBlank()) return sel
            }
            runCatching {
                val req = android.view.inputmethod.ExtractedTextRequest()
                val extracted = ic.getExtractedText(req, 0)
                if (extracted != null && extracted.selectionStart >= 0 && extracted.selectionEnd > extracted.selectionStart) {
                    val t = extracted.text?.toString()
                    if (t != null) {
                        val s = extracted.selectionStart.coerceIn(0, t.length)
                        val e = extracted.selectionEnd.coerceIn(s, t.length)
                        if (e > s) return t.substring(s, e)
                    }
                }
            }
        }
        // 剪贴板兜底：无选区/无输入连接时取系统剪贴板
        runCatching {
            if (::clipboardManager.isInitialized) {
                clipboardManager.getCurrentClipboardText()?.takeIf { it.isNotBlank() }?.let { return it }
            }
        }
        return ""
    }

    private fun ensureClipboardManagerInitialized() {
        if (!::clipboardManager.isInitialized) {
            Log.d(TAG, "ensureClipboardManagerInitialized: Initializing clipboard manager synchronously")
            try {
                clipboardManager = ClipboardManager.getInstance(this)
                clipboardItemsState.value = clipboardManager.clipboardItems.value
                quickSendItemsState.value = clipboardManager.quickSendItems.value
                Log.d(TAG, "ensureClipboardManagerInitialized: Clipboard manager initialized")
            } catch (e: Exception) {
                FileLogger.e(TAG, "ensureClipboardManagerInitialized: Failed to initialize clipboard manager", e)
            }
        }
    }

    override fun onCreateInputView(): View {
        keyboardContainer = VoiceKeyboardContainer(
            context = this,
            uiStateProvider = { uiState.value },
            onUiStateChanged = { newState -> uiState.value = newState },
            onPerformVibration = { view -> feedbackManager.hapticFeedback(view) },
            onPerformUndo = { pendingVoiceAction = { textCommit.performUndo() } },
            onPerformSearch = { pendingVoiceAction = { textCommit.performSearch() } },
            onStopRecognition = {
                endVoiceSession()
            },
            isRecording = { voiceRecordingStarted },
            setRecording = { voiceRecordingStarted = it },
            onVoiceDismiss = {
                val action = pendingVoiceAction
                pendingVoiceAction = null
                // 滑到左/右按钮抬手＝撤销/发送：动作执行前先封口。
                // 动作=发送时收尾等待中的最终结果会落在发送之后（内容重复/错位）；
                // 动作=撤销时也需先冲刷，撤销按"已上屏文本"计数才准。
                if (action != null) voiceRecognitionHandler.sealPendingForSend()
                action?.invoke()
                endVoiceSession()
            },
            onHeightApplied = { px ->
                keyboardContentHeightPx = px
                applyKeyboardWindowHeight(
                    KeyboardGlass.isBlurActive(this) &&
                        !uiState.value.isFloatingMode && !uiState.value.isCompact
                )
            },
            onTouchCancel = {
                uiState.value = uiState.value.copy(
                    swipeCancelEpoch = uiState.value.swipeCancelEpoch + 1
                )
            }
        )
        // 编码气泡绘制在候选栏上方（栏外，drawBehind 负坐标）：insets 重构后容器
        // 物理高度 = Compose 内容总高（gravity BOTTOM），候选栏紧贴容器顶边，
        // 气泡落在容器顶边之外——关闭容器裁剪，气泡才能画进 inputArea 的空白区。
        // 仅影响越界绘制裁剪，不触碰容器高度/insets 计算路径。
        keyboardContainer.clipChildren = false

        bottomInsetPxState.value = getActiveBottomInsetPx(window.window)
        horizontalInsetPxState.value = getActiveHorizontalInsetsPx(window.window)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            keyboardContainer.setOnApplyWindowInsetsListener { v, insets ->
                val px = extractBottomInset(insets)
                if (px != bottomInsetPxState.value) {
                    bottomInsetPxState.value = px
                }
                val h = extractHorizontalInsets(insets)
                if (h != horizontalInsetPxState.value) {
                    horizontalInsetPxState.value = h
                }
                v.onApplyWindowInsets(insets)
            }
        }
        
        val composeView = ComposeView(localizedContext()).apply {
            isFocusable = true
            isFocusableInTouchMode = true
            composeViewRef = this
            // 键盘调节的半透明遮罩要画到 composeView 顶边之外（键盘上方的应用区域）：
            // ComposeView 默认 clipChildren=true 会把越界内容裁掉，这里必须关闭
            clipChildren = false
            setContent {
                val cand = candidateState.value
                val state = uiState.value
                val page by keyboardViewModel.page.collectAsState(com.kingzcheung.xime.keyboard.KeyboardPage.Main(com.kingzcheung.xime.keyboard.MainType.FULL))
                val isHandwritingMode = (page as? com.kingzcheung.xime.keyboard.KeyboardPage.Main)?.type == com.kingzcheung.xime.keyboard.MainType.HANDWRITING
                val isDarkTheme = isDarkTheme()
                val screenHeightDp = resources.configuration.screenHeightDp
                val physicalScreenDp = (resources.displayMetrics.heightPixels / resources.displayMetrics.density).roundToInt()
                val statusBarHeightDp = tryGetStatusBarHeightDp(this@XimeInputMethodService, window.window)
                val navBarHeightDp = tryGetNavBarHeightDp(this@XimeInputMethodService, window.window)
                val visibleNavBarHeightDp = tryGetVisibleNavBarHeightDp(this@XimeInputMethodService, window.window)
                // 用物理屏幕高度减去状态栏，保证不同 Android 版本一致
                val effectiveScreenH = if (state.isFloatingMode) physicalScreenDp - statusBarHeightDp else screenHeightDp
                val windowVisibleHeightDp = effectiveScreenH
                val navBarAlreadyExcluded = (physicalScreenDp - screenHeightDp) >= (navBarHeightDp + statusBarHeightDp - 3)
                val floatingMinY = if (navBarAlreadyExcluded) 0 else visibleNavBarHeightDp

                val screenWidthDp = resources.configuration.screenWidthDp
                val screenIsLandscape = screenWidthDp > screenHeightDp
                val portraitScreenHeightDp = if (screenIsLandscape) screenWidthDp else screenHeightDp
                val isLandscape = !state.isFloatingMode && screenIsLandscape
                val orientationHeight = if (state.isFloatingMode) {
                    val prefs = SettingsPreferences.getPrefsPublic(this@XimeInputMethodService)
                    val storedPortrait = prefs.getInt("keyboard_height_dp", -1)
                    if (storedPortrait > 0) storedPortrait else {
                        val storedLandscape = prefs.getInt("keyboard_height_dp_landscape", -1)
                        if (storedLandscape > 0) storedLandscape else portraitScreenHeightDp * SettingsPreferences.DEFAULT_KEYBOARD_HEIGHT_PERCENT / 100
                    }
                } else {
                    SettingsPreferences.getKeyboardHeightDp(this@XimeInputMethodService, screenIsLandscape)
                }
                val displayHeight = orientationHeight.coerceAtMost((if (state.isFloatingMode) portraitScreenHeightDp else screenHeightDp) * 8 / 10)
                val keyboardHeight = if (state.showKeyboardResize) {
                    if (screenIsLandscape) (screenHeightDp * 7) / 10 else displayHeight.coerceAtLeast(screenHeightDp / 2)
                } else if (isHandwritingMode) {
                    screenHeightDp / 2
                } else {
                    displayHeight
                }
                val floatScale = if (state.isFloatingMode) FloatingCardGeometry.CARD_SCALE else 1f
                val floatingDragBarHeight = if (state.isFloatingMode) FloatingCardGeometry.DRAG_BAR_HEIGHT_DP else 0

                val density = LocalDensity.current
                // 统一使用 View 层多类型检测的 insets，避免 Compose
                // navigationBars 恒为手势条高度导致与系统栏（三键导航）差异被抹平。
                val activeBottomPx = bottomInsetPxState.value
                val rawDp = if (activeBottomPx > 0) {
                    with(density) { activeBottomPx.toDp().value.toInt() }
                } else 0
                // 底部留白整体缩减量（dp）：让键盘比系统导航栏实际高度再低一点，
                // 键盘背景已 edge-to-edge 延伸到系统栏后，留白可小于系统栏高度。
                // 横屏手势区 inset 更大（约 32dp vs 竖屏 16dp），固定减 8 会留下过厚的
                // 底条（24dp，为竖屏 3 倍）；横屏多减一档到 16dp，仍足以盖住手势条。
                val bottomInsetShrinkDp = if (isLandscape) 16 else 8
                // 标准（三键）导航栏 inset 明显大于手势条，额外多减一点，
                // 让标准模式高度更接近抬高模式，但保留可辨识的差异。
                val extraShrinkDp = if (rawDp >= 120) 8 else 0
                val bottomSpaceDp = if (rawDp > 0) (rawDp - bottomInsetShrinkDp - extraShrinkDp).coerceAtLeast(0) else 0
                // 兜底仅用于彻底检测不到任何底部 inset 的场景（全屏沉浸），
                // 不再把已有差异（标准 44dp / 手势 16dp）强行垫平。
                val minBottomDp = 18
                // 贴底开关：导航栏/手势条隐藏时，系统 inset 仍可能回退出安全留白，
                // 导致键面离屏幕底边偏高。开启后按 0 处理，键面落到屏幕底边。
                val activeBottomDp = if (state.keyboardFlushBottom) 0
                    else if (bottomSpaceDp == 0) minBottomDp else bottomSpaceDp
                val navBarDp = activeBottomDp.dp
                val hasNavBar = navBarDp > 0.dp
                // 左右边衬区：手机上键盘内容（候选栏 logo/收起按钮与按键区）避让挖孔/横屏导航栏；
                // 平板不避让（候选栏 logo/收起按钮靠边，见 CandidateBar）；浮动键盘可拖动，同样不避让。
                val isTabletDevice = com.kingzcheung.xime.ui.isTablet()
                val horizontalInsetDp = with(density) {
                    horizontalInsetPxState.value.first.toDp() to horizontalInsetPxState.value.second.toDp()
                }

                // 快捷发送 / 工具面板为"键盘上方的撑高面板"：显示时键盘总高增加面板高度（面板在键盘上方，
                // 不遮键盘按键），同时容器物理高度同步变大（updateHeight）→ IME insets 由系统确定性重算，
                // 关闭后容器还原，彻底避免 insets 残留与白色区域。
                // Overlay 页面（menubar/剪贴板/emoji 等）全屏覆盖键盘内容区：激活期间撑高面板
                // 不参与计算，否则 Overlay 页面会带上表单/工具面板的额外高度（容器整体被撑高）。
                val isOverlayPage = page is com.kingzcheung.xime.keyboard.KeyboardPage.Overlay
                // 键盘本体期望高度 / 底部固定占用（先算出来，撑高面板要按"剩下的空间"定高）
                val requestedKeyboardHeight = (keyboardHeight * floatScale).toInt()
                val reservedContentDp = state.keyboardBottomPaddingDp + activeBottomDp + floatingDragBarHeight
                // 宿主可用预算：自撑窗口（模糊态把窗口压到内容高度）时 inputArea 报的是我们
                // 自己的高度，不能当预算，改用"屏高 - 状态栏"（旋转时 configuration 自动更新）；
                // 独立 IME 面板下窗口是 MATCH_PARENT，实测值才是真的承载区。
                val windowHeightIsSelfSet = (window.window?.attributes?.height ?: 0) > 0
                val hostAvailableDp = if (windowHeightIsSelfSet) {
                    (screenHeightDp - statusBarHeightDp).coerceAtLeast(0)
                } else {
                    with(density) { hostAreaHeightPxState.value.toDp().value.toInt() }
                }
                // 键盘永不被面板压缩：两个撑高面板共享「键盘装下之后的剩余空间」，没有下限，
                // 极端情况下矮到不可用也不从键盘借高度（预算恒 ≥ 键盘期望 → 键盘不被夹取）。
                val panelBudgetDp = if (hostAvailableDp <= 0) Int.MAX_VALUE
                else (hostAvailableDp - reservedContentDp - requestedKeyboardHeight).coerceAtLeast(0)
                val quickSendFormHeightDp = if (state.showQuickSendForm) {
                    KeyboardHostFit.fitOverlayPanelHeightDp(
                        preferredDp = KeyboardHostFit.QUICK_SEND_FORM_HEIGHT_DP,
                        hostHeightDp = hostAvailableDp,
                        requestedKeyboardDp = requestedKeyboardHeight,
                        reservedDp = reservedContentDp,
                    )
                } else {
                    KeyboardHostFit.QUICK_SEND_FORM_HEIGHT_DP
                }
                val quickSendFormExtra = if (state.showQuickSendForm && !isOverlayPage) quickSendFormHeightDp else 0
                // 需与 ToolPanel 渲染高度一致（同一份高度传给渲染），否则容器比面板多/少一截。
                // PASSIVE 纯展示面板走 Overlay 全屏覆盖（键盘窗口内容区），不撑高。
                val toolPanelHeightStillAllowedDp =
                    if (panelBudgetDp == Int.MAX_VALUE) Int.MAX_VALUE
                    else (panelBudgetDp - quickSendFormExtra).coerceAtLeast(0)
                val toolPanelExtra = if (state.toolPanelVisible &&
                    state.toolPanelDisplay != "PASSIVE" &&
                    !isOverlayPage
                ) {
                    minOf(
                        com.kingzcheung.xime.ui.keyboard.toolPanelHeightDp(
                            hasControls = !state.toolPanelUiNodes.isNullOrEmpty(),
                        ),
                        toolPanelHeightStillAllowedDp,
                    )
                } else 0
                val overlayPanelExtra = quickSendFormExtra + toolPanelExtra

                // 键盘内容高度 = 期望值 ∩ 宿主承载区预算。
                // 独立 IME 面板（如 Horizon OS 悬浮面板）只给键盘一段区域，而 configuration
                // 上报的屏高是整块虚拟屏：按屏高百分比算出的高度会超出承载区，容器贴底后
                // 顶边落到窗口外，只剩最后两行可见。手机/平板承载区 = 整屏，期望高度恒小于
                // 预算 → 结果与改动前完全一致。
                // 浮动键盘有自己的卡片几何与拖动语义，调节预览由用户显式指定高度，两者不夹取。
                val hostConstrained = isHostConstrained()
                val effectiveKeyboardHeight = if (state.isFloatingMode || state.showKeyboardResize) {
                    requestedKeyboardHeight
                } else {
                    KeyboardHostFit.fitContentHeightDp(
                        requestedDp = requestedKeyboardHeight,
                        hostHeightDp = hostAvailableDp,
                        reservedDp = reservedContentDp,
                        extraPanelDp = overlayPanelExtra,
                    )
                }
                val floatingCardContentHeight = effectiveKeyboardHeight + floatingDragBarHeight
                // 仅夹取生效时打一行，便于无真机的验证（"是否真的被承载区收缩了"）
                LaunchedEffect(hostAvailableDp, effectiveKeyboardHeight) {
                    if (effectiveKeyboardHeight < requestedKeyboardHeight) {
                        Log.i(
                            "XimeImeGeometry",
                            "host=${hostAvailableDp}dp requested=${requestedKeyboardHeight}dp -> ${effectiveKeyboardHeight}dp"
                        )
                    }
                }
                // 兜底：承载区受限时调节页的确定/取消按钮会落到可见区外（关不掉），强制退出
                LaunchedEffect(hostConstrained) {
                    if (hostConstrained && uiState.value.showKeyboardResize) {
                        uiState.value = uiState.value.copy(showKeyboardResize = false)
                    }
                }

                XimeTheme(darkTheme = isDarkTheme, themeId = state.themeId) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        // Sync FrameLayout height with Compose content height
                        val contentHeight = if (state.showKeyboardResize) state.resizePreviewHeightDp else floatingCardContentHeight + overlayPanelExtra
                        val totalDp = if (state.isCompact || state.isFloatingMode) effectiveScreenH
                            else contentHeight + state.keyboardBottomPaddingDp + activeBottomDp
                        SideEffect {
                            // 容器物理高度 = Compose 内容总高（含底部留白），全模式统一。
                            // 容器高度变化 → View 层 relayout → traversal → onComputeInsets
                            // 自动以新高度重算并上报（ViewRootImpl 每次 traversal 都 dispatch
                            // OnComputeInternalInsetsListener，值变化即 setInsets），
                            // 无需 +1dp hack 强制造型变化。
                            // 悬浮模式不在此写卡片高：卡片矩形以 onCardPositioned 实测为唯一
                            // 真源，公式兜底收敛在 FloatingCardGeometry——此前实测值与公式值
                            // 双写同一字段，静止时公式值（偏高约 80–100dp）会覆盖实测值，
                            // 导致触摸区吞掉卡片上方点击、再次拖动时钳制跳位。
                            keyboardContainer.updateHeight(totalDp)
                        }
                        val kbColors = KeysConfigHelper.getKeyboardColors()
                        val longToColor: (Long) -> androidx.compose.ui.graphics.Color = { if (it == 0L)  { androidx.compose.ui.graphics.Color(0xE61E1E1E) } else if (it > 0xFFFFFF) { androidx.compose.ui.graphics.Color(it) } else { androidx.compose.ui.graphics.Color(0xFF000000 or it) } }
                        val isDark = isDarkTheme
                        val cardBg = if (isDark) longToColor(com.kingzcheung.xime.settings.KeyboardColorsConfig.FALLBACK_BG_DARK) else longToColor(com.kingzcheung.xime.settings.KeyboardColorsConfig.FALLBACK_BG_LIGHT)
                        val candidateTextCol = com.kingzcheung.xime.ui.theme.KeyboardThemes.getCandidateTextColorOverride(state.themeId, isDark)
                            ?: if (isDark) longToColor(kbColors.candidateTextColorDark) else longToColor(kbColors.candidateTextColor)
                        val accentCol = com.kingzcheung.xime.ui.theme.KeyboardThemes.getAccentColor(state.themeId, isDark)
                        val selectedTextCol = com.kingzcheung.xime.ui.theme.KeyboardThemes.getCandidateSelectedTextColor(state.themeId, isDark)
                        val keyboardBgColor = cardBg
                        val rootTheme = com.kingzcheung.xime.ui.theme.KeyboardThemes.getThemeById(state.themeId)
                        // 紧凑/浮空候选栏：显式配置了候选栏底色时覆盖卡片底色，未配置时保持原 cardBg
                        val compactCandBg = com.kingzcheung.xime.ui.theme.KeyboardThemes
                            .getCandidateBarBackgroundColor(state.themeId, isDark)
                            .takeIf { it.alpha > 0f } ?: cardBg
                        if (state.isCompact && (cand.candidates.isNotEmpty() || cand.isShowingRecentClipboard || cand.inputText.isNotEmpty())) {
                            HardwareKeyboardCandidateBar(
                                inputText = cand.inputText,
                                preeditText = cand.preeditText,
                                // 紧凑/浮空候选栏只渲染文本：图片位替换为「图片」标签，
                                // 长度与顺序不变（点选索引仍与 recentClipboardCandidatesState 对齐）
                                candidates = cand.candidates.mapIndexed { i, text ->
                                    if (cand.isShowingRecentClipboard &&
                                        recentClipboardCandidatesState.value.getOrNull(i)?.isImage == true
                                    ) {
                                        tr(R.string.s_tupian_2)
                                    } else {
                                        text
                                    }
                                },
                                hasNextPage = cand.hasNextPage,
                                hasPrevPage = cand.hasPrevPage,
                                cursorX = state.cursorX,
                                cursorY = state.cursorY,
                                cursorVisible = state.cursorVisible,
                                highlightIndex = highlightIndex.intValue,
                                cardBackgroundColor = compactCandBg,
                                candidateTextColor = candidateTextCol,
                                activeColor = accentCol,
                                selectedTextColor = selectedTextCol,
                            )
                        } else if (state.isCompact) {
                            Box(modifier = Modifier.fillMaxSize())
                        } else {
                        // 非浮动：背景与键盘内容同区域，贴底覆盖键盘内容高度 + 底部导航栏留白，
                        // 键盘内容通过 offset 上移 activeBottomDp 留出导航栏空间（对齐参考实现 bottomPaddingSpace）。
                        // 浮动模式：卡片由 KeyboardView 内部 FloatingKeyboardContainer 自绘背景与定位，此处不做背景/偏移。
                        // 键盘宽度调节：左右边距各自独立内收（可整体偏移），背景随内容同宽
                        // （调节进行中用预览值，拖动实时跟随；非调节用已保存值）
                        val keyboardMarginStartDp = if (state.showKeyboardResize) state.resizePreviewMarginStartDp else state.keyboardMarginStartDp
                        val keyboardMarginEndDp = if (state.showKeyboardResize) state.resizePreviewMarginEndDp else state.keyboardMarginEndDp
                        if (!state.isFloatingMode) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(if (state.showKeyboardResize) (state.resizePreviewHeightDp + state.keyboardBottomPaddingDp + activeBottomDp).dp else (floatingCardContentHeight + state.keyboardBottomPaddingDp + overlayPanelExtra + activeBottomDp).dp)
                                    .padding(start = keyboardMarginStartDp.dp, end = keyboardMarginEndDp.dp)
                                    .align(androidx.compose.ui.Alignment.BottomCenter)
                                    .clip(
                                        androidx.compose.foundation.shape.RoundedCornerShape(
                                            topStart = com.kingzcheung.xime.settings.KeysConfigHelper
                                                .getKeyboardGlass().background.cornerRadius.dp,
                                            topEnd = com.kingzcheung.xime.settings.KeysConfigHelper
                                                .getKeyboardGlass().background.cornerRadius.dp,
                                        )
                                    )
                                    .keyboardBackground(rootTheme.keyboardBackground, isDark, keyboardBgColor, state.glassAlpha)
                            )
                        }
                        Box(
                            modifier = Modifier

                                .fillMaxWidth()
                                .height(if (state.showKeyboardResize) (state.resizePreviewHeightDp + state.keyboardBottomPaddingDp).dp else (floatingCardContentHeight + state.keyboardBottomPaddingDp + overlayPanelExtra).dp)
                                .align(androidx.compose.ui.Alignment.BottomCenter)
                                .then(if (state.isFloatingMode) Modifier else Modifier.offset(y = (-activeBottomDp).dp))
                                .then(
                                    // 手机：键盘内容整体避入左右边衬区（挖孔/横屏导航栏）；平板不避让。
                                    // 宽度调节的左右边距两种设备都生效（边距为 0 时与原行为一致）
                                    if (state.isFloatingMode) Modifier
                                    else if (isTabletDevice) Modifier.padding(
                                        start = keyboardMarginStartDp.dp,
                                        end = keyboardMarginEndDp.dp,
                                    )
                                    else Modifier.padding(
                                        start = horizontalInsetDp.first + keyboardMarginStartDp.dp,
                                        end = horizontalInsetDp.second + keyboardMarginEndDp.dp,
                                    )
                                )
                        ) {
                        CompositionLocalProvider(
                            LocalStretchFactor provides state.stretchFactor,
                            com.kingzcheung.xime.ui.theme.LocalGlassKeyAlpha provides state.glassKeyAlpha,
                        ) {
                            // 注意：kbState 只承载键盘按键/布局状态，不承载候选数据。
                            // 候选数据单独通过 candidateState 传给 KeyboardView。
                            // remember 的 key 均为候选无关依赖：候选变化时 kbState 实例保持不变，
                            // KeyboardView（按键区）跳过重组，只有读取 candidateState 的候选栏重组，
                            // 避免长按退格时高频候选更新触发整个键盘重组导致候选栏闪烁。
                            val kbState = remember(
                                state,
                                isDarkTheme,
                                effectiveKeyboardHeight,
                                hostConstrained,
                                floatingMinY,
                            isHandwritingMode,
                            clipboardItemsState.value,
                            quickSendItemsState.value,
                            recentClipboardCandidatesState.value,
                            calculatorEngine.isActive(),
                            ) {
                                KeyboardUiState(
                                    isAsciiMode = state.isAsciiMode,
                                    schemaName = state.schemaName,
                                    currentSchemaId = state.currentSchemaId,
                                    schemas = state.schemas,
                                    schemaSwitches = state.schemaSwitches,
                                    enterKeyText = state.enterKeyText,
                                    isDarkTheme = isDarkTheme,
                                    glassAlpha = state.glassAlpha,
                                    glassKeyAlpha = state.glassKeyAlpha,
                                    darkMode = state.darkMode,
                                    themeId = state.themeId,
                                    keyboardHeightDp = effectiveKeyboardHeight,
                                    keyboardBottomPaddingDp = state.keyboardBottomPaddingDp,
                                    clipboardItems = clipboardItemsState.value,
                                    quickSendItems = quickSendItemsState.value,
                                    recentClipboardCandidates = recentClipboardCandidatesState.value,
                                    isVoiceMode = state.isVoiceMode,
                                    voiceSticky = state.voiceSticky,
                                    voiceBottomActive = state.voiceButtonState.bottomActive,
                                    voiceLeftActive = state.voiceButtonState.leftActive,
                                    voiceRightActive = state.voiceButtonState.rightActive,
                                    voicePluginName = state.voicePluginName,
                                    voiceRecognitionState = state.voiceRecognitionState,
                                    voiceRecognizedText = state.voiceRecognizedText,
                                    isSttEnabled = state.isSttEnabled,
                                    toolbarButtons = state.toolbarButtons,
                                    toolbarPluginButtons = state.toolbarPluginButtons,
                                    isCalculatorMode = calculatorEngine.isActive(),
                                    inputSessionId = state.inputSessionId,
                                    isInputSessionRestarting = state.isInputSessionRestarting,
                                    isFloatingMode = state.isFloatingMode,
                                    isHostConstrained = hostConstrained,
                                    isHandwritingMode = isHandwritingMode,
                                    floatingOffsetX = state.floatingOffsetX,
                                    floatingOffsetY = state.floatingOffsetY,
                                    t9ResetSignal = state.t9ResetSignal,
                                    swipeCancelEpoch = state.swipeCancelEpoch,
                                    t9RightCandidateSelectedCount = state.t9RightCandidateSelectedCount,
                                    t9SelectedCandidatePinyin = state.t9SelectedCandidatePinyin,
                                    showQuickSendForm = state.showQuickSendForm,
                                    quickSendFormFocused = state.quickSendFormFocused,
                                    quickSendEditingItemId = state.quickSendEditingItemId,
                                    quickSendEditingItemText = state.quickSendEditingItemText,
                                    quickSendEditingItemCode = state.quickSendEditingItemCode,
                                    toolPanelVisible = state.toolPanelVisible,
                                    toolPanelInputFocused = state.toolPanelInputFocused,
                                    toolPanelPluginId = state.toolPanelPluginId,
                                    toolPanelTitle = state.toolPanelTitle,
                                    toolPanelPrefillText = state.toolPanelPrefillText,
                                    toolPanelItems = state.toolPanelItems,
                                    toolPanelLoading = state.toolPanelLoading,
                                    toolPanelRequestEpoch = state.toolPanelRequestEpoch,
                                    toolPanelDisplay = state.toolPanelDisplay,
                                    toolPanelUiNodes = state.toolPanelUiNodes,
                                    clipboardSyncEnabled = state.clipboardSyncEnabled,
                                )
                            }
                            // 覆盖页（菜单/剪贴板/表情等）激活时清除内联建议：
                            // InlineContentView 由独立 surface 支撑，其子 surface 合成在
                            // 窗口自身内容之上，Compose 覆盖层即使不透明也遮不住，
                            // 建议会浮在剪贴板/菜单面板上方（表现为候选栏位置内容重叠）。
                            // 与开始输入时 dismissInlineSuggestions 同语义，均含 surface
                            // 释放（InlineSuggestionViews.releaseAll）；覆盖页关闭后由
                            // 宿主 app 重新下发建议。
                            val isOverlayActive = keyboardViewModel.page
                                .collectAsState().value is KeyboardPage.Overlay
                            LaunchedEffect(isOverlayActive) {
                                if (isOverlayActive) dismissInlineSuggestions()
                            }
                            val callbacks = rememberImeKeyboardCallbacks(this@XimeInputMethodService, floatingMinY)
                            keyboardCallbacks = callbacks
                            val hapticView = LocalView.current
                            KeyboardView(
                                viewModel = keyboardViewModel,
                                state = kbState,
                                candidateState = candidateState,
                                voiceAmplitudeState = this@XimeInputMethodService.voiceAmplitudeState,
                                voiceSpectrumState = this@XimeInputMethodService.voiceSpectrumState,
                                callbacks = callbacks,
                                inlineSuggestions = inlineSuggestionManager?.suggestions.orEmpty(),
                                quickSendFormHeightDp = quickSendFormHeightDp,
                                toolPanelMaxHeightDp = toolPanelHeightStillAllowedDp,
                                // 非按键交互（符号/表情面板、菜单栏、候选栏按钮）的振动，
                                // 语义与按键按下反馈完全一致（模式/时长/振幅走同一配置）
                                onHapticFeedback = { feedbackManager.hapticFeedback(hapticView) },
                                onCardPositioned = { left: Int, top: Int, right: Int, bottom: Int ->
                                    val cardHeightPx = bottom - top
                                    if (cardHeightPx > 0) {
                                        // 实测矩形（窗口坐标）是触摸区与拖动钳制的唯一真源
                                        floatingCardBounds = FloatingCardGeometry.CardBounds(left, top, right, bottom)
                                        currentFloatingCardHeightDp = (cardHeightPx / density.density).roundToInt()
                                    }
                                },
                            )
                           }
                           if (state.showKeyboardResize) {
                              // 键盘调节层：渲染在键盘内容 Box 内部，matchParentSize 与键盘
                              // 同一矩形——遮罩、四边手柄、三按钮与键盘像素级对齐，不存在
                              // 坐标复制误差。拖动中实时预览，「确定」才落盘；「取消」全部
                              // 还原；「重置」回默认（预览态，仍需确定）。边界收敛在
                              // KeyboardResizeBounds，覆盖层只上报合法绝对值。
                              KeyboardResizeOverlay(
                                  heightDp = state.resizePreviewHeightDp,
                                  bottomPaddingDp = state.keyboardBottomPaddingDp,
                                  marginStartDp = state.resizePreviewMarginStartDp,
                                  marginEndDp = state.resizePreviewMarginEndDp,
                                  onHeightChange = { newHeight ->
                                      uiState.value = uiState.value.copy(resizePreviewHeightDp = newHeight)
                                  },
                                  onBottomPaddingChange = { newPadding ->
                                      uiState.value = uiState.value.copy(keyboardBottomPaddingDp = newPadding)
                                  },
                                  onMarginStartChange = { newMargin ->
                                      uiState.value = uiState.value.copy(resizePreviewMarginStartDp = newMargin)
                                  },
                                  onMarginEndChange = { newMargin ->
                                      uiState.value = uiState.value.copy(resizePreviewMarginEndDp = newMargin)
                                  },
                                  onReset = {
                                      uiState.value = uiState.value.copy(
                                          resizePreviewHeightDp = SettingsPreferences.getDefaultKeyboardHeightDp(this@XimeInputMethodService, isLandscape),
                                          keyboardBottomPaddingDp = 0,
                                          resizePreviewMarginStartDp = 0,
                                          resizePreviewMarginEndDp = 0,
                                      )
                                  },
                                  onConfirm = {
                                      val snapshot = uiState.value
                                      schemaController.setKeyboardHeight(snapshot.resizePreviewHeightDp)
                                      SettingsPreferences.setKeyboardBottomPaddingDp(this@XimeInputMethodService, snapshot.keyboardBottomPaddingDp)
                                      SettingsPreferences.setKeyboardMarginStartDp(this@XimeInputMethodService, snapshot.resizePreviewMarginStartDp)
                                      SettingsPreferences.setKeyboardMarginEndDp(this@XimeInputMethodService, snapshot.resizePreviewMarginEndDp)
                                      uiState.value = snapshot.copy(
                                          showKeyboardResize = false,
                                          keyboardHeightDp = snapshot.resizePreviewHeightDp,
                                          keyboardMarginStartDp = snapshot.resizePreviewMarginStartDp,
                                          keyboardMarginEndDp = snapshot.resizePreviewMarginEndDp,
                                      )
                                  },
                                  onCancel = {
                                      val restoreHeight = SettingsPreferences.getKeyboardHeightDp(this@XimeInputMethodService, isLandscape)
                                      val restoreStart = SettingsPreferences.getKeyboardMarginStartDp(this@XimeInputMethodService)
                                      val restoreEnd = SettingsPreferences.getKeyboardMarginEndDp(this@XimeInputMethodService)
                                      uiState.value = uiState.value.copy(
                                          showKeyboardResize = false,
                                          keyboardHeightDp = restoreHeight,
                                          resizePreviewHeightDp = restoreHeight,
                                          keyboardBottomPaddingDp = SettingsPreferences.getKeyboardBottomPaddingDp(this@XimeInputMethodService),
                                          keyboardMarginStartDp = restoreStart,
                                          resizePreviewMarginStartDp = restoreStart,
                                          keyboardMarginEndDp = restoreEnd,
                                          resizePreviewMarginEndDp = restoreEnd,
                                      )
                                  },
                                  modifier = Modifier.matchParentSize()
                              )
                          }
                           }
                            if (!state.isFloatingMode && navBarDp > 0.dp) {
                                Spacer(modifier = Modifier.fillMaxWidth().height(navBarDp))
                            }
                            // 悬浮拖到底部的停靠提示光：必须是根 Box 最后一个子级
                            // （画在键盘内容之上）——第一版画在卡片后面，手势导航设备上
                            // minY=0、卡片底边贴住窗口底边，光晕几乎全被卡片挡住而不可见。
                            // 颜色取主题强调色；x 含 offsetX 与卡片对齐。
                            if (state.isFloatingMode && floatingExitHintState.value) {
                                FloatingExitGlow(
                                    offsetXdp = state.floatingOffsetX,
                                    cardWidthDp = FloatingCardGeometry.cardWidthDp(minOf(screenWidthDp, screenHeightDp)),
                                    bottomGapDp = floatingMinY,
                                    glowColor = accentCol,
                                    modifier = Modifier
                                        .align(androidx.compose.ui.Alignment.BottomCenter)
                                        .offset(x = state.floatingOffsetX.dp),
                                )
                            }
                       }
                      }
                 }
             }
         }
        
        keyboardContainer.addView(composeView)

        applyWindowBackground()

        return keyboardContainer
    }

    override fun onConfigureWindow(win: Window, isFullscreen: Boolean, isCandidatesOnly: Boolean) {
        // 申请了窗口模糊时把窗口压到键盘高度：一旦系统愿意给模糊，全屏窗口会把键盘上方
        // 的应用画面一起糊掉。内容高度首次测量前先沿用上一次的高度。
        val state = uiState.value
        val blurHeight = KeyboardGlass.isBlurActive(this) && !state.isFloatingMode && !state.isCompact
        win.setLayout(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            if (blurHeight && keyboardContentHeightPx > 0) keyboardContentHeightPx
            else android.view.ViewGroup.LayoutParams.MATCH_PARENT
        )
    }

    override fun setInputView(view: View) {
        super.setInputView(view)
        try {
            window.window?.decorView
                ?.findViewById<FrameLayout>(android.R.id.inputArea)
                ?.let { area ->
                    area.updateLayoutParams<android.view.ViewGroup.LayoutParams> {
                        height = android.view.ViewGroup.LayoutParams.MATCH_PARENT
                    }
                    // 栏外编码气泡越出容器顶边后进入 inputArea 空白区，
                    // inputArea 默认 clipChildren=true 会把越界部分裁掉。
                    area.clipChildren = false
                    // 承载区高度变化（面板/分屏/旋转）实时同步给键盘高度预算
                    if (hostAreaView !== area) {
                        hostAreaView?.removeOnLayoutChangeListener(hostAreaLayoutListener)
                        area.addOnLayoutChangeListener(hostAreaLayoutListener)
                        hostAreaView = area
                    }
                    if (area.height > 0 &&
                        !com.kingzcheung.xime.ui.keyboard.KeyboardHostFit.isSelfSizedWindowHeight(
                            hostHeightPx = area.height,
                            requestedWindowHeightPx = window.window?.attributes?.height ?: 0,
                        )
                    ) {
                        hostAreaHeightPxState.value = area.height
                    }
                }
            // 容器在 inputArea 内底部对齐（gravity BOTTOM）：
            // 容器物理高度 = Compose 内容总高，小于全屏窗口时若默认 top-left
            // 对齐会让键盘跑到屏顶。高度由 SideEffect 的 updateHeight 动态设置。
            view.updateLayoutParams<android.widget.FrameLayout.LayoutParams> {
                gravity = android.view.Gravity.BOTTOM
            }
            val state = uiState.value
            if (state.isFloatingMode || state.isCompact) {
                view.updateLayoutParams<android.widget.FrameLayout.LayoutParams> {
                    height = android.view.ViewGroup.LayoutParams.MATCH_PARENT
                }
            } else {
                // 首显前预设容器高度：容器初始 MATCH_PARENT（贴底 → 顶部 y=0）会让窗口
                // 第一次 traversal 的 onComputeInsets 报告"键盘占满全屏"，而 SideEffect 的
                // updateHeight 下一帧才生效；部分应用按首次 inset 布局后不再响应修正，
                // 输入框被顶到屏顶、与键盘间留大片空白（重进时容器已带正确高度故不复现）。
                // 按偏好高度预设首帧真实几何，之后仍由 SideEffect 统一维护。
                val isLandscape =
                    resources.configuration.screenWidthDp > resources.configuration.screenHeightDp
                val displayHeight = SettingsPreferences.getKeyboardHeightDp(this, isLandscape)
                    .coerceAtMost((resources.configuration.screenHeightDp * 8) / 10)
                val density = resources.displayMetrics.density
                val rawDp = if (bottomInsetPxState.value > 0)
                    (bottomInsetPxState.value / density).toInt() else 0
                val extraShrink = if (rawDp >= 120) 8 else 0
                val bottomSpace = if (rawDp > 0) (rawDp - 8 - extraShrink).coerceAtLeast(0) else 0
                val activeBottomDp = if (SettingsPreferences.isKeyboardFlushBottom(this)) 0
                    else if (bottomSpace == 0) 18 else bottomSpace
                // 独立 IME 面板：承载区比屏高小得多，首帧高度同样要装得下
                val fittedHeight = KeyboardHostFit.fitContentHeightDp(
                    requestedDp = displayHeight,
                    hostHeightDp = hostAreaHeightDp(),
                    reservedDp = state.keyboardBottomPaddingDp + activeBottomDp,
                )
                view.updateLayoutParams<android.widget.FrameLayout.LayoutParams> {
                    height = ((fittedHeight + state.keyboardBottomPaddingDp + activeBottomDp) * density).toInt()
                }
            }
        } catch (_: Exception) {}
    }

    /**
     * 宿主承载区高度（dp）：优先用 `inputArea` 实测值；未测得（首帧前）退回 displayMetrics。
     * 独立面板下二者一致（decor 已被系统裁到面板大小），手机上都是整屏 → 不产生额外约束。
     */
    private fun hostAreaHeightDp(): Int {
        val density = resources.displayMetrics.density
        if (density <= 0f) return 0
        val px = hostAreaHeightPxState.value.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        return (px / density).toInt()
    }

    /**
     * 承载区受限：按配置屏高算出的键盘高度装不进系统实际给的空间（独立 IME 面板、极小窗口）。
     *
     * 此时 `configuration` 上报的屏幕尺寸不代表可用空间，依赖屏幕尺寸的
     * 「浮动键盘」「键盘调节」都无法正确工作 —— 入口隐藏、调用直接拒绝。
     * 普通手机/平板上键盘恒小于承载区，判定恒为 false，行为不变。
     */
    internal fun isHostConstrained(): Boolean {
        val px = hostAreaHeightPxState.value
        if (px <= 0) return false
        val density = resources.displayMetrics.density
        if (density <= 0f) return false
        val config = resources.configuration
        val isLandscape = config.screenWidthDp > config.screenHeightDp
        val requested = SettingsPreferences.getKeyboardHeightDp(this, isLandscape)
            .coerceAtMost(config.screenHeightDp * 8 / 10)
        return KeyboardHostFit.isHostConstrained(requested, (px / density).toInt())
    }

    // ── ActionExecutor 实现 ──

    override fun performEditorMenuAction(actionId: Int) {
        when (actionId) {
            android.R.id.undo, android.R.id.redo -> {
                // performContextMenuAction 对 undo/redo 支持不一致，改用键盘快捷键：
                // 撤销 Ctrl+Z、重做 Ctrl+Shift+Z（与小企鹅输入法同一套手势）
                val now = SystemClock.uptimeMillis()
                val meta = if (actionId == android.R.id.redo) {
                    KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON
                } else {
                    KeyEvent.META_CTRL_ON
                }
                currentInputConnection?.sendKeyEvent(
                    KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_Z, 0, meta)
                )
                currentInputConnection?.sendKeyEvent(
                    KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_Z, 0, meta)
                )
            }
            else -> currentInputConnection?.performContextMenuAction(actionId)
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val e = event ?: return super.onKeyDown(keyCode, event)
        // 物理 Shift 单击切中英文的组合检测：Shift 按下重置标记，期间任何其他键按下即视为组合
        // （如 Shift+字母大写），抬起时不再触发切换。
        if (isShiftKeyCode(keyCode)) {
            if (e.repeatCount == 0) shiftComboDetected = false
        } else {
            shiftComboDetected = true
        }
        // Ctrl 编辑快捷键（复制/剪切/粘贴/全选/撤销/重做）：必须在 rime 路由之前拦截，
        // 否则字母会被当作拼音吞掉（如 Ctrl+C 变成向引擎输入 c，复制失效）。
        // 执行链路与软键盘工具栏按钮一致（performEditorMenuAction）。
        if (e.isCtrlPressed) {
            val actionId = when (keyCode) {
                KeyEvent.KEYCODE_C -> android.R.id.copy
                KeyEvent.KEYCODE_X -> android.R.id.cut
                KeyEvent.KEYCODE_V -> android.R.id.paste
                KeyEvent.KEYCODE_A -> android.R.id.selectAll
                KeyEvent.KEYCODE_Z -> if (e.isShiftPressed) android.R.id.redo else android.R.id.undo
                else -> 0
            }
            if (actionId != 0) {
                performEditorMenuAction(actionId)
                return true
            }
            // 其余 Ctrl 组合（Ctrl+方向键词移动、Ctrl+Shift 系列等）交还系统与目标应用处理
            return super.onKeyDown(keyCode, event)
        }
        // Caps Lock 的 meta state 由系统自动维护，与 Shift 同效（物理键盘大小写切换）
        val isShifted = e.isShiftPressed || e.isCapsLockOn
        if (hasHardwareKeyboard && candidateState.value.candidates.isNotEmpty()) {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (keyboardViewModel.candidatePageExpanded.value) {
                        expandedPageScroll(1); highlightIndex.intValue = 0; return true
                    }
                    if (candidateState.value.hasNextPage) { keyRouter.pageDown(); highlightIndex.intValue = 0; return true }
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (keyboardViewModel.candidatePageExpanded.value) {
                        expandedPageScroll(-1); highlightIndex.intValue = 0; return true
                    }
                    if (candidateState.value.hasPrevPage) { keyRouter.pageUp(); highlightIndex.intValue = 0; return true }
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    val maxIdx = candidateState.value.candidates.size - 1
                    highlightIndex.intValue = (highlightIndex.intValue + 1).coerceAtMost(maxIdx)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    highlightIndex.intValue = (highlightIndex.intValue - 1).coerceAtLeast(0)
                    return true
                }
                KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_ENTER -> {
                    if (candidateState.value.candidates.isNotEmpty()) {
                        keyRouter.selectCandidate(highlightIndex.intValue)
                        highlightIndex.intValue = 0
                        return true
                    }
                }
                // 组合态 Shift+数字是打符号（如 Shift+1 = ！），放行到 Shift 转换路径，不选候选
                KeyEvent.KEYCODE_1 -> if (!isShifted) { keyRouter.selectCandidate(0); highlightIndex.intValue = 0; return true }
                KeyEvent.KEYCODE_2 -> if (!isShifted) { keyRouter.selectCandidate(1); highlightIndex.intValue = 0; return true }
                KeyEvent.KEYCODE_3 -> if (!isShifted) { keyRouter.selectCandidate(2); highlightIndex.intValue = 0; return true }
                KeyEvent.KEYCODE_4 -> if (!isShifted) { keyRouter.selectCandidate(3); highlightIndex.intValue = 0; return true }
                KeyEvent.KEYCODE_5 -> if (!isShifted) { keyRouter.selectCandidate(4); highlightIndex.intValue = 0; return true }
                KeyEvent.KEYCODE_6 -> if (!isShifted) { keyRouter.selectCandidate(5); highlightIndex.intValue = 0; return true }
                KeyEvent.KEYCODE_7 -> if (!isShifted) { keyRouter.selectCandidate(6); highlightIndex.intValue = 0; return true }
                KeyEvent.KEYCODE_8 -> if (!isShifted) { keyRouter.selectCandidate(7); highlightIndex.intValue = 0; return true }
                KeyEvent.KEYCODE_9 -> if (!isShifted) { keyRouter.selectCandidate(8); highlightIndex.intValue = 0; return true }
                KeyEvent.KEYCODE_0 -> if (!isShifted) { keyRouter.selectCandidate(9); highlightIndex.intValue = 0; return true }
            }
        }
        val key = keyCodeToKey(keyCode, isShifted)
        if (key != null) {
            // 硬件 Shift+符号：keyCodeToKey 不转换 Shift，系统 keyCharacterMap 已被消费，在此补转换
            val effKey = if (isShifted) (shiftedSymbol(key, !uiState.value.isAsciiMode) ?: key) else key
            keyRouter.handleKeyPress(effKey, isShifted)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        // 物理 Shift 单击（按下到抬起间无其他按键）切换中英文，与 PC 中文输入法习惯一致；
        // 复用软键盘 earth 键的 ime_switch 链路（USER_TOGGLE，会话级不持久化）。
        // 组合使用（Shift+字母等）时放行 super；CapsLock 按住时按 Shift 是换挡意图，不切。
        if (isShiftKeyCode(keyCode) && !shiftComboDetected && event?.isCapsLockOn != true) {
            dispatchKey("ime_switch")
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    override fun sendKeyEvent(keyCode: Int) {
        currentInputConnection?.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        currentInputConnection?.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    override fun moveCursor(direction: Int) {
        if (direction == 0) return
        if (candidateState.value.isComposing && !isT9Schema(uiState.value.currentSchemaId)) {
            // 组合态（仅全键盘）：移动编码编辑光标。光标由宿主维护、仅是插入/删除
            // 位置——librime caret 恒在编码末尾，候选始终针对整个编码转换；编辑操作
            // （退格/字母）由路由层按此位置拦截处理。上屏（空闲态）后走下方编辑器光标逻辑
            val input = rimeEngine.getInput()
            if (input.isNotEmpty()) {
                val base = if (editingCaretPos < 0) input.length else editingCaretPos
                val target = (base + direction).coerceIn(0, input.length)
                editingCaretPos = if (target >= input.length) -1 else target
                // 编码快照供 displayCaretOffset 失同步自愈比对
                editingCaretInput = if (editingCaretPos >= 0) input else ""
                updateUI()
            }
        } else {
            val ic = currentInputConnection ?: return
            var movedBySelection = false
            try {
                val req = android.view.inputmethod.ExtractedTextRequest()
                val extracted = ic.getExtractedText(req, 0)
                if (extracted != null && extracted.selectionStart >= 0) {
                    val newPos = (extracted.selectionStart + direction)
                        .coerceIn(0, extracted.text?.length ?: 0)
                    ic.setSelection(newPos, newPos)
                    movedBySelection = true
                }
            } catch (_: Exception) {}
            if (!movedBySelection) {
                val keyCode = if (direction < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
                repeat(abs(direction)) {
                    ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
                    ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
                }
            }
        }
    }

    override fun executeCommand(name: String) {
        when (name) {
            "clear_composition" -> {
                keyRouter.postRimeJob {
                    rimeEngine.clearComposition()
                    withContext(Dispatchers.Main) {
                        mainHandler.post { updateUI() }
                    }
                }
            }
            "show_ime_picker" -> {
                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                @Suppress("DEPRECATION")
                imm.showInputMethodPicker()
            }
            else -> FileLogger.w(TAG, "Unknown command: $name")
        }
    }

    override fun repeatLastInput() {
        val lastText = predictionManager.lastCommittedText
        if (lastText.isNotEmpty()) {
            currentInputConnection?.commitText(lastText, 1)
        }
    }

    override fun dispatchKey(key: String) {
        // 与物理键盘 onKeyDown 同一入口：handleKeyPress 内部自行调度到 key-processing 线程
        keyRouter.handleKeyPress(key, false)
    }

    override fun cycleSchema() {
        schemaController.cycleSchema()
    }

    override fun selectCandidateOrSpace(index: Int) {
        keyRouter.selectCandidateOrSpace(index)
    }

    // ── 原有方法 ──

    
    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        loadDarkModePreference()

        // 敏感输入框（密码等）判定 + composing 去重标志重置（详见 PluginEventDispatcher）
        pluginEvents.onStartInput(attribute)

        // 受限输入框判定（密码/终端/NO_SUGGESTIONS）：供英文联想等补全功能短路
        editorRestricted = EditorInfoClassifier.isRestrictedEditor(attribute)
        // 秘密输入框判定（密码/终端，不含 NO_SUGGESTIONS）：英文联想/回删替换的禁用线
        editorSecret = EditorInfoClassifier.isSecretEditor(attribute)
        editorPassword = EditorInfoClassifier.isPasswordEditor(attribute)

        // 输入 target 变化：旧编辑框的 composing 区域不再可达，复位标记。
        // 防御 stale 标记导致 endComposingInputBox 对新编辑框执行 setComposingText("")
        // （无 composing 时会在光标处插入空串，选中文字时等于删除选区）。
        if (!restarting) {
            inputBoxComposingActive = false
        }

        predictionManager.clearCommittedText()
        selfWriteCaret.reset()
        // 新输入会话清空 partial commit 累积：外部 UI（如设置页输入框"清除"按钮仅清 Compose
        // state）会触发 restartInput → 此处重建 T9，若残留累积会被 buildT9DisplayState 拼进
        // preedit 回灌输入框（2026-08-07 日志实证：清除后 testText 从 '' 回灌为 '几乎'）。
        t9PartialSegments.clear()
        debugLog("onStartInput: cleared lastCommittedText")

        // 跨进程同步文件日志开关（开关在主进程设置页切换）。
        // 同步到 native：控制 rime JNI 的按键/候选 logcat 日志（tag XimeRime），
        // postRimeJob 在 key-processing 线程执行，避免主线程等 rimeLock。
        val verboseLogging = SettingsPreferences.isVerboseLoggingEnabled(this)
        FileLogger.setVerboseLoggingEnabled(verboseLogging)
        keyRouter.postRimeJob { rimeEngine.setVerboseLogging(verboseLogging) }
        
        if (RimeEngine.isInitialized()) {
            // 部署/全量编译进行中：不执行 schema 切换（switchSchema 会等待 rimeLock，
            // 60MB 词库编译可达 30s+，主线程等待会导致 ANR）。部署完成后
            // initRimeEngine 的流程会自动切换到正确方案，这里只做 UI 状态恢复。
            if (!rimeEngine.isMaintaining()) {
                val savedSchema = SettingsPreferences.getCurrentSchema(this)
                val currentSchema = rimeEngine.getCurrentSchema()
                val availableSchemas = rimeEngine.getAvailableSchemas()
                debugLog("onStartInput: saved=$savedSchema, current=$currentSchema, available=${availableSchemas.joinToString()}")
                
                val actualSchema: String
                when {
                    isHandwritingSchema(savedSchema) -> {
                        debugLog("onStartInput: saved schema is handwriting, checking model files")
                        val hwDir = com.kingzcheung.xime.model.ModelStorage.getModelDir(this, "ochwpro")
                        com.kingzcheung.xime.model.ModelStorage.migrateLegacyForModel(this, "ochwpro")
                        val modelFile = java.io.File(hwDir, com.kingzcheung.xime.model.ModelStorage.HANDWRITING_MODEL_FILE)
                        val charIndexFile = java.io.File(hwDir, "char_index.json")
                        if (!modelFile.exists() || !charIndexFile.exists()) {
                            FileLogger.w(TAG, "Handwriting model not found, falling back to first available schema")
                            android.widget.Toast.makeText(
                                this, tr(R.string.s_qingxianxiazaishouxiemoxing), android.widget.Toast.LENGTH_LONG
                            ).show()
                            val fallbackSchema = if (availableSchemas.isNotEmpty()) {
                                availableSchemas.first()
                            } else {
                                savedSchema
                            }
                            schemaController.applyPageSizeSetting(fallbackSchema)
                            rimeEngine.switchSchema(fallbackSchema)
                            SchemeStore.setCurrent(this, fallbackSchema)
                            actualSchema = fallbackSchema
                        } else {
                            debugLog("onStartInput: saved schema is handwriting, keeping handwriting mode")
                            keyboardViewModel.switchMain(com.kingzcheung.xime.keyboard.MainType.HANDWRITING)
                            // 手写模型按"用键盘时加载"管理：不在此加载/重载，
                            // 布局创建（LaunchedEffect）与落笔时的 predict 自愈兜底
                            actualSchema = savedSchema
                        }
                    }
                    savedSchema in availableSchemas -> {
                        if (savedSchema != currentSchema) {
                            debugLog("onStartInput: Switching to saved schema: $savedSchema")
                            schemaController.applyPageSizeSetting(savedSchema)
                            rimeEngine.switchSchema(savedSchema)
                        } else {
                            // 方案未变：select_schema 会重建全部 processor/translator（连用户词典一起重开），
                            // 而 current==saved 已证明当前会话的引擎应用了该方案（会话重建后 current 是
                            // ".default"）。这里跳过重建，只兜底清一次上轮可能残留的组合态
                            //（原实现靠 ApplySchema 的 context.Clear 顺带完成）。
                            debugLog("onStartInput: Schema already active, skip redundant switch")
                            rimeEngine.clearComposition()
                        }
                        actualSchema = savedSchema
                    }
                    SchemaManager.isSchemaCompiled(this@XimeInputMethodService, savedSchema) -> {
                        debugLog("onStartInput: Schema compiled but not in get_schema_list, switching anyway")
                        schemaController.applyPageSizeSetting(savedSchema)
                        rimeEngine.switchSchema(savedSchema)
                        actualSchema = savedSchema
                    }
                    availableSchemas.isNotEmpty() -> {
                        val fallbackSchema = availableSchemas.first()
                        debugLog("onStartInput: savedSchema '$savedSchema' not available, falling back to '$fallbackSchema'")
                        schemaController.applyPageSizeSetting(fallbackSchema)
                        rimeEngine.switchSchema(fallbackSchema)
                        SchemeStore.setCurrent(this, fallbackSchema)
                        actualSchema = fallbackSchema
                    }
                    else -> actualSchema = savedSchema
                }
                sessionController.updateSchemaName()
                
                // 从 user.yaml 恢复方案选项（中/西、简/繁等，含 ascii_mode）
                sessionController.restorePersistedSchemaOptions()
                updateUI()
            } else {
                debugLog("onStartInput: deployment in progress, skipping schema switch")
            }
        }

        uiState.value = uiState.value.copy(
            inputSessionId = System.nanoTime(),
            isInputSessionRestarting = restarting,
            isSttEnabled = SettingsPreferences.isSttEnabled(this@XimeInputMethodService),
        )
        predictionManager.onSessionStart()

        // 重置键盘布局到初始状态，避免切换应用后仍残留之前的布局（如英文、数字、符号）。
        // 必须携带当前 schemaId，否则 T9/笔画等专用布局会被错误重置为默认全键盘。
        // restarting=true 表示同一输入会话内的状态刷新（应用 restartInput），此时不应
        // 重置布局，否则数字/符号面板会在输入中被切回全键盘。
        if (RimeEngine.isInitialized() && !restarting) {
            // ascii 确定性决策：关闭记忆时默认中文，开启记忆时恢复持久化状态，密码框临时英文
            val startAscii = asciiModeController.applyStartDecision(attribute)
            FileLogger.i(TAG, "onStartInput: reset keyboard, startAscii=$startAscii")
            uiState.value = uiState.value.copy(isAsciiMode = startAscii)
            // currentSchemaId 为空（如引擎重建后 updateSchemaName 尚未完成）时，
            // 用持久化方案兜底，避免布局退化为 26 键全键盘
            val schemaId = uiState.value.currentSchemaId
                .ifBlank { SettingsPreferences.getCurrentSchema(this) }
            // 纯数字输入框（号码/验证码等）自动进入数字面板，可由设置关闭
            val forceNumberPanel = EditorInfoClassifier.isNumberEditor(attribute) &&
                SettingsPreferences.isAutoNumberKeyboardEnabled(this)
            debugLog(
                "onStartInput: editor inputType=0x${Integer.toHexString(attribute?.inputType ?: 0)}, " +
                    "restricted=$editorRestricted, forceNumberPanel=$forceNumberPanel"
            )
            keyboardViewModel.resetKeyboard(startAscii, schemaId, forceNumberPanel)
        } else if (!restarting && SettingsPreferences.isRememberAsciiModeEnabled(this)) {
            val persistedAscii = SettingsPreferences.getPersistedAsciiMode(this)
            val savedSchema = SettingsPreferences.getCurrentSchema(this)
            val schemaAscii = if (editorPassword || persistedAscii) {
                false
            } else {
                savedSchema.isNotEmpty() && SchemaManager.isAsciiDefaultSchema(this, savedSchema)
            }
            val pendingAscii = AsciiModePolicy.resolveStartAscii(
                isPasswordEditor = editorPassword,
                schemaDefaultsToAscii = schemaAscii,
                rememberEnabled = true,
                persistedAscii = persistedAscii,
            )
            uiState.value = uiState.value.copy(isAsciiMode = pendingAscii)
            FileLogger.i(TAG, "onStartInput: engine not ready, pendingAscii=$pendingAscii")
        } else {
            val rimeAscii = if (RimeEngine.isInitialized()) rimeEngine.isAsciiMode() else "n/a"
            FileLogger.i(TAG, "onStartInput: skip keyboard reset, restarting=$restarting, rimeAscii=$rimeAscii, ui=${uiState.value.isAsciiMode}")
        }

        // 先重置候选状态到初始值，避免前一 session 的残留状态影响新输入
        candidateState.value = CandidateState()

        // 获取最近30秒的剪切板内容
        ensureClipboardManagerInitialized()
        try {
            publishRecentClipboardCandidates(
                clipboardManager.getRecentItems(30),
                resetComposition = false,
            )
        } catch (e: Exception) {
            FileLogger.e(TAG, "Failed to get recent clipboard items", e)
        }

        // 监听clipboardItems变化，更新候选栏
        clipboardCollectorJob?.cancel()
        clipboardCollectorJob = serviceScope.launch {
            clipboardManager.clipboardItems.collect { _ ->
                try {
                    publishRecentClipboardCandidates(
                        clipboardManager.getRecentItems(30),
                        resetComposition = true,
                    )
                } catch (e: Exception) {
                    FileLogger.e(TAG, "Failed to update recent clipboard candidates", e)
                }
            }
        }

        attribute?.let { updateEnterKeyText(it) }
    }

    /**
     * 发布近期剪贴板候选：先同步展示规则拆分结果，再异步用系统 TextClassifier
     * 识别实体（电话/日期/金额/URL 等）刷新候选，系统不可用或失败时保持规则结果。
     */
    private fun publishRecentClipboardCandidates(
        items: List<ClipboardItem>,
        resetComposition: Boolean,
    ) {
        clipboardEntityJob?.cancel()
        val base = ClipboardCandidateBuilder.build(items)
        applyRecentClipboardCandidates(base, resetComposition)
        if (items.none { !it.isImage && it.text.length >= 2 }) return
        clipboardEntityJob = serviceScope.launch {
            val spans = ClipboardEntityExtractor.extract(this@XimeInputMethodService, items)
            if (spans.isEmpty()) return@launch
            val enhanced = ClipboardCandidateBuilder.build(items, spans)
            if (enhanced == base) return@launch
            recentClipboardCandidatesState.value = enhanced
            // 仅当候选栏仍展示剪贴板时刷新，避免覆盖用户正在打字的候选
            if (candidateState.value.isShowingRecentClipboard) {
                candidateState.value = candidateState.value.copy(candidates = enhanced.map { it.label })
            }
        }
    }

    private fun applyRecentClipboardCandidates(
        candidates: List<ClipboardCandidate>,
        resetComposition: Boolean,
    ) {
        recentClipboardCandidatesState.value = candidates
        if (candidates.isEmpty()) {
            if (candidateState.value.isShowingRecentClipboard) {
                candidateState.value = candidateState.value.copy(
                    candidates = emptyList(),
                    candidateComments = emptyList(),
                    isShowingRecentClipboard = false,
                    candidateActions = emptyList()
                )
            }
            return
        }
        if (resetComposition) {
            // 清空Rime联想词等
            rimeEngine.clearComposition()
            candidateState.value = candidateState.value.copy(
                candidates = candidates.map { it.label },
                candidateComments = emptyList(),
                inputText = "",
                isComposing = false,
                associationCandidates = emptyList(),
                isShowingRecentClipboard = true
            )
        } else {
            candidateState.value = candidateState.value.copy(
                candidates = candidates.map { it.label },
                candidateComments = emptyList(),
                isShowingRecentClipboard = true
            )
        }
    }
    
    private val highlightIndex = mutableIntStateOf(0)

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        info?.let { updateEnterKeyText(it) }
        hasHardwareKeyboard = SettingsPreferences.isHardwareKeyboardDetectionEnabled(this) &&
            resources.configuration.keyboard != android.content.res.Configuration.KEYBOARD_NOKEYS
        applyCompactMode()
        applyWindowBackground()
        updateCursorUpdateMonitoring()
    }

    /** 根据当前硬件键盘状态管理光标位置更新监听。 */
    private fun updateCursorUpdateMonitoring() {
        currentInputConnection?.requestCursorUpdates(
            if (hasHardwareKeyboard) {
                InputConnection.CURSOR_UPDATE_MONITOR or InputConnection.CURSOR_UPDATE_IMMEDIATE
            } else {
                0
            }
        )
    }

    private var anchorCoords = floatArrayOf(0f, 0f, 0f, 0f)

    override fun onUpdateCursorAnchorInfo(info: CursorAnchorInfo) {
        if (!hasHardwareKeyboard) return
        try {
            val bounds = info.getCharacterBounds(0)
            if (bounds != null) {
                anchorCoords[0] = bounds.left
                anchorCoords[1] = bounds.bottom
                anchorCoords[2] = bounds.left
                anchorCoords[3] = bounds.top
            } else {
                anchorCoords[0] = info.insertionMarkerHorizontal
                anchorCoords[1] = info.insertionMarkerBottom
                anchorCoords[2] = info.insertionMarkerHorizontal
                anchorCoords[3] = info.insertionMarkerTop
            }
            if (anchorCoords.any(Float::isNaN)) return
            info.matrix.mapPoints(anchorCoords)
            val screenY = anchorCoords[1].toInt().coerceIn(0, resources.displayMetrics.heightPixels)
            val screenX = anchorCoords[0].toInt().coerceIn(0, resources.displayMetrics.widthPixels)
            uiState.value = uiState.value.copy(
                cursorX = screenX,
                cursorY = screenY,
                cursorVisible = true,
            )
        } catch (e: Exception) {
            FileLogger.e(TAG, "onUpdateCursorAnchorInfo failed", e)
        }
    }

    /** onUpdateSelection 重入闸门（见 SelectionUpdateGate）。 */
    private val selectionUpdateGate = SelectionUpdateGate()

    /** 自身写入引起的光标位移识别（见 [SelfWriteCaretGuard]）。 */
    private val selfWriteCaret = SelfWriteCaretGuard()

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        // 自身写入 InputConnection 会同步触发本回调，处理中直接忽略，避免递归
        if (!selectionUpdateGate.tryEnter()) return
        try {
            // 自身写入（上屏/删除）回传的光标变化：不是用户移动光标，不清组合态
            if (selfWriteCaret.consumedBySelfWrite(
                    oldSelStart, newSelStart, android.os.SystemClock.uptimeMillis()
                )
            ) {
                return
            }
            if (!shouldBreakCompositionOnSelectionChange(
                    oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd
                )
            ) {
                return
            }
            if (!hasPendingComposition()) return
            FileLogger.i(
                TAG,
                "onUpdateSelection: 丢弃待上屏组合态 ($oldSelStart,$oldSelEnd)->($newSelStart,$newSelEnd)"
            )
            breakPendingCompositionForCaretMove(newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        } finally {
            selectionUpdateGate.exit()
        }
    }

    /** 是否存在未上屏的组合态（输入框 composing / t9 半提交 / 引擎输入）。 */
    private fun hasPendingComposition(): Boolean {
        val state = candidateState.value
        return inputBoxComposingActive ||
            t9PartialSegments.isNotEmpty() ||
            state.isComposing ||
            state.preeditText.isNotEmpty() ||
            rimeEngine.getInput().isNotEmpty()
    }

    /**
     * 光标移动后丢弃未上屏组合态：引擎输入 / t9 半提交 / 输入框编码全部作废，
     * 下一键从新光标处重新开始，避免旧编码与新输入合并上屏到错误位置。
     */
    private fun breakPendingCompositionForCaretMove(
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ) {
        keyRouter.postRimeJob {
            rimeEngine.clearComposition()
            withContext(Dispatchers.Main) {
                mainHandler.post { updateUI() }
            }
        }
        t9PartialSegments.clear()
        val ic = currentInputConnection
        val wasInputBoxComposing = inputBoxComposingActive
        inputBoxComposingActive = false
        val restoreCaret = restoreCaretAfterInputBoxComposingRemoval(
            newSelStart, newSelEnd, candidatesStart, candidatesEnd
        )
        if (wasInputBoxComposing && ic != null && restoreCaret != null) {
            // 编码在输入框里以 composing 区域存在：setComposingText("") 原地删除（丢弃），
            // 随后把被带到编码起点的光标恢复到用户点击位置
            ic.beginBatchEdit()
            try {
                ic.setComposingText("", 0)
                ic.finishComposingText()
                ic.setSelection(restoreCaret, restoreCaret)
            } finally {
                ic.endBatchEdit()
            }
        } else {
            // 无组合区可删/拖动选区：只 finish 不定案清空（setComposingText("") 会误删光标处选区）
            ic?.finishComposingText()
        }
        uiState.value = uiState.value.copy(
            t9ResetSignal = uiState.value.t9ResetSignal + 1,
            t9RightCandidateSelectedCount = 0,
            t9SelectedCandidatePinyin = ""
        )
        candidateState.value = candidateState.value.copy(
            candidates = emptyList(),
            candidateComments = emptyList(),
            inputText = "",
            preeditText = "",
            isComposing = false,
            associationCandidates = emptyList(),
            hasNextPage = false,
            hasPrevPage = false,
            candidateActions = emptyList(),
            preeditCaretPos = -1
        )
    }

    override fun onEvaluateFullscreenMode(): Boolean {
        return false
    }

    override fun onEvaluateInputViewShown(): Boolean {
        return true
    }

    override fun onShowInputRequested(flags: Int, configChange: Boolean): Boolean {
        return true
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        // sysNight 来自系统新配置，resNight 是 service 实际读到的值；深浅色跟随失效时两者会不一致
        val sysNight = newConfig.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK
        val resNight =
            resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK
        FileLogger.i(TAG, "onConfigurationChanged: sysNight=$sysNight resNight=$resNight darkMode=${uiState.value.darkMode}")
        val localeChanged = newConfig.locales != lastLocales
        lastLocales = newConfig.locales
        hasHardwareKeyboard = SettingsPreferences.isHardwareKeyboardDetectionEnabled(this) &&
            newConfig.keyboard != android.content.res.Configuration.KEYBOARD_NOKEYS
        super.onConfigurationChanged(newConfig)
        if (newConfig.screenWidthDp > newConfig.screenHeightDp) {
            closeToolPanel()
        }
        applyCompactMode()
        loadDarkModePreference()
        applyWindowBackground()
        updateCursorUpdateMonitoring()
        // 折叠屏切换内外屏会跨手机 / 平板档：仅在设备档真正变化时后台重载键盘配置，
        // configVersion 驱动键盘重组；普通旋转 / 深色模式等配置变化不触发解析。
        if (KeysConfigHelper.isConfigLoaded() && KeysConfigHelper.needsDeviceModeReload(this@XimeInputMethodService)) {
            serviceScope.launch(Dispatchers.IO) {
                KeysConfigHelper.loadConfig(this@XimeInputMethodService)
            }
        }
        if (localeChanged) {
            // 系统语言变化：刷新全局取词并重建键盘，Compose 才能取到新语言资源
            com.kingzcheung.xime.i18n.UiText.init(AppLocale.wrap(this))
            if (isInputViewShown) setInputView(onCreateInputView())
        }
    }

    internal fun applyWindowBackground() {
        val state = uiState.value
        val isDark = isDarkTheme()
        try {
            val theme = com.kingzcheung.xime.ui.theme.KeyboardThemes.getThemeById(state.themeId)
            // 图片背景无法映射到 window 层，用主题主色作为导航栏/窗口兜底色；
            // solid / gradient 用解析出的键盘背景兜底色。
            val bgColor = if (theme.keyboardBackground?.type == "image") {
                com.kingzcheung.xime.ui.theme.KeyboardThemes.getPrimaryColor(state.themeId, isDark)
            } else {
                com.kingzcheung.xime.ui.theme.KeyboardThemes.getKeyboardBackgroundColor(state.themeId, isDark)
            }
            val argb = (bgColor.alpha * 255).toInt() shl 24 or
                (bgColor.red * 255).toInt() shl 16 or
                (bgColor.green * 255).toInt() shl 8 or
                (bgColor.blue * 255).toInt()
            window.window?.let { win ->
                if (state.isCompact) {
                    // 硬件键盘候选栏模式：窗口透明
                    win.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
                    win.setDimAmount(0f)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                        win.setNavigationBarColor(android.graphics.Color.TRANSPARENT)
                    }
                } else if (state.isFloatingMode) {
                    win.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
                    win.setDimAmount(0f)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                        win.setNavigationBarColor(android.graphics.Color.TRANSPARENT)
                    }
                } else {
                    // 非浮动模式：参考成熟输入法 FULL 方案的背景/高度布局。
                    // 1) edge-to-edge：窗口绘制到系统导航栏后面，键盘背景（渐变/图片）可延伸到底部；
                    // 2) 窗口背景透明：键盘内容由 Compose 绘制，键盘上方露出应用内容而不是白色/主题色块；
                    // 3) 导航栏透明 + 关闭强制对比度：底部导航栏区域由键盘背景覆盖，不会露出系统白色。
                    androidx.core.view.WindowCompat.setDecorFitsSystemWindows(win, false)
                    win.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
                    win.setDimAmount(0f)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        win.isNavigationBarContrastEnforced = false
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                        win.setNavigationBarColor(android.graphics.Color.TRANSPARENT)
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    win.decorView?.let { decor ->
                        val controller = androidx.core.view.WindowInsetsControllerCompat(win, decor)
                        controller.isAppearanceLightNavigationBars = !isDark
                    }
                }
                // setDecorFitsSystemWindows(false) 后必须重新分发 insets，
                // 否则 onApplyWindowInsets 不会触发、底部导航栏高度检测不到。
                win.decorView?.requestApplyInsets()
            }
        } catch (e: Exception) {
            FileLogger.e(TAG, "applyWindowBackground failed", e)
        }
        applyGlassWindow()
    }

    /**
     * 把玻璃参数下发到窗口：窗口高度、模糊半径、底色着色、键盘窗口高度。
     *
     * 系统窗口模糊只对浮动窗口开放，输入法窗口类型（TYPE_INPUT_METHOD）拿不到，
     * 所以在多数机型上 `blur_radius` 只会被写入、不会真的糊；透明度与圆角不受影响。
     */
    private fun applyGlassWindow() {
        if (!KeyboardGlass.isSupported()) return
        // 改完 xime.custom.yaml 回手机不重启也能生效
        com.kingzcheung.xime.settings.KeysConfigHelper.refreshGlassConfig(this)
        val win = window.window ?: return
        val state = uiState.value
        val blurActive = KeyboardGlass.isBlurActive(this) && !state.isFloatingMode && !state.isCompact
        val glassCfg = com.kingzcheung.xime.settings.KeysConfigHelper.getKeyboardGlass()
        val radius = if (blurActive) glassCfg.background.blurRadius else 0
        if (appliedBlurRadius != radius) {
            win.setBackgroundBlurRadius(radius)
            appliedBlurRadius = radius
        }
        // 窗口底色的用途：Compose 只画键盘内容区，窗口比内容高出来的部分（导航栏、顶部圆角外）
        // 由这层底色兜住，颜色必须和键盘底色一致，否则边角会露出另一种颜色。
        val tint = if (glassCfg.background.alphaFor(isDarkTheme()) < 100) {
            val bg = com.kingzcheung.xime.ui.theme.KeyboardThemes
                .getKeyboardBackgroundColor(state.themeId, isDarkTheme())
            val a = glassCfg.background.alphaFor(isDarkTheme())
            android.graphics.Color.argb(
                a * 255 / 100,
                (bg.red * 255).toInt(),
                (bg.green * 255).toInt(),
                (bg.blue * 255).toInt(),
            )
        } else {
            android.graphics.Color.TRANSPARENT
        }
        if (appliedTint != tint) {
            win.setBackgroundDrawable(buildWindowBackground(tint))
            appliedTint = tint
        }
        applyKeyboardWindowHeight(blurActive)
        val dark = isDarkTheme()
        val alpha = glassCfg.background.alphaFor(dark) / 100f
        val keyAlpha = glassCfg.key.alphaFor(dark) / 100f
        if (state.glassAlpha != alpha || state.glassKeyAlpha != keyAlpha) {
            uiState.value = state.copy(glassAlpha = alpha, glassKeyAlpha = keyAlpha)
        }
    }

    /**
     * 窗口底色：配了顶部圆角时用 GradientDrawable，四角才不会露出方角着色层。
     * 顺序是 [左上x,左上y, 右上x,右上y, 右下x,右下y, 左下x,左下y]。
     */
    private fun buildWindowBackground(color: Int): android.graphics.drawable.Drawable {
        val radiusDp = com.kingzcheung.xime.settings.KeysConfigHelper
            .getKeyboardGlass().background.cornerRadius
        if (radiusDp <= 0) return android.graphics.drawable.ColorDrawable(color)
        val px = radiusDp * resources.displayMetrics.density
        return android.graphics.drawable.GradientDrawable().apply {
            setColor(color)
            cornerRadii = floatArrayOf(px, px, px, px, 0f, 0f, 0f, 0f)
        }
    }

    /** 窗口高度跟随键盘内容高度；模糊关闭时恢复全屏（内容仍贴底，不影响 insets）。 */
    private fun applyKeyboardWindowHeight(active: Boolean) {
        val win = window.window ?: return
        val target: Int = if (active && keyboardContentHeightPx > 0) keyboardContentHeightPx
        else android.view.ViewGroup.LayoutParams.MATCH_PARENT
        if (win.attributes.height != target) {
            win.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, target)
        }
    }

    private fun applyCompactMode() {
        val current = uiState.value
        val detectionEnabled = SettingsPreferences.isHardwareKeyboardDetectionEnabled(this)
        val isCompact = detectionEnabled && hasHardwareKeyboard
        FileLogger.i(
            TAG,
            "applyCompactMode: keyboardCfg=${keyboardConfigName(resources.configuration.keyboard)}, " +
                "hasHardwareKeyboard=$hasHardwareKeyboard, isCompact=$isCompact (was ${current.isCompact})"
        )
        if (current.isCompact != isCompact) {
            uiState.value = current.copy(isCompact = isCompact)
            if (isCompact) {
                window.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
            }
        }
    }

    private fun keyboardConfigName(value: Int): String = when (value) {
        android.content.res.Configuration.KEYBOARD_UNDEFINED -> "UNDEFINED"
        android.content.res.Configuration.KEYBOARD_NOKEYS -> "NOKEYS"
        android.content.res.Configuration.KEYBOARD_QWERTY -> "QWERTY"
        android.content.res.Configuration.KEYBOARD_12KEY -> "12KEY"
        else -> "UNKNOWN($value)"
    }

    private fun updateEnterKeyText(editorInfo: EditorInfo) {
        val imeOptions = editorInfo.imeOptions
        val action = imeOptions and EditorInfo.IME_MASK_ACTION
        val noEnterAction = imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0
        val enterText = when {
            noEnterAction -> tr(R.string.s_huanxing)
            action == EditorInfo.IME_ACTION_GO -> tr(R.string.s_qianwang)
            action == EditorInfo.IME_ACTION_SEARCH -> tr(R.string.s_sousuo)
            action == EditorInfo.IME_ACTION_SEND -> tr(R.string.s_fasong)
            action == EditorInfo.IME_ACTION_NEXT -> tr(R.string.s_xiayixiang)
            action == EditorInfo.IME_ACTION_DONE -> tr(R.string.s_wancheng)
            else -> tr(R.string.s_huanxing)
        }
        uiState.value = uiState.value.copy(enterKeyText = enterText)
    }

    override fun onFinishInput() {
        super.onFinishInput()
        inlineSuggestionManager?.clear()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        editorPassword = false
        // 会话结束：引擎 ascii 归位基准态（默认中文或用户记忆），临时态不跨会话残留
        asciiModeController.restoreDefaultChoice()
        clearInputState()
        clipboardEntityJob?.cancel()
        recentClipboardCandidatesState.value = emptyList()
    }
    
    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        // 手写模型轻量，按"用键盘时加载、键盘收起即卸载"管理：输入会话结束
        // （收起键盘/焦点离开）即释放，:inference 侧同步卸载模型；未初始化时
        // release() 幂等空操作。下次落笔由 predict 自愈或布局重建重载。
        com.kingzcheung.xime.handwriting.HandwritingEngine.release()
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        clearInputState()
        clipboardEntityJob?.cancel()
        recentClipboardCandidatesState.value = emptyList()
        // 键盘隐藏时重置快捷发送表单临时态：表单开启状态下直接隐藏键盘（未走 onClose）
        // 会把 showQuickSendForm 残留到下次弹窗，候选栏上方渲染出残留表单背景造成遮挡；
        // 回车键文案也需一并还原（打开表单时被改为"确定"）。
        if (uiState.value.showQuickSendForm || uiState.value.quickSendFormFocused) {
            uiState.value = uiState.value.copy(
                showQuickSendForm = false,
                quickSendFormFocused = false,
                quickSendCodeFocused = false,
                quickSendEditingItemId = null,
                quickSendEditingItemText = "",
                quickSendEditingItemCode = "",
                enterKeyText = tr(R.string.s_fasong),
            )
            QuickSendFormEditTextHolder.editText = null
            QuickSendFormCodeEditTextHolder.editText = null
        }
    }

    override fun onWindowShown() {
        super.onWindowShown()
        // 键盘弹出时对比系统取色与缓存的动态主题色，壁纸取色变化则重建主题并热更新 UI。
        // 每次弹出只做两次资源读取对比，取色未变时零成本。
        KeyboardThemes.refreshDynamicSchemes(this)
        clipboardSyncBridge?.pullOnce()
    }
    
    private fun clearInputState() {
        closeToolPanel()
        // 输入会话结束：关闭残留的面板页面（表情/符号等 overlay），
        // 避免下次键盘弹出时在候选栏上方渲染上次的面板背景
        var page = keyboardViewModel.page.value
        while (page is com.kingzcheung.xime.keyboard.KeyboardPage.Overlay) {
            keyboardViewModel.closeOverlay()
            page = keyboardViewModel.page.value
        }
        calculatorEngine.clear()
        rimeEngine.clearComposition()
        t9PartialSegments.clear()
        // 输入法隐藏/结束输入：静默停止语音会话，丢弃未识别文本，避免迟到结果写入新输入框
        if (uiState.value.isVoiceMode || voiceRecordingStarted) {
            voiceRecognitionHandler.abandonSession()
            voiceRecognitionHandler.stopRecognition()
            voiceRecognitionHandler.cancelPreStart()
            isTrackingVoiceButtons = false
            voiceRecordingStarted = false
            voiceAmplitudeState.floatValue = 0f
            uiState.value = uiState.value.copy(
                isVoiceMode = false,
                voiceSticky = false,
                voiceButtonState = VoiceButtonState(),
                voiceRecognitionState = RecognitionState.IDLE,
                voiceRecognizedText = "",
                voiceAmplitude = 0f
            )
            keyboardViewModel.exitVoice()
        }
        uiState.value = uiState.value.copy(
            t9ResetSignal = uiState.value.t9ResetSignal + 1,
            t9RightCandidateSelectedCount = 0,
            t9SelectedCandidatePinyin = ""
        )
        candidateState.value = candidateState.value.copy(
            candidates = emptyList(),
            candidateComments = emptyList(),
            inputText = "",
            isComposing = false,
            isShowingRecentClipboard = false,
            associationCandidates = emptyList(),
            pendingEnglishText = "",
            hasNextPage = false,
            hasPrevPage = false,
            englishReplaceSupported = true,
            candidateActions = emptyList()
        )
        endComposingInputBox()
    }

    /**
     * 输入框是否存在 IME 写入的 composing 区域（拼音编码回显 / 语音识别临时文本）。
     * Android 无法查询宿主编辑器的 composing 状态，由写入点主动标记。
     */
    private var inputBoxComposingActive = false

    /** 标记刚向输入框写入了 composing 文本（showInputBoxComposition / 语音 partial）。 */
    internal fun markInputBoxComposing() {
        inputBoxComposingActive = true
    }

    /**
     * 清理输入框中的 composing 区域（未上屏的拼音编码 / 语音临时文本）。
     *
     * 无论输入位置设置（输入框/候选栏）都执行。
     * 注意：composing 区域不存在时 [InputConnection.setComposingText] 并非空操作——
     * 它会在光标处"插入"空串，光标处有选中文字时等于删除整个选区
     * （收起键盘/焦点切换误删选中文字的根因）。因此仅在标记过 composing 时才清空，
     * 否则只调用 finishComposingText（无 composing 时是无害空操作，仅兜底清理残留 span）。
     */
    internal fun endComposingInputBox() {
        currentInputConnection?.let {
            if (inputBoxComposingActive) {
                it.setComposingText("", 0)
                it.finishComposingText()
            } else {
                it.finishComposingText()
            }
        }
        inputBoxComposingActive = false
    }

    internal fun isSecretEditor(): Boolean = editorSecret

    /**
     * 当前宿主是否支持英文候选的"回删替换"机制。
     *
     * 英文直接上屏模式下，选中候选词需要 deleteSurroundingText 回删已上屏编码再提交候选词；
     * 终端等受限宿主对该能力（含文本探测接口）通常不支持，探针返回 null。
     * 此类宿主直接不提供英文联想候选。
     */
    internal fun supportsEnglishCandidateReplace(): Boolean {
        val ic = currentInputConnection ?: return false
        return runCatching { ic.getTextBeforeCursor(1, 0) != null }.getOrDefault(false)
    }

    override fun onDestroy() {
        super.onDestroy()
        blurEnabledListener?.let { listener ->
            runCatching {
                getSystemService(android.view.WindowManager::class.java)
                    ?.removeCrossWindowBlurEnabledListener(listener)
            }
        }
        blurEnabledListener = null
        sharedPrefsListener?.let {
            SettingsPreferences.getPrefsPublic(this).unregisterOnSharedPreferenceChangeListener(it)
        }
        RimeEngine.setDeploymentCallback { _, _ -> }
        stopClipboardSync()
        if (::clipboardManager.isInitialized) {
            clipboardManager.release()
        }
        _viewModelStore.clear()
        feedbackManager.release()
        rimeEngine.destroy()
        AssociationManager.release()
        voiceRecognitionHandler.release()
        com.kingzcheung.xime.handwriting.HandwritingEngine.release()
        ExtensionManager.release()
        serviceScope.cancel()
        keyProcessingDispatcher.close()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
    }
    
    internal fun hideKeyboard() {
        clearInputState()
        requestHideSelf(0)
    }
    
    internal fun updateUI() {
        val composition = rimeEngine.getComposition()
        // 候选词变换（hotPath 插件能力）：仅 key-processing 线程同步等插件（至多 15ms），
        // 主线程调用点（联想上屏/光标移动/剪贴板点选后的刷新）一律跳过——主线程永不等待插件；
        // 这些调用点组合态已清空（input 为空），正常不触发，Looper 判定仅为防御
        val transformed = if (composition.input.isNotEmpty() &&
            android.os.Looper.myLooper() != android.os.Looper.getMainLooper()
        ) {
            candidateTransform.transform(
                inputText = composition.input,
                preedit = composition.preedit,
                engineCandidates = composition.candidates.toList(),
                asciiMode = composition.isAsciiMode,
            )
        } else {
            null
        }
        if (transformed != null) {
            sessionController.applyComposition(
                composition.copy(candidates = transformed.candidates.toTypedArray()),
                transformed.actions
            )
        } else {
            sessionController.applyComposition(composition)
        }
    }

    /**
     * 用户开始输入时清除候选栏中的 inline suggestions，让位于正常输入候选。
     */
    internal fun dismissInlineSuggestions() {
        inlineSuggestionManager?.clear()
    }


    

    override fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        if (!SettingsPreferences.isInlineAutofillSuggestionsEnabled(this)) return null
        if (inlineSuggestionManager == null) return null
        updateInlineSuggestionTheme()
        val result = inlineSuggestionManager.onCreateInlineSuggestionsRequest(uiExtras)
        return result
    }

    override fun onInlineSuggestionsResponse(response: InlineSuggestionsResponse): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        return inlineSuggestionManager?.onInlineSuggestionsResponse(response) ?: false
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun updateInlineSuggestionTheme() {
        val state = uiState.value
        val isDark = when (state.darkMode) {
            1 -> true
            2 -> (resources.configuration.uiMode.and(
                android.content.res.Configuration.UI_MODE_NIGHT_MASK
            )) == android.content.res.Configuration.UI_MODE_NIGHT_YES
            else -> false
        }
        val t = com.kingzcheung.xime.ui.theme.KeyboardThemes
        inlineSuggestionManager?.apply {
            val c = t.getCandidateTextColor(state.themeId, isDark)
            candidateTextColorArgb = (c.alpha * 255).toInt() shl 24 or
                (c.red * 255).toInt() shl 16 or
                (c.green * 255).toInt() shl 8 or
                (c.blue * 255).toInt()
            val label = c.copy(alpha = 0.6f)
            labelTextColorArgb = (label.alpha * 255).toInt() shl 24 or
                (label.red * 255).toInt() shl 16 or
                (label.green * 255).toInt() shl 8 or
                (label.blue * 255).toInt()
            isDarkTheme = isDark
        }
    }

    override fun onComputeInsets(outInsets: Insets) {
        val state = uiState.value
        if (state.isCompact) {
            try {
                val decor = window.window?.decorView
                if (decor != null) {
                    val navBarBg = decor.findViewById<View>(android.R.id.navigationBarBackground)
                    val navBarH = navBarBg?.height ?: 0
                    val h = (decor.height - navBarH).coerceAtLeast(0)
                    outInsets.contentTopInsets = h
                    outInsets.visibleTopInsets = h
                    outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_VISIBLE
                    return
                }
            } catch (_: Exception) { }
            super.onComputeInsets(outInsets)
        } else if (state.isFloatingMode) {
            outInsets.apply {
                contentTopInsets = resources.displayMetrics.heightPixels
                visibleTopInsets = resources.displayMetrics.heightPixels
                touchableInsets = Insets.TOUCHABLE_INSETS_REGION
                // 卡片矩形以 onCardPositioned 实测（窗口坐标）为唯一真源；
                // 首帧实测前用 FloatingCardGeometry 兜底推算。此前在这里按
                // "0.85×窗口宽 + 公式卡高"重推，横屏下宽度直接错（0.85×长边
                // ≠ 实际 0.85×短边）、高度随公式值漂移，触摸区与卡片错位。
                val bounds = floatingCardBounds?.takeIf { it.heightPx > 0 } ?: run {
                    val density = resources.displayMetrics.density
                    val decor = window.window?.decorView
                    val windowWidthPx = decor?.width?.takeIf { it > 0 }
                        ?: resources.displayMetrics.widthPixels
                    val statusBarHeightDp = tryGetStatusBarHeightDp(this@XimeInputMethodService, window.window)
                    val windowHeightPx = (resources.displayMetrics.heightPixels -
                        (statusBarHeightDp * density).toInt()).coerceAtLeast(1)
                    val config = resources.configuration
                    val portraitWidthDp = minOf(config.screenWidthDp, config.screenHeightDp)
                    FloatingCardGeometry.fallbackBounds(
                        windowWidthPx = windowWidthPx,
                        windowHeightPx = windowHeightPx,
                        offsetXdp = state.floatingOffsetX,
                        offsetYdp = state.floatingOffsetY,
                        cardWidthDp = FloatingCardGeometry.cardWidthDp(portraitWidthDp),
                        cardHeightDp = FloatingCardGeometry.fallbackCardHeightDp(
                            SettingsPreferences.getKeyboardHeightDp(this@XimeInputMethodService, false)
                                .coerceAtMost((config.screenHeightDp * 8) / 10),
                            state.keyboardBottomPaddingDp,
                        ),
                        density = density,
                    )
                }
                touchableRegion.set(bounds.left, bounds.top, bounds.right, bounds.bottom)
            }
        } else {
            // 非浮动模式：窗口全屏，容器物理高度 = Compose 内容总高（含底部留白），
            // 容器在窗口内底部对齐（gravity BOTTOM）。
            // contentTopInsets 直接用容器顶部在窗口中的 y 同步计算：
            // 容器高度变化（面板撑高/收起）→ View relayout → traversal → 本方法
            // 自动以新几何重算并上报，无需 hack；窗口全屏时 super 会误判键盘占满
            // 全屏导致布局下沉，故必须显式报告容器顶部。
            if (::keyboardContainer.isInitialized && keyboardContainer.height > 0) {
                val loc = IntArray(2)
                keyboardContainer.getLocationInWindow(loc)
                val topPx = loc[1].coerceAtLeast(0)
                outInsets.contentTopInsets = topPx
                outInsets.visibleTopInsets = topPx
                outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_VISIBLE
            } else {
                super.onComputeInsets(outInsets)
            }
        }
    }

    /** 插件下行事件投递器（input_changed / text_committed，敏感输入豁免）。 */
    internal val pluginEvents = PluginEventDispatcher(this)

    /** 候选词变换协调器（插件 candidate_transform 能力，hotPath：key-processing 线程同步调用）。 */
    internal val candidateTransform = CandidateTransformCoordinator(this)

    override fun commitText(text: String) {
        commitTextAndPredict(text, isPaste = false)
    }

    /**
     * 粘贴性质上屏（键盘剪贴板点选/编辑面板提交）：与 [commitText] 相同的上屏与
     * 联想行为，但 text_committed 事件带 is_paste 标记——事件语义是"文本上屏"
     * （照常投递给所有订阅插件），是否把粘贴计入打字量由插件自行决定
     * （typing-stats 过滤，用户反馈"一天一万多字"的主要来源即长文本粘贴）。
     */
    internal fun commitPastedText(text: String) {
        commitTextAndPredict(text, isPaste = true)
    }

    private fun commitTextAndPredict(text: String, isPaste: Boolean) {
        commitTextSilently(text, isPaste)
        // 空串上屏不改变上下文，跳过本轮推理。空格/标点/数字仍要进入：预测入口会判定
        // 上下文无效并清空候选栏（见 PredictionManager.isValidPredictionContext）。
        if (isChineseMode && text.isNotEmpty()) {
            mainHandler.post {
                if (!uiState.value.isAsciiMode) {
                    getPredictionFromPlugin(predictionContext())
                }
            }
        }
    }

    /**
     * 联想上下文：优先取输入框光标前的真实文本（编辑既有内容、跨输入法切换也能接上），
     * 取不到时退回本会话已上屏缓冲。
     *
     * 长度按模型上下文给（v2：64 token ≈ 90–100 字），由引擎再按 token 上限截断；
     * 密码/终端类输入框不读输入框内容。
     */
    private fun predictionContext(): String {
        var fromField = false
        val context = if (!editorSecret) {
            val before = runCatching {
                currentInputConnection?.getTextBeforeCursor(PREDICTION_CONTEXT_CHARS, 0)?.toString()
            }.getOrNull()
            if (!before.isNullOrBlank()) {
                fromField = true
                before
            } else {
                predictionManager.lastCommittedText
            }
        } else {
            predictionManager.lastCommittedText
        }
        debugLog("predictionContext: ${context.length} chars, field=$fromField")
        return context
    }

    /**
     * 快捷发送表单内退格：按焦点路由到文本框/触发编码框，删除光标前字符或选区。
     * 与原行为对齐：表单显示即处理（未聚焦时删文本框），焦点在编码框时删编码框。
     * 需在主线程调用；返回 false 表示表单未显示（调用方继续常规退格流程）。
     */
    internal fun deleteInQuickSendForm(): Boolean {
        if (!uiState.value.showQuickSendForm) return false
        val et = if (uiState.value.quickSendFormFocused && uiState.value.quickSendCodeFocused)
            QuickSendFormCodeEditTextHolder.editText
        else QuickSendFormEditTextHolder.editText
        et?.let { box ->
            val start = box.selectionStart.coerceAtLeast(0)
            val end = box.selectionEnd.coerceAtLeast(start)
            if (end > start) {
                box.text?.delete(start, end)
                try { box.setSelection(start) } catch (_: Exception) {}
            } else if (start > 0) {
                box.text?.delete(start - 1, start)
                try { box.setSelection(start - 1) } catch (_: Exception) {}
            }
        }
        return true
    }

    /**
     * 静默上屏：与 [commitText] 相同的落盘路径（内部编辑器重定向、InputConnection、
     * text_committed 事件、联想上下文/输入统计），但不触发联想推理。
     * 手写叠写自动上屏/替换使用——笔画替换频率高，逐次推理既浪费又会闪烁候选栏。
     * [isPaste] 标记粘贴性质上屏，透传到 text_committed payload（见 commitPastedText）。
     * 需在主线程调用。
     */
    internal fun commitTextSilently(text: String, isPaste: Boolean = false) {
        // 会话日志：上屏文本（用于把按键序列与其最终结果对齐）
        KeyTapLogger.recordCommit(text, isPaste)
        if (uiState.value.quickSendFormFocused) {
            // 焦点在触发编码输入框时路由到编码框，否则路由到快捷发送文本框
            val codeFocused = uiState.value.quickSendCodeFocused
            mainHandler.post {
                val et = if (codeFocused) QuickSendFormCodeEditTextHolder.editText
                else QuickSendFormEditTextHolder.editText
                et?.let { box ->
                    val start = box.selectionStart.coerceAtLeast(0)
                    val textLen = text.length
                    box.text?.replace(start, box.selectionEnd.coerceAtLeast(start), text)
                    try { box.setSelection(start + textLen) } catch (_: Exception) {}
                }
            }
            return
        }
        if (uiState.value.toolPanelInputFocused) {
            mainHandler.post {
                ToolPanelEditTextHolder.editText?.let { et ->
                    val start = et.selectionStart.coerceAtLeast(0)
                    val textLen = text.length
                    et.text?.replace(start, et.selectionEnd.coerceAtLeast(start), text)
                    try { et.setSelection(start + textLen) } catch (_: Exception) {}
                }
            }
            return
        }
        // 上屏会让光标前进 text.length，属自身写入
        selfWriteCaret.noteWrite(text.length, android.os.SystemClock.uptimeMillis())
        currentInputConnection?.commitText(text, 1)

        // text_committed 事件：真实上屏才累计/投递（内部编辑器分支已在上方 return；
        // 敏感输入框（密码）不计不投；粘贴性质上屏带 is_paste 标记，见 commitPastedText；
        // 详见 PluginEventDispatcher）
        pluginEvents.onTextCommitted(text, isPaste)

        if (isChineseMode) {
            predictionManager.appendCommittedText(text)
            predictionManager.recordInput(text)
        }
    }

    /**
     * 手写活动区固化后触发一轮联想推理（基于已上屏文本）。
     * 空格/标点上屏走全量 commitText 自带推理，无需调用此方法。
     */
    internal fun finalizeHandwritingPrediction() {
        if (!isChineseMode) return
        mainHandler.post {
            if (!uiState.value.isAsciiMode) {
                getPredictionFromPlugin(predictionContext())
            }
        }
    }

    // ── 删除会话撤回（下滑撤回删除，2026-10-02）────────────────────────
    // 设计见 [deleteSessionActive] 字段注释：删除是 30ms 级热路径，只在会话首尾
    // 各读一次输入框，靠两次快照之差还原"这次删掉了什么"，写入 lastClearedText，
    // 由既有 undo_clear 分支回插，不改动撤回通道本身。

    /** 编码串是否显示在输入框内（候选栏模式需单独记编码，输入框模式已含在文本差里）。 */
    private fun isInputTextInInputBox(): Boolean =
        SettingsPreferences.getInputTextLocation(this) == SettingsPreferences.INPUT_TEXT_INPUT_BOX

    /** 读取光标前文本（受限窗口，见 [UNDO_TEXT_WINDOW]）。需主线程；读不到返回 null。 */
    private fun readTextBeforeCursorWindowed(): String? = runCatching {
        currentInputConnection?.getTextBeforeCursor(UNDO_TEXT_WINDOW, 0)?.toString()
    }.getOrNull()

    /**
     * 删除会话开始：快照光标前文本与（候选栏模式下的）编码串。
     * 会话进行中重复调用为空操作——长按连删只在按下时快照一次。
     */
    internal fun beginDeleteSession() {
        // 会话快照读写 InputConnection 与 Compose 状态，必须在主线程（dispatchKey
        // 等入口可能来自后台线程，这里兜底切主线程）。
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { beginDeleteSession() }
            return
        }
        if (deleteSessionActive) return
        val before = readTextBeforeCursorWindowed() ?: return
        deleteSessionActive = true
        deleteSessionBeforeText = before
        deleteSessionBeforeCode = if (isInputTextInInputBox()) "" else candidateState.value.inputText
    }

    /**
     * 删除会话结算：把本次删掉的内容登记为可撤回（写入 [lastClearedText]）。
     *
     * 被删内容 = 输入框前缀差 +（候选栏模式下）编码串前缀差：默认候选栏模式编码不在
     * 输入框里，长按先吃编码再吃已上屏文本，两段都要记；INPUT_TEXT_INPUT_BOX 模式编码
     * 就在输入框内，已包含在前缀差里，再拼会重复插入。
     */
    internal fun finishDeleteSession() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { finishDeleteSession() }
            return
        }
        if (!deleteSessionActive) return
        deleteSessionActive = false
        val after = readTextBeforeCursorWindowed() ?: return
        val afterCode = if (isInputTextInInputBox()) "" else candidateState.value.inputText
        val removed = DeleteUndo.removedPrefix(deleteSessionBeforeText, after) +
            DeleteUndo.removedPrefix(deleteSessionBeforeCode, afterCode)
        if (removed.isEmpty()) return
        lastClearedText = removed
        lastUndoAnchorText = after
    }

    /**
     * 撤回落点校验：光标前文本与入账时一致才允许回插（详见 [DeleteUndo.anchorMatches]）。
     * 无锚（null）时放行。需主线程。
     */
    internal fun isUndoAnchorValid(): Boolean =
        DeleteUndo.anchorMatches(lastUndoAnchorText, readTextBeforeCursorWindowed())

    /**
     * 删除光标前 count 个字符。
     * 焦点在输入法内部编辑器（快捷发送/工具面板）时作用于对应 EditText，
     * 否则作用于宿主 InputConnection。需在主线程调用。
     */
    internal fun deleteBeforeCursor(count: Int) {
        val quickSendFocused = uiState.value.quickSendFormFocused
        if (quickSendFocused || uiState.value.toolPanelInputFocused) {
            val et = when {
                quickSendFocused && uiState.value.quickSendCodeFocused ->
                    QuickSendFormCodeEditTextHolder.editText
                quickSendFocused -> QuickSendFormEditTextHolder.editText
                else -> ToolPanelEditTextHolder.editText
            }
            et?.let { box ->
                val end = box.selectionStart.coerceAtLeast(0)
                val start = (end - count).coerceAtLeast(0)
                box.text?.replace(start, end, "")
            }
            return
        }
        // 删除会让光标后退 count，属自身写入
        selfWriteCaret.noteWrite(-count, android.os.SystemClock.uptimeMillis())
        currentInputConnection?.deleteSurroundingText(count, 0)
    }

    /**
     * 光标前文本与 expected 相同时替换为 replacement，返回是否替换成功。
     * 焦点在输入法内部编辑器时作用于对应 EditText，否则宿主 InputConnection。
     * 不匹配时不做任何操作（调用方决定降级策略）。需在主线程调用。
     */
    internal fun replaceBeforeCursor(expected: String, replacement: String): Boolean {
        val quickSendFocused = uiState.value.quickSendFormFocused
        if (quickSendFocused || uiState.value.toolPanelInputFocused) {
            val et = when {
                quickSendFocused && uiState.value.quickSendCodeFocused ->
                    QuickSendFormCodeEditTextHolder.editText
                quickSendFocused -> QuickSendFormEditTextHolder.editText
                else -> ToolPanelEditTextHolder.editText
            } ?: return false
            val selStart = et.selectionStart.coerceAtLeast(0)
            val start = (selStart - expected.length).coerceAtLeast(0)
            val before = et.text?.substring(start, selStart)
            if (before != expected) return false
            et.text?.replace(start, selStart, replacement)
            try { et.setSelection(start + replacement.length) } catch (_: Exception) {}
            return true
        }
        val ic = currentInputConnection ?: return false
        val before = runCatching {
            ic.getTextBeforeCursor(expected.length, 0)?.toString()
        }.getOrNull()
        if (before != expected) return false
        var replaced = false
        // 批量替换的净光标位移 = 新长度 - 旧长度
        selfWriteCaret.noteWrite(
            replacement.length - expected.length, android.os.SystemClock.uptimeMillis()
        )
        ic.beginBatchEdit()
        try {
            replaced = ic.deleteSurroundingText(expected.length, 0)
            ic.commitText(replacement, 1)
        } finally {
            ic.endBatchEdit()
        }
        return replaced
    }

    /** 登记一次自身写入后的预期光标位移（见 [SelfWriteCaretGuard]），供直写 InputConnection 的路径调用。 */
    internal fun noteSelfWriteCaretDelta(delta: Int) {
        selfWriteCaret.noteWrite(delta, android.os.SystemClock.uptimeMillis())
    }

    /** DEL 键回退一个字符，同属自身写入。 */
    override fun sendDownUpKeyEvents(keyEventCode: Int) {
        if (keyEventCode == KeyEvent.KEYCODE_DEL) {
            selfWriteCaret.noteWrite(-1, android.os.SystemClock.uptimeMillis())
        }
        super.sendDownUpKeyEvents(keyEventCode)
    }

    
    
}
