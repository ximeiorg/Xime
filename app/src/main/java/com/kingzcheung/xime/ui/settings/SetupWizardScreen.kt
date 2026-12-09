package com.kingzcheung.xime.ui.settings

import com.kingzcheung.xime.R

import com.kingzcheung.xime.i18n.tr

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.provider.Settings
import android.util.Log
import android.view.inputmethod.InputMethodManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.twotone.Keyboard
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kingzcheung.xime.rime.RimeConfigHelper
import com.kingzcheung.xime.rime.RimeEngine
import com.kingzcheung.xime.settings.KeysConfigHelper
import com.kingzcheung.xime.settings.LayoutPresets
import com.kingzcheung.xime.settings.SchemaManager
import com.kingzcheung.xime.settings.SettingsPreferences
import com.kingzcheung.xime.scheme.SchemeStore
import com.kingzcheung.xime.ui.ContentMaxWidth
import com.kingzcheung.xime.ui.theme.KeyboardThemes
import com.kingzcheung.xime.ui.TwoPaneMinWidth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class SetupStep {
    EnableIme,
    SelectSchemas,
    SelectLayout,
    SwitchToIme
}

/** 步骤序号（0 基），用于判断完成/当前状态。 */
private val SetupStep.stepIndex: Int get() = SetupStep.entries.indexOf(this)

/** 横向指示器上的短标签。 */
private val SetupStep.shortLabel: String
    get() = when (this) {
        SetupStep.EnableIme -> tr(R.string.s_qiyong)
        SetupStep.SelectSchemas -> tr(R.string.s_xuanfangan)
        SetupStep.SelectLayout -> tr(R.string.s_buju)
        SetupStep.SwitchToIme -> tr(R.string.s_qiehuan)
    }

/** 双栏导航项标题。 */
private val SetupStep.navTitle: String
    get() = when (this) {
        SetupStep.EnableIme -> tr(R.string.s_qiyongshurufa)
        SetupStep.SelectSchemas -> tr(R.string.s_xuanzefangan)
        SetupStep.SelectLayout -> tr(R.string.s_xuanzebuju)
        SetupStep.SwitchToIme -> tr(R.string.s_qiehuanshurufa)
    }

/** 双栏导航项说明。 */
private val SetupStep.navDescription: String
    get() = when (this) {
        SetupStep.EnableIme -> tr(R.string.s_zaixitongshezhizhongqiyongxima_44550)
        SetupStep.SelectSchemas -> tr(R.string.s_xuanzebingbushushurufangan)
        SetupStep.SelectLayout -> tr(R.string.s_xuanzebuju_shuoming)
        SetupStep.SwitchToIme -> tr(R.string.s_qiehuandaoximashurufa)
    }

/** 步骤正文标题。 */
private val SetupStep.stepTitle: String
    get() = when (this) {
        SetupStep.EnableIme -> tr(R.string.s_buzhou_1_qiyongshurufa)
        SetupStep.SelectSchemas -> tr(R.string.s_buzhou_2_xuanzeshurufangan)
        SetupStep.SelectLayout -> tr(R.string.s_buzhou_3_xuanzebuju)
        SetupStep.SwitchToIme -> tr(R.string.s_buzhou_4_qiehuanshurufa)
    }

/** 正文标题：指示器已经标了步骤号，去掉「步驟 N：」前缀避免重复。 */
private fun SetupStep.contentTitle(): String = stepTitle.substringAfter('：', stepTitle)

/** 向导内主操作按钮：限制最大宽度，避免平板上被拉伸得过宽。 */
private fun Modifier.wizardButton(): Modifier =
    this.widthIn(max = 360.dp).fillMaxWidth().padding(vertical = 10.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupWizardScreen(
    visible: Boolean = true,
    onNavigateToSchemaSettings: () -> Unit,
    onCompleted: () -> Unit,
    onThemeChanged: () -> Unit = {},
) {
    var currentStep by remember { mutableStateOf(SetupStep.EnableIme) }
    var hasBeenToSettings by remember { mutableStateOf(false) }
    var deployReminder by remember { mutableStateOf<String?>(null) }
    var selectedLayout by rememberSaveable { mutableStateOf(KeyboardLayoutPreset.Default) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var imeEnabled by remember { mutableStateOf(checkImeEnabled(context)) }
    var imeSelected by remember { mutableStateOf(isXimeSelected(context)) }

    // 从设置页返回后检查已启用的方案（初始为空，用户必须主动选择）
    val enabledSchemas = remember { mutableStateOf(if (hasBeenToSettings) SchemaManager.getEnabledSchemas(context) else emptyList()) }

    // 步骤指示器可点击：只能回到已经走过的步骤，不能跳过前置步骤
    val goToStep: (SetupStep) -> Unit = { target ->
        if (target.stepIndex <= currentStep.stepIndex) currentStep = target
    }

    // 每次向导重新可见时（从设置页返回），刷新方案列表
    LaunchedEffect(visible) {
        if (visible) {
            enabledSchemas.value = SchemaManager.getEnabledSchemas(context)
            imeEnabled = checkImeEnabled(context)
            imeSelected = isXimeSelected(context)
        }
    }

    // 停在第四步且还没切过来时，轮询系统状态：用户在系统弹窗里一选，界面立即变成“已完成”
    LaunchedEffect(visible, currentStep, imeSelected) {
        if (!visible || imeSelected || currentStep != SetupStep.SwitchToIme) return@LaunchedEffect
        while (!imeSelected) {
            delay(1200)
            if (isXimeSelected(context)) imeSelected = true
        }
    }

    // 停在第一步且还没启用时，边等边轮询系统状态
    LaunchedEffect(visible, currentStep, imeEnabled) {
        if (!visible || imeEnabled || currentStep != SetupStep.EnableIme) return@LaunchedEffect
        while (!imeEnabled) {
            delay(1500)
            if (checkImeEnabled(context)) imeEnabled = true
        }
    }

    // 布局预设自带 style.color_scheme，但配置里的主题只是默认值；
    // 不写偏好项的话键盘仍用旧配色（默认布局不声明配色，保持当前主题）
    fun applyPresetColorScheme() {
        if (selectedLayout.presetAsset == null) return
        val isDark = when (SettingsPreferences.getDarkMode(context)) {
            1 -> true
            0 -> false
            else -> (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        }
        SettingsPreferences.setKeyboardTheme(
            context,
            KeysConfigHelper.loadThemeIdForMode(context, isDark),
        )
        onThemeChanged()
    }

    // 主行动作：按当前步骤推进；校验（部署产物 / 写布局）都留在这里
    fun goNext() {
        when (currentStep) {
            SetupStep.EnableIme -> {
                if (!imeEnabled) {
                    context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                } else {
                    currentStep = SetupStep.SelectSchemas
                }
            }
            SetupStep.SelectSchemas -> {
                enabledSchemas.value = SchemaManager.getEnabledSchemas(context)
                if (enabledSchemas.value.isEmpty()) return
                scope.launch {
                    // 产物校验会扫 build 目录，移到 IO 线程避免主线程卡顿
                    val complete = withContext(Dispatchers.IO) {
                        RimeConfigHelper.isDeploymentComplete(context)
                    }
                    if (!complete) {
                        deployReminder = tr(R.string.s_fanganyixuanze_danshangweibush_80e59)
                    } else {
                        deployReminder = null
                        currentStep = SetupStep.SelectLayout
                    }
                }
            }
            SetupStep.SelectLayout -> scope.launch {
                // 写文件 + 重载配置都可能读磁盘/解析 YAML，一起放到 IO 线程
                val changed = withContext(Dispatchers.IO) {
                    val applied = LayoutPresets.apply(context, selectedLayout)
                    if (applied) {
                        KeysConfigHelper.loadConfig(context)
                        KeyboardThemes.reload(context)
                    }
                    applied
                }
                if (changed) applyPresetColorScheme()
                currentStep = SetupStep.SwitchToIme
            }
            SetupStep.SwitchToIme -> {
                if (!imeSelected) {
                    // 引导切换：主按钮直接弹系统输入法选择器；用户选完轮询会自动置 imeSelected
                    (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
                        ?.showInputMethodPicker()
                    return
                }
                // 将当前方案设为第一个已启用的方案，否则 currentSchema 保持默认值 "wubi86"，
                // 用户可能根本没启用 wubi86，导致键盘无法输入中文
                val enabled = SchemaManager.getEnabledSchemas(context)
                if (enabled.isNotEmpty()) {
                    SchemeStore.setCurrent(context, enabled.first())
                }
                SettingsPreferences.setSetupCompleted(context, true)
                onCompleted()
            }
        }
    }

    if (visible) {
        // 步骤正文：手机单栏与平板双栏共用同一份内容（按钮统一在底部操作栏）
        val stepContent: @Composable (SetupStep) -> Unit = { step ->
            when (step) {
                SetupStep.EnableIme -> EnableImeStep(
                    imeEnabled = imeEnabled,
                    preview = selectedLayout,
                    onOpenSettings = {
                        context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                    }
                )
                SetupStep.SelectSchemas -> SelectSchemasStep(
                    enabledSchemas = enabledSchemas.value,
                    deployReminder = deployReminder,
                    onNavigateToSchemaSettings = {
                        hasBeenToSettings = true
                        deployReminder = null
                        onNavigateToSchemaSettings()
                    }
                )
                SetupStep.SelectLayout -> SelectLayoutStep(
                    selected = selectedLayout,
                    onSelect = { selectedLayout = it }
                )
                SetupStep.SwitchToIme -> SwitchToImeStep(
                    layout = selectedLayout,
                    imeSelected = imeSelected,
                    onShowImePicker = {
                        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
                            ?.showInputMethodPicker()
                    }
                )
            }
        }

        Scaffold(
            containerColor = MaterialTheme.colorScheme.surface,
            bottomBar = {
                WizardActionBar(
                    label = when {
                        currentStep == SetupStep.EnableIme && !imeEnabled ->
                            tr(R.string.s_quxitongshezhiqiyong)
                        currentStep == SetupStep.SwitchToIme && !imeSelected ->
                            tr(R.string.s_qiehuandaoximashurufa)
                        currentStep == SetupStep.SwitchToIme -> tr(R.string.s_wanchengshezhi)
                        else -> tr(R.string.s_xiayibu)
                    },
                    enabled = currentStep != SetupStep.SelectSchemas || enabledSchemas.value.isNotEmpty(),
                    onPrimary = ::goNext
                )
            },
            topBar = {
                TopAppBar(
                    title = { Text(tr(R.string.s_shezhixiangdao)) },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    )
                )
            }
        ) { padding ->
            val contentModifier = Modifier
                .fillMaxSize()
                .padding(padding)
            // 双栏分档按当前窗口实际宽度（BoxWithConstraints）：手机横屏（600dp+）
            // 也得双栏（左导航 + 右内容），竖屏矮视口不再被横向指示器+居中内容挤压；
            // 平板任何方向与此前一致。isTablet() 是设备分档（sw600dp，不随方向变），
            // 无法覆盖手机横屏，故不再用。
            BoxWithConstraints(modifier = contentModifier) {
                if (maxWidth >= TwoPaneMinWidth) {
                    TwoPaneWizardLayout(
                        currentStep = currentStep,
                        onStepClick = goToStep,
                        stepContent = stepContent
                    )
                } else {
                    SinglePaneWizardLayout(
                        currentStep = currentStep,
                        onStepClick = goToStep,
                        stepContent = stepContent
                    )
                }
            }
        }
    }
}

/**
 * 底部操作栏：只放当前步骤唯一的主按钮，固定在拇指区；
 * 次要操作（选择方案 / 手动切换输入法）放回正文里，不塞到屏幕边角。
 */
@Composable
private fun WizardActionBar(
    label: String,
    enabled: Boolean,
    onPrimary: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Button(
                onClick = onPrimary,
                enabled = enabled,
                modifier = Modifier
                    .widthIn(max = 360.dp)
                    .fillMaxWidth()
            ) {
                Text(label)
            }
        }
    }
}

/** 窄容器单栏：顶部横向步骤指示器 + 可滚动的步骤内容。 */
@Composable
private fun SinglePaneWizardLayout(
    currentStep: SetupStep,
    onStepClick: (SetupStep) -> Unit,
    stepContent: @Composable (SetupStep) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        HorizontalStepIndicator(
            currentStep = currentStep,
            onStepClick = onStepClick,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        )
        WizardStepHost(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            currentStep = currentStep,
            stepContent = stepContent
        )
    }
}

/** 宽容器双栏：左侧竖向步骤导航 + 右侧可滚动的步骤内容。 */
@Composable
private fun TwoPaneWizardLayout(
    currentStep: SetupStep,
    onStepClick: (SetupStep) -> Unit,
    stepContent: @Composable (SetupStep) -> Unit
) {
    Row(modifier = Modifier.fillMaxSize()) {
        // 左栏在横屏矮视口下放不下全部步骤（标题区+3 步+连接线 ≈ 340dp），
        // 与右侧内容一样允许滚动，避免被裁切
        VerticalStepNavigation(
            currentStep = currentStep,
            onStepClick = onStepClick,
            modifier = Modifier
                .width(260.dp)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
        )
        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        WizardStepHost(
            modifier = Modifier
                .fillMaxHeight()
                .weight(1f),
            currentStep = currentStep,
            stepContent = stepContent
        )
    }
}

/** 步骤内容的淡入淡出切换宿主。 */
@Composable
private fun WizardStepHost(
    modifier: Modifier,
    currentStep: SetupStep,
    stepContent: @Composable (SetupStep) -> Unit
) {
    AnimatedContent(
        targetState = currentStep,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "step_content",
        modifier = modifier
    ) { step ->
        StepPane { stepContent(step) }
    }
}

/**
 * 步骤正文容器：内容限宽居中；空间不足时可滚动。
 *
 * 用 [BoxWithConstraints] 拿到视口高度，让内容至少铺满视口以保持垂直居中，
 * 同时允许内容超出视口时滚动（横屏/小高度不再被裁切）。
 */
@Composable
private fun StepPane(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val viewportHeight = maxHeight
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = viewportHeight)
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Top
        ) {
            Column(
                modifier = Modifier.widthIn(max = ContentMaxWidth).fillMaxWidth(),
                horizontalAlignment = Alignment.Start,
                content = content
            )
        }
    }
}

/** 手机端横向步骤指示器。 */
@Composable
private fun HorizontalStepIndicator(
    currentStep: SetupStep,
    onStepClick: (SetupStep) -> Unit,
    modifier: Modifier = Modifier
) {
    val steps = SetupStep.entries
    val currentIndex = currentStep.stepIndex

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        steps.forEachIndexed { index, step ->
            val isCompleted = index < currentIndex
            val isCurrent = index == currentIndex

            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = index < currentIndex) { onStepClick(step) }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                StepBadge(
                    number = index + 1,
                    isCompleted = isCompleted,
                    isCurrent = isCurrent
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = step.shortLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isCurrent) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (index < steps.size - 1) {
                HorizontalDivider(
                    modifier = Modifier
                        .width(20.dp)
                        .padding(bottom = 20.dp),
                    color = if (index < currentIndex) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.surfaceVariant
                )
            }
        }
    }
}

/** 平板端竖向步骤导航。 */
@Composable
private fun VerticalStepNavigation(
    currentStep: SetupStep,
    onStepClick: (SetupStep) -> Unit,
    modifier: Modifier = Modifier
) {
    val steps = SetupStep.entries
    val currentIndex = currentStep.stepIndex

    Column(modifier = modifier.padding(horizontal = 24.dp, vertical = 32.dp)) {
        Text(
            text = tr(R.string.s_ximashurufa),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = tr(R.string.s_wanchengyixiabuzhoujikekaishis_a88af),
            style = MaterialTheme.typography.bodySmall,
            color = settingsSecondaryColor()
        )
        Spacer(Modifier.height(28.dp))

        steps.forEachIndexed { index, step ->
            val isCompleted = index < currentIndex
            val isCurrent = index == currentIndex

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = index < currentIndex) { onStepClick(step) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StepBadge(
                    number = index + 1,
                    isCompleted = isCompleted,
                    isCurrent = isCurrent,
                    size = 40.dp
                )
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = step.navTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                        color = if (isCurrent) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = step.navDescription,
                        style = MaterialTheme.typography.bodySmall,
                        color = settingsSecondaryColor()
                    )
                }
            }

            if (index < steps.size - 1) {
                // 竖向连接线，对齐到徽标圆心（徽标 40dp，线宽 2dp）
                Box(
                    modifier = Modifier
                        .padding(start = 19.dp, top = 4.dp, bottom = 4.dp)
                        .width(2.dp)
                        .height(32.dp)
                        .background(
                            if (index < currentIndex) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outlineVariant
                        )
                )
            }
        }
    }
}

/** 步骤序号徽标。 */
@Composable
private fun StepBadge(
    number: Int,
    isCompleted: Boolean,
    isCurrent: Boolean,
    size: Dp = 36.dp
) {
    Surface(
        shape = CircleShape,
        color = when {
            isCompleted || isCurrent -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.surfaceVariant
        },
        modifier = Modifier.size(size)
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (isCompleted) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(size * 0.5f)
                )
            } else {
                Text(
                    text = "$number",
                    color = if (isCurrent) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun EnableImeStep(
    imeEnabled: Boolean,
    preview: KeyboardLayoutPreset,
    onOpenSettings: () -> Unit
) {
    Text(
        text = SetupStep.EnableIme.contentTitle(),
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold
    )
    Spacer(Modifier.height(6.dp))
    Text(
        text = tr(R.string.s_qingzaixitongshezhizhongqiyong_f6c5a),
        style = MaterialTheme.typography.bodyMedium,
        color = settingsSecondaryColor()
    )
    Spacer(Modifier.height(20.dp))

    // 示意卡：长成系统设置里那一行的样子，用户照着找就行；点整张卡也能跳过去
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenSettings),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.TwoTone.Keyboard,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = tr(R.string.s_xima_xime),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = "com.kingzcheung.xime",
                    style = MaterialTheme.typography.bodySmall,
                    color = settingsSecondaryColor()
                )
            }
            Switch(checked = imeEnabled, onCheckedChange = null)
        }
    }

    Spacer(Modifier.height(12.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = Icons.Filled.CheckCircle,
            contentDescription = null,
            tint = if (imeEnabled) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = if (imeEnabled) tr(R.string.s_ximashurufayiqiyong)
            else tr(R.string.s_qingxianzaixitongshezhizhongqi_97b2c),
            style = MaterialTheme.typography.bodyMedium,
            color = if (imeEnabled) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.error
        )
    }

    Spacer(Modifier.height(32.dp))
    // 预览即将得到的键盘，顺便填充竖屏的大段留白
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            KeyboardLayoutPreview(preset = preview)
            Spacer(Modifier.height(8.dp))
            Text(
                text = tr(R.string.s_wanchengyulan, preview.title()),
                style = MaterialTheme.typography.labelLarge,
                color = settingsSecondaryColor(),
                modifier = Modifier.padding(horizontal = 2.dp)
            )
        }
    }
}

private fun checkImeEnabled(context: Context): Boolean {
    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        ?: return false
    return imm.enabledInputMethodList.any { it.packageName == context.packageName }
}

/** 曦码是否已经是系统当前输入法（不只是在启用列表里）。 */
private fun isXimeSelected(context: Context): Boolean {
    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        ?: return false
    val current = Settings.Secure.getString(
        context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD
    ) ?: return false
    return current.startsWith(context.packageName)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelectSchemasStep(
    enabledSchemas: List<String>,
    deployReminder: String? = null,
    onNavigateToSchemaSettings: () -> Unit
) {
    val context = LocalContext.current
    Text(
        text = SetupStep.SelectSchemas.contentTitle(),
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold
    )
    Spacer(Modifier.height(6.dp))
    Text(
        text = tr(R.string.s_dianjixiafanganniuqianwangshez_77d28),
        style = MaterialTheme.typography.bodyMedium,
        color = settingsSecondaryColor()
    )
    Spacer(Modifier.height(20.dp))

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            if (enabledSchemas.isEmpty()) {
                Text(
                    text = tr(R.string.s_qingzhishaoxuanzeyigefanganhou_e4dfa),
                    style = MaterialTheme.typography.bodyMedium,
                    color = settingsSecondaryColor()
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = tr(R.string.s_yixuanze_gefangan, enabledSchemas.size),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(Modifier.height(10.dp))
                // 已选方案直接列出来，比只给一个数字有用
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    enabledSchemas.forEach { id ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surface
                        ) {
                            Text(
                                text = SchemaManager.getSchemaDisplayName(context, id) ?: id,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
            if (deployReminder != null) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = deployReminder,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }

    Spacer(Modifier.height(4.dp))
    TextButton(onClick = onNavigateToSchemaSettings) {
        Text(tr(R.string.s_qushezhixuanzefangan))
    }
}

private suspend fun doCompile(
    context: Context,
    enabledSchemas: List<String>,
    onProgress: (String) -> Unit,
    onDone: () -> Unit,
    onError: () -> Unit
) {
    withContext(Dispatchers.IO) {
        try {
            onProgress(tr(R.string.s_zhengzaichushihuashurufayinqing))

            // 1. 初始化 Rime 引擎
            val (userDataDir, sharedDataDir) =
                RimeConfigHelper.initializeRimeDataAsync(context)
            val engine = RimeEngine.getInstance()
            engine.initialize(userDataDir, sharedDataDir)

            // 2. 部署 = 重启维护（销毁/重建会话）+ 产物校验（一步完成）
            onProgress(tr(R.string.s_zhengzaibianyiciku))
            RimeConfigHelper.ensureDeployment(context, fullCheck = true)

            onDone()
        } catch (e: Exception) {
            Log.e("SetupWizard", "Compile failed", e)
            onProgress(tr(R.string.s_cuowu, e.message))
            onError()
        }
    }
}

/** 布局预设的显示名。 */
private fun KeyboardLayoutPreset.title(): String = when (this) {
    KeyboardLayoutPreset.Default -> tr(R.string.s_buju_moren)
    KeyboardLayoutPreset.Sougou -> tr(R.string.s_buju_sougou)
    KeyboardLayoutPreset.WeType -> tr(R.string.s_buju_weixin)
    KeyboardLayoutPreset.Gboard -> tr(R.string.s_buju_gboard)
}

/** 布局预设的一句话说明。 */
private fun KeyboardLayoutPreset.summary(): String = when (this) {
    KeyboardLayoutPreset.Default -> tr(R.string.s_buju_moren_shuoming)
    KeyboardLayoutPreset.Sougou -> tr(R.string.s_buju_sougou_shuoming)
    KeyboardLayoutPreset.WeType -> tr(R.string.s_buju_weixin_shuoming)
    KeyboardLayoutPreset.Gboard -> tr(R.string.s_buju_gboard_shuoming)
}

@Composable
private fun SelectLayoutStep(
    selected: KeyboardLayoutPreset,
    onSelect: (KeyboardLayoutPreset) -> Unit
) {
    Text(
        text = SetupStep.SelectLayout.contentTitle(),
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold
    )
    Spacer(Modifier.height(16.dp))

    // 两列网格：四个布局一眼能对比，纵向也不用滚很久
    KeyboardLayoutPreset.entries.chunked(2).forEach { rowPresets ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            rowPresets.forEach { preset ->
                LayoutPresetOption(
                    preset = preset,
                    selected = preset == selected,
                    onClick = { onSelect(preset) },
                    modifier = Modifier.weight(1f)
                )
            }
            if (rowPresets.size == 1) Spacer(Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun LayoutPresetOption(
    preset: KeyboardLayoutPreset,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            Box {
                KeyboardLayoutPreview(preset = preset)
                if (selected) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(20.dp)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = preset.title(),
                fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SwitchToImeStep(
    layout: KeyboardLayoutPreset,
    imeSelected: Boolean,
    onShowImePicker: () -> Unit
) {
    Text(
        text = SetupStep.SwitchToIme.contentTitle(),
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold
    )
    Spacer(Modifier.height(6.dp))
    Text(
        text = tr(R.string.s_yiqiezhunbeijiuxu_qingqiehuand_3e15e),
        style = MaterialTheme.typography.bodyMedium,
        color = settingsSecondaryColor()
    )
    Spacer(Modifier.height(20.dp))

    // 状态卡：像系统设置那行一样，告诉用户“当前用的是谁、要切成谁”
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // 当前输入法
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.TwoTone.Keyboard,
                    contentDescription = null,
                    tint = settingsSecondaryColor(),
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = tr(R.string.s_dangqianshurufa),
                    style = MaterialTheme.typography.bodyMedium,
                    color = settingsSecondaryColor()
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (imeSelected) tr(R.string.s_xima_xime)
                    else tr(R.string.s_qitashurufa),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
            }
            Spacer(Modifier.height(10.dp))
            // 切换后：绿色对勾强调“已完成”；未切换：橙色箭头提示“还差这一步”
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (imeSelected) Icons.Filled.CheckCircle
                    else Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    tint = if (imeSelected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = tr(R.string.s_xima_xime),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (imeSelected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurface
                )
                if (imeSelected) {
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = tr(R.string.s_yiwancheng),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }

    Spacer(Modifier.height(10.dp))
    if (!imeSelected) {
        // 引导说明紧跟状态卡：主操作在底部按钮（「切换到曦码输入法」）
        Text(
            text = tr(R.string.s_qiehuanshuoming),
            style = MaterialTheme.typography.bodySmall,
            color = settingsSecondaryColor()
        )
    }

}