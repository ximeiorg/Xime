package com.kingzcheung.xime.ui.keyboard

import com.kingzcheung.xime.i18n.tr

import com.kingzcheung.xime.service.PredictionManager
import android.annotation.SuppressLint
import android.view.WindowManager
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.twotone.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import coil.compose.AsyncImage
import com.kingzcheung.xime.R
import com.kingzcheung.xime.clipboard.ClipboardItem
import com.kingzcheung.xime.keyboard.KeyboardPage
import com.kingzcheung.xime.keyboard.OverlayRoute
import com.kingzcheung.xime.keyboard.PanelType
import com.kingzcheung.xime.keyboard.ToolbarAction
import com.kingzcheung.xime.settings.CandidateCommentLayout
import com.kingzcheung.xime.settings.SettingsPreferences
import com.kingzcheung.xime.speech.RecognitionState
import com.kingzcheung.xime.ui.CLIPBOARD_CHIP_MAX_PX
import com.kingzcheung.xime.ui.rememberClipboardImageRequest
import java.io.File

@Immutable
data class CandidateBarVisuals(
    val backgroundColor: Color,
    val textColor: Color,
    val dividerColor: Color,
    val accentColor: Color = Color(0xFF1A73E8),
    val selectedTextColor: Color = Color(0xFF1A73E8),
    /** 选中候选的背景色；Unspecified 时按强调色 20% 透明派生。 */
    val selectedBackgroundColor: Color = Color.Unspecified,
    val isDarkTheme: Boolean = false,
    /** 按键底色：深色下圆形图标按钮与按键同材质（半透明白叠在键盘背景上）。 */
    val keyBgColor: Color = Color.Unspecified,
)

data class CandidateBarCallbacks(
    val onCandidateSelect: (Int) -> Unit,
    val onLogoClick: (() -> Unit)? = null,
    val onBack: (() -> Unit)? = null,
    val onHideKeyboard: (() -> Unit)? = null,
    val onShowMoreCandidates: (() -> Unit)? = null,
    val onClearAssociation: (() -> Unit)? = null,
    val onInputTextClick: (() -> Unit)? = null,
    val onAssociationSelect: ((Int) -> Unit)? = null,
    // 长按候选：抛事件给宿主（键盘视图内弹确认覆盖层，不弹独立窗口——
    // 焦点型弹窗会抢焦点导致 IME 被系统收起）。
    val onCandidateLongPress: ((Int) -> Unit)? = null,
    /** 常驻语音：点按候选栏的频谱区域结束识别（与轻触空格同一条结束路径）。 */
    val onVoiceStop: (() -> Unit)? = null
)

@Composable
fun CandidateBar(
    state: CandidateBarState,
    page: KeyboardPage = KeyboardPage.Main(com.kingzcheung.xime.keyboard.MainType.FULL),
    candidatePageExpanded: Boolean = false,
    toolbarActions: List<ToolbarAction> = emptyList(),
    visuals: CandidateBarVisuals,
    callbacks: CandidateBarCallbacks,
    inlineSuggestions: List<*> = listOf<Any>(),
    @SuppressLint("ModifierParameter") modifier: Modifier = Modifier,
    isFloatingMode: Boolean = false,
    isVoiceSticky: Boolean = false,
    voiceAmplitude: Float = 0f,
    voiceSpectrum: FloatArray = FloatArray(16),
    voiceRecognitionState: RecognitionState = RecognitionState.IDLE,
    voicePluginName: String = "",
    /** 剪贴板图片候选 → 本地文件（null 时渲染占位图标）。 */
    clipboardImageFileOf: ((ClipboardItem) -> File?)? = null,
) {
    val configuration = LocalConfiguration.current
    val isLandscape = !isFloatingMode && configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    // 统一 8dp 靠边；横屏挖孔/导航栏的物理避让由服务层内容容器的边衬区 padding 统一处理，
    // 不再叠加手机横屏专用的 50dp 缩进
    val horizontalPadding = 8.dp
    val context = LocalContext.current
    val candidateBarIcons = rememberCandidateBarIconsConfig()
    val showCandidateIndexBadge = rememberShowCandidateIndexBadge()
    val commentLayout = rememberCandidateCommentLayout()

    // 圆形图标按钮底色（logo / 返回 / 收起）：深色下与按键同材质——按键就是半透明白叠在
    // 键盘背景上；若仍用 surface 与 primary 混色，surface 在深色下只有 6% 亮度，混出的圆底
    // 与键盘背景几乎同色，圆底等于不存在。亮色下按键是纯白，图标按钮改用混合色更耐看。
    // 统一限制最大不透明度：图片/渐变/彩色键盘背景下不形成实心圆，透出背景更自然。
    val iconButtonBase = if (visuals.isDarkTheme && visuals.keyBgColor != Color.Unspecified) {
        visuals.keyBgColor
    } else {
        androidx.compose.ui.graphics.lerp(
            MaterialTheme.colorScheme.surface,
            MaterialTheme.colorScheme.primary,
            0.15f
        )
    }
    val iconButtonContainer = iconButtonBase.copy(
        alpha = iconButtonBase.alpha.coerceAtMost(0.5f)
    )
    // 工具栏/收起键盘图标跟随键盘主题的候选文字色（原先用 Material 中性灰，不随主题变化）
    val iconButtonTint = visuals.textColor
    val showComments = SettingsPreferences.showCandidateComments(context)
    val inputTextLocation = SettingsPreferences.getInputTextLocation(context)
    val showInputBoxStyle = inputTextLocation == SettingsPreferences.INPUT_TEXT_INPUT_BOX
    val candidateTextSize = SettingsPreferences.getCandidateTextSize(context)
    val candidateFontFamily = AppFonts.candidateFontFamily
    val commentFontFamily = AppFonts.commentFontFamily

    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val itemPaddingPx = with(density) { 8.dp.toPx() }
    val spacingPx = with(density) { 4.dp.toPx() }

    val screenWidthPx = with(density) { LocalConfiguration.current.screenWidthDp.dp.toPx() }
    val rowPaddingPx = with(density) { 16.dp.toPx() }
    val rightSidePx = with(density) {
        val moreBtn = if (callbacks.onShowMoreCandidates != null) 38.dp.toPx() else 0f
        val clearBtn = if (callbacks.onClearAssociation != null) 38.dp.toPx() else 0f
        val hideBtn = if (callbacks.onHideKeyboard != null) 28.dp.toPx() else 0f
        rowPaddingPx + maxOf(moreBtn, clearBtn) + hideBtn + 8.dp.toPx()
    }

    // 候选行滚动状态：需在 state 分支前声明——ChineseCandidates 的 hasAnyMore
    // 叠加 canScrollForward 判断（见分支内注释）
    val candidateListState = rememberLazyListState()

    val displayCandidates: List<String>
    val displayAssociation: List<String>
    val displayComments: List<String>
    /** 与 [displayCandidates] 等长：图片候选条目（非图片位为 null）。 */
    val displayImages: List<ClipboardItem?>
    val hasAnyMore: Boolean
    val showInputTextRow: Boolean
    val showLeftIcon: Boolean

    when (val s = state) {
        is CandidateBarState.Idle -> {
            displayCandidates = emptyList()
            displayAssociation = emptyList()
            displayComments = emptyList()
            displayImages = emptyList()
            hasAnyMore = false
            showLeftIcon = true
        }
        is CandidateBarState.ChineseCandidates -> {
            val taken = s.candidates.take(20)
            // 候选栏按设置的"每页候选词数"显示引擎当前页，可左右滑动查看放不下的候选
            displayCandidates = taken
            displayComments = s.comments
            displayImages = emptyList()

            hasAnyMore = s.hasMore || candidateListState.canScrollForward
            showLeftIcon = false
            displayAssociation = remember(
                s.associationCandidates, s.comments, taken, s.inputText,
                textMeasurer, showCandidateIndexBadge, commentLayout, showComments
            ) {
                if (taken.isEmpty()) {
                    s.associationCandidates.take(PredictionManager.MAX_ASSOCIATION_COUNT)
                } else {
                    val measureText = { text: String, sizeSp: Int ->
                        textMeasurer.measure(
                            text = AnnotatedString(text),
                            style = TextStyle(fontSize = sizeSp.sp)
                        ).size.width.toFloat()
                    }
                    val commentSizeSp = candidateTextSize * 11 / 19
                    val itemWidth = { index: Int, text: String ->
                        val mainWidth = measureText(text, candidateTextSize)
                        if (commentLayout != CandidateCommentLayout.HORIZONTAL && showComments) {
                            val comment = s.comments.getOrElse(index) { "" }
                            if (comment.isNotEmpty()) {
                                maxOf(mainWidth, measureText(comment, commentSizeSp))
                            } else {
                                mainWidth
                            }
                        } else {
                            mainWidth
                        }
                    }
                    val leftPx = with(density) { rowPaddingPx + 32.dp.toPx() }
                    val rowWidthPx = screenWidthPx - leftPx - rightSidePx
                    val badgeExtraPx = if (showCandidateIndexBadge) {
                        with(density) { 10.dp.toPx() }
                    } else {
                        0f
                    }
                    val badgeExtraTwoDigitPx = if (showCandidateIndexBadge) {
                        with(density) { 14.dp.toPx() }
                    } else {
                        0f
                    }
                    val regularWidthPx = taken.withIndex().sumOf { (index, c) ->
                        (itemWidth(index, c) + itemPaddingPx +
                            if (index >= 9) badgeExtraTwoDigitPx else badgeExtraPx).toDouble()
                    }.toFloat()
                    val dividerWidthPx = with(density) { 9.dp.toPx() }
                    val availablePx = rowWidthPx - regularWidthPx - dividerWidthPx

                    var used = 0f
                    val result = mutableListOf<String>()
                    for (c in s.associationCandidates) {
                        val w =
                            measureText(c, candidateTextSize) + itemPaddingPx +
                                (if (result.isEmpty()) 0f else spacingPx)
                        if (used + w <= availablePx) {
                            used += w
                            result.add(c)
                        } else break
                    }
                    result
                }
            }
        }
        is CandidateBarState.AssociationOnly -> {
            displayCandidates = emptyList()
            displayAssociation = s.candidates.take(PredictionManager.MAX_ASSOCIATION_COUNT)
            hasAnyMore = s.hasMore
            showLeftIcon = false
            displayComments = s.comments
            displayImages = emptyList()
        }
        is CandidateBarState.EnglishCandidates -> {
            displayCandidates = s.candidates.take(20)
            displayComments = s.comments
            displayAssociation = emptyList()
            hasAnyMore = false
            showLeftIcon = false
            displayImages = emptyList()
        }
        is CandidateBarState.ClipboardDisplay -> {
            // images 与 candidates 由服务层按同一列表同序构造，take 必须同源同步，否则索引错位
            displayCandidates = s.candidates.take(20)
            displayImages = s.images.take(20)
            displayComments = emptyList()
            displayAssociation = emptyList()
            hasAnyMore = false
            showLeftIcon = false
        }
        is CandidateBarState.Calculator -> {
            displayCandidates = s.candidates.take(20)
            displayComments = s.comments
            displayAssociation = emptyList()
            hasAnyMore = false
            showLeftIcon = false
            displayImages = emptyList()
        }
    }
    showInputTextRow = when (page) {
        is KeyboardPage.Overlay -> page.route !is OverlayRoute.Clipboard
        else -> true
    }

    LaunchedEffect(displayCandidates) {
        candidateListState.scrollToItem(0)
    }

    // 编码气泡由独立 Popup 渲染；文本直接取当前候选状态，避免在组合期回写状态。
    val chineseState = state as? CandidateBarState.ChineseCandidates
    val preeditBubbleText = chineseState?.preeditText ?: chineseState?.inputText.orEmpty()
    val preeditBubbleCaret = chineseState?.preeditCaretPos ?: -1
    val showPreeditBubble = showInputTextRow && preeditBubbleText.isNotEmpty() && !showInputBoxStyle

    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(IconButtonRowHeight)
            .background(visuals.backgroundColor)
            .padding(horizontal = horizontalPadding),
        verticalArrangement = Arrangement.Center
    ) {
        // 编码气泡：独立小窗（Popup）渲染，绘制在候选栏上沿之外。
        // 输入法窗口按键盘高度裁剪（窗口一放大，窗口背景模糊就会糊到键盘上方），
        // 所以气泡不能靠在窗口内越界绘制，必须自带一个小窗。
        if (showPreeditBubble) {
            PreeditBubblePopup(
                text = preeditBubbleText,
                caretOffset = preeditBubbleCaret,
                bubbleColor = visuals.backgroundColor,
                textColor = visuals.textColor,
            )
        }
        if (isVoiceSticky) {
            // 常驻语音模式：候选栏显示语音引擎名 + 频谱。
            // 整条候选栏可点：轻触频谱即结束识别，不必非去点空格。
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .clickable(enabled = callbacks.onVoiceStop != null) {
                        callbacks.onVoiceStop?.invoke()
                    },
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (voicePluginName.isNotEmpty()) {
                    Text(
                        text = voicePluginName,
                        color = visuals.textColor.copy(alpha = 0.7f),
                        fontSize = 10.sp,
                        maxLines = 1,
                        textAlign = TextAlign.Center
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    AudioSpectrumAnimation(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 24.dp, vertical = 2.dp),
                        isActive = voiceRecognitionState == RecognitionState.LISTENING ||
                            voiceRecognitionState == RecognitionState.PROCESSING,
                        amplitude = voiceAmplitude,
                        spectrum = voiceSpectrum,
                        barWidthFactor = 4f,
                        barCount = 16,
                        spacingRatio = 1.6f,
                        heightScale = 0.6f
                    )
                }
            }
            return@Column
        }

        // 编码显示在候选栏顶部的独立气泡里，栏内不保留布局空间——
        // 打字态与联想态的候选行共用同一垂直位置。

        Row(
            modifier = Modifier
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showLeftIcon) {
                when (state) {
                    is CandidateBarState.Idle -> {
                        if (page is KeyboardPage.Overlay && page.route is OverlayRoute.SchemaList && callbacks.onBack != null) {
                            Box(
                                modifier = Modifier
                                    .size(IconButtonSize)
                                    .clip(CircleShape)
                                    .background(iconButtonContainer)
                                    .clickable { callbacks.onBack() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                    contentDescription = tr(R.string.s_fanhuicaidan),
                                    tint = visuals.accentColor,
                                    modifier = Modifier.size(IconButtonGlyphSize)
                                )
                            }
                        } else {
                            CandidateBarLogo(
                                config = candidateBarIcons,
                                isDarkTheme = visuals.isDarkTheme,
                                containerColor = iconButtonContainer,
                                onClick = { callbacks.onLogoClick?.invoke() },
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    else -> {}
                }
            }

            if (inlineSuggestions.isNotEmpty()) {
                BoxWithConstraints(modifier = Modifier.weight(1f)) {
                    // 建议宽度不超过本行实际分到的栏宽（独占候选栏时仍为 180dp）：
                    // 与候选/剪贴板同显时本行只有一半栏宽，固定 180dp 会越界——
                    // InlineContentView 是独立 surface 渲染，clipToBounds 裁不住，
                    // 越界部分会压到右侧候选上（issue #1136）。
                    val suggestionWidth = minOf(maxWidth, 180.dp)
                    LazyRow(
                        // 占满配额：内容少时建议靠左、右侧留白到收起按钮（收起按钮
                        // 因此固定最右）；内容超出配额时占满并可横向滑动查看后续建议；
                        // clipToBounds：滑动时滑出边界的建议裁剪掉，避免与左侧 logo 重叠
                        modifier = Modifier
                            .fillMaxWidth()
                            .clipToBounds(),
                    ) {
                        itemsIndexed(inlineSuggestions, key = { index, _ -> index }) { _, suggestion ->
                            Box(modifier = Modifier.fillMaxHeight()) {
                                InlineSuggestionView(
                                    suggestion = suggestion,
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .width(suggestionWidth),
                                )
                                // 每条尾部 1dp 分隔线：条目之间为间隔，最后一条的尾线
                                // 同时充当与候选词区的分界（与旧平铺布局视觉一致）
                                InlineSuggestionDivider(
                                    modifier = Modifier.align(Alignment.CenterEnd),
                                    color = visuals.dividerColor,
                                )
                            }
                        }
                    }
                }
            }

            LazyRow(
                modifier = if (state is CandidateBarState.Idle) Modifier else Modifier.weight(1f),
                state = candidateListState,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                // 图片候选芯片比文字候选高：居中对齐，避免同排文字候选被顶到上沿
                verticalAlignment = Alignment.CenterVertically,
            ) {
                itemsIndexed(displayCandidates, key = { index, _ -> index }) { index, candidate ->
                    val imageItem = displayImages.getOrNull(index)
                    if (imageItem != null) {
                        // 图片候选：Gboard 风格芯片（圆角矩形底 + 圆形缩略图 + "图片"）
                        ClipboardImageCandidateItem(
                            file = clipboardImageFileOf?.invoke(imageItem),
                            isSelected = index == 0,
                            badgeIndex = if (showCandidateIndexBadge) index + 1 else null,
                            onClick = { callbacks.onCandidateSelect(index) },
                            onLongClick = if (callbacks.onCandidateLongPress != null) {
                                { callbacks.onCandidateLongPress(index) }
                            } else null,
                            containerColor = visuals.textColor.copy(alpha = 0.10f),
                            textColor = visuals.textColor,
                            accentColor = visuals.accentColor,
                            dividerColor = visuals.dividerColor,
                            selectedBackgroundColor = visuals.selectedBackgroundColor,
                            fontSize = candidateTextSize.sp,
                            fontFamily = candidateFontFamily,
                        )
                    } else {
                        CandidateItem(
                            text = candidate,
                            index = index,
                            badgeIndex = if (showCandidateIndexBadge) index + 1 else null,
                            onClick = { callbacks.onCandidateSelect(index) },
                            onLongClick = if (callbacks.onCandidateLongPress != null) {
                                { callbacks.onCandidateLongPress(index) }
                            } else null,
                            textColor = visuals.textColor,
                            comment = if (showComments) {
                                when (val s = state) {
                                    is CandidateBarState.ChineseCandidates -> s.comments.getOrElse(index) { "" }
                                    is CandidateBarState.EnglishCandidates -> s.comments.getOrElse(index) { "" }
                                    else -> ""
                                }
                            } else "",
                            isSelected = index == 0,
                            accentColor = visuals.accentColor,
                            selectedTextColor = visuals.selectedTextColor,
                            selectedBackgroundColor = visuals.selectedBackgroundColor,
                            fontSize = candidateTextSize.sp,
                            candidateFontFamily = candidateFontFamily,
                            commentFontFamily = commentFontFamily,
                            commentLayout = commentLayout
                        )
                    }
                }

                // 仅当左侧存在打字候选时才需要分隔线；纯联想态（无打字候选）下
                // 该竖线会孤悬列表最左缘，属多余元素。
                // 注意：分隔线在条件内，联想词 items 必须在条件外——纯联想态
                // displayCandidates 为空，若一并包进条件会导致联想词整个不渲染。
                if (displayCandidates.isNotEmpty() && displayAssociation.isNotEmpty()) {
                    item(key = "divider") {
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(20.dp)
                                .background(visuals.dividerColor.copy(alpha = 0.5f))
                                .padding(horizontal = 4.dp)
                        )
                    }
                }

                itemsIndexed(displayAssociation, key = { index, _ -> "assoc-$index" }) { index, candidate ->
                    val assocState = state as? CandidateBarState.AssociationOnly
                    CandidateItem(
                        text = candidate,
                        index = -1,
                        badgeIndex = null,
                        onClick = { callbacks.onAssociationSelect?.invoke(index) },
                        textColor = visuals.textColor,
                        comment = displayComments.getOrElse(index) { "" },
                        isSelected = assocState?.highlightIndex == index,
                        accentColor = visuals.accentColor,
                        selectedTextColor = visuals.selectedTextColor,
                        selectedBackgroundColor = visuals.selectedBackgroundColor,
                        fontSize = candidateTextSize.sp,
                        candidateFontFamily = candidateFontFamily,
                        commentFontFamily = commentFontFamily,
                        commentLayout = commentLayout
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            when {
                state is CandidateBarState.Idle -> {
                    // 显示内联建议时隐藏工具栏按钮区，把宽度让给建议；logo 与
                    // 收起按钮保留，退格回到 idle 时的状态感知不变
                    if (inlineSuggestions.isEmpty()) {
                        Row(
                            modifier = Modifier
                                .weight(1f, fill = true)
                                .horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.End,
                        ) {
                            if (toolbarActions.isNotEmpty()) {
                                toolbarActions.forEach { action ->
                                    val interactionSource = remember { MutableInteractionSource() }
                                    val isPressed by interactionSource.collectIsPressedAsState()
                                    val actionTint = if (isPressed) iconButtonTint.copy(alpha = 0.6f) else iconButtonTint
                                    Box(
                                        modifier = Modifier
                                            .padding(horizontal = 5.dp)
                                            .size(IconButtonSize)
                                            // 工具栏在 horizontalScroll 内：用 tolerantClick 容忍轻点的小位移，
                                            // 避免 ROM 手势判定吃掉点击（与候选条目同因）
                                            .tolerantClick(
                                                showRipple = false,
                                                interactionSource = interactionSource,
                                                onClick = action.onClick
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        ToolbarButtonIcon(
                                            item = action.item,
                                            tint = actionTint,
                                            modifier = Modifier.size(IconButtonGlyphSize),
                                            overrideIconSrc = candidateBarIcons.toolbarIconFor(
                                                action.item.id,
                                                visuals.isDarkTheme,
                                            ),
                                            overrideIconTint = actionTint.takeIf {
                                                candidateBarIcons.toolbarIconTint == true
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (callbacks.onHideKeyboard != null) {
                        val hideKeyboardInteractionSource = remember { MutableInteractionSource() }
                        val isHideKeyboardPressed by hideKeyboardInteractionSource.collectIsPressedAsState()

                        Spacer(modifier = Modifier.width(4.dp))

                        Box(
                            modifier = Modifier
                                .size(IconButtonSize)
                                .clickable(
                                    interactionSource = hideKeyboardInteractionSource,
                                    indication = null,
                                    onClick = { callbacks.onHideKeyboard() }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            val hideTint = if (isHideKeyboardPressed) iconButtonTint.copy(alpha = 0.6f) else iconButtonTint
                            CandidateBarGlyph(
                                src = candidateBarIcons.toolbarIconFor("hide_keyboard", visuals.isDarkTheme),
                                contentDescription = tr(R.string.s_shouqijianpan),
                                modifier = Modifier.size(IconButtonGlyphSize),
                                tint = hideTint.takeIf { candidateBarIcons.toolbarIconTint == true },
                                fallback = {
                                    Icon(
                                        imageVector = Icons.Default.KeyboardArrowDown,
                                        contentDescription = tr(R.string.s_shouqijianpan),
                                        tint = hideTint,
                                        modifier = Modifier.size(IconButtonGlyphSize)
                                    )
                                },
                            )
                        }
                    }
                }
                candidatePageExpanded -> {
                    if (callbacks.onBack != null) {
                        Box(
                            modifier = Modifier
                                .size(IconButtonSize)
                                .clip(CircleShape)
                                .background(iconButtonContainer)
                                .clickable { callbacks.onBack() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowUp,
                                contentDescription = tr(R.string.s_fanhuijianpan),
                                tint = visuals.accentColor,
                                modifier = Modifier.size(IconButtonGlyphSize)
                            )
                        }
                    }
                }
                displayAssociation.isNotEmpty() && callbacks.onClearAssociation != null -> {
                    val clearInteractionSource = remember { MutableInteractionSource() }
                    val isClearPressed by clearInteractionSource.collectIsPressedAsState()

                    Spacer(modifier = Modifier.width(4.dp))
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(28.dp)
                            .background(visuals.dividerColor).padding(end = 1.dp)
                    )
                    Box(
                        modifier = Modifier
                            .width(30.dp)
                            .height(24.dp)
                            .clip(CircleShape)
                            .background(
                                if (isClearPressed) (if (visuals.isDarkTheme) Color.White.copy(alpha = 0.15f) else Color.Black.copy(
                                    alpha = 0.1f
                                ))
                                else Color.Transparent
                            )
                            .clickable(
                                interactionSource = clearInteractionSource,
                                indication = null,
                                onClick = { callbacks.onClearAssociation() }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = tr(R.string.s_qingkong),
                            color = if (isClearPressed) visuals.textColor.copy(alpha = 0.6f) else visuals.textColor,
                            fontSize = 11.sp
                        )
                    }
                }
                hasAnyMore && callbacks.onShowMoreCandidates != null -> {
                    val moreInteractionSource = remember { MutableInteractionSource() }
                    val isMorePressed by moreInteractionSource.collectIsPressedAsState()

                    Spacer(modifier = Modifier.width(4.dp))
                    Box(
                        modifier = Modifier
                            .width(30.dp)
                            .height(24.dp)
                            .clip(CircleShape)
                            .background(
                                if (isMorePressed) (if (visuals.isDarkTheme) Color.White.copy(alpha = 0.15f) else Color.Black.copy(
                                    alpha = 0.1f
                                ))
                                else Color.Transparent
                            )
                            .clickable(
                                interactionSource = moreInteractionSource,
                                indication = null,
                                onClick = { callbacks.onShowMoreCandidates() }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = tr(R.string.s_gengduohouxuan),
                            tint = if (isMorePressed) visuals.textColor.copy(alpha = 0.6f) else visuals.textColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * 候选栏的**图片候选**芯片（Gboard 剪贴板样式）：
 * 大圆角矩形底 + 左侧圆形缩略图 + 右侧「图片」二字；整体高度与候选栏行高一致。
 *
 * 「图片」只是标注型标签（主角是缩略图），字号取候选字号的 70% 并夹在 11–16sp：
 * 直接沿用候选字号会比 28dp 缩略图还抢眼，且各机型候选字号档位差异很大。
 *
 * [file] 为 null（图片已被配额淘汰/清理）时退化为占位图标，点击仍按图片链路处理
 * （服务层会提示"图片已不在本地"）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ClipboardImageCandidateItem(
    file: File?,
    onClick: () -> Unit,
    containerColor: Color,
    textColor: Color,
    accentColor: Color,
    dividerColor: Color = Color.Unspecified,
    isSelected: Boolean = false,
    selectedBackgroundColor: Color = Color.Unspecified,
    fontSize: androidx.compose.ui.unit.TextUnit = 16.sp,
    fontFamily: androidx.compose.ui.text.font.FontFamily = androidx.compose.ui.text.font.FontFamily.Default,
    onLongClick: (() -> Unit)? = null,
    badgeIndex: Int? = null,
) {
    val selectedBg = if (selectedBackgroundColor == Color.Unspecified) {
        accentColor.copy(alpha = 0.2f)
    } else {
        selectedBackgroundColor
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (isSelected) selectedBg else containerColor
            )
            .tolerantClick(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 5.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(accentColor.copy(alpha = 0.15f))
                .then(
                    if (dividerColor != Color.Unspecified) {
                        Modifier.border(1.dp, dividerColor, CircleShape)
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            if (file != null) {
                AsyncImage(
                    // 显式上限：28dp 圆形缩略图按 128px 方框降采样，不整图解码
                    model = rememberClipboardImageRequest(file, CLIPBOARD_CHIP_MAX_PX),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.TwoTone.Image,
                    contentDescription = null,
                    tint = textColor.copy(alpha = 0.45f),
                    modifier = Modifier.size(15.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(6.dp))
        CandidateTextWithBadge(
            text = tr(R.string.s_tupian_2),
            badgeIndex = badgeIndex,
            color = textColor,
            // 标注型标签：比候选文字小一档，并夹住上下限（超大字号设置下也不至于撑满芯片）
            fontSize = (fontSize.value * 0.7f).coerceIn(11f, 16f).sp,
            fontWeight = FontWeight.Normal,
            fontFamily = fontFamily,
        )
    }
}

@Composable
private fun CandidateTextWithBadge(
    text: String,
    badgeIndex: Int?,
    color: Color,
    fontSize: androidx.compose.ui.unit.TextUnit,
    fontWeight: FontWeight,
    fontFamily: androidx.compose.ui.text.font.FontFamily,
    lineHeight: androidx.compose.ui.unit.TextUnit = androidx.compose.ui.unit.TextUnit.Unspecified,
) {
    val badgeText = badgeIndex?.toString()
    val mainEndPadding = when {
        badgeText == null -> 0.dp
        badgeText.length >= 2 -> 14.dp
        else -> 10.dp
    }
    Box {
        Text(
            text = text,
            color = color,
            fontSize = fontSize,
            lineHeight = lineHeight,
            fontWeight = fontWeight,
            maxLines = 1,
            fontFamily = fontFamily,
            modifier = Modifier.padding(end = mainEndPadding),
        )
        if (badgeText != null) {
            val badgeFontSize = (fontSize.value * 0.45f).coerceIn(8f, 11f).sp
            Text(
                text = badgeText,
                color = color.copy(alpha = 0.85f),
                fontSize = badgeFontSize,
                lineHeight = badgeFontSize,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .clip(RoundedCornerShape(4.dp))
                    .background(color.copy(alpha = 0.12f))
                    .padding(horizontal = 2.dp, vertical = 1.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CandidateItem(
    text: String,
    index: Int,
    onClick: () -> Unit,
    textColor: Color,
    comment: String = "",
    isSelected: Boolean = false,
    accentColor: Color = Color(0xFF1A73E8),
    selectedTextColor: Color = Color(0xFF1A73E8),
    selectedBackgroundColor: Color = Color.Unspecified,
    @SuppressLint("ModifierParameter") modifier: Modifier = Modifier,
    fontSize: androidx.compose.ui.unit.TextUnit = 19.sp,
    candidateFontFamily: androidx.compose.ui.text.font.FontFamily = androidx.compose.ui.text.font.FontFamily.Default,
    commentFontFamily: androidx.compose.ui.text.font.FontFamily = androidx.compose.ui.text.font.FontFamily.Default,
    onLongClick: (() -> Unit)? = null,
    badgeIndex: Int? = null,
    commentLayout: CandidateCommentLayout = CandidateCommentLayout.HORIZONTAL,
) {
    val containerModifier = modifier
        .clip(RoundedCornerShape(5.dp))
        .background(
            if (isSelected) {
                if (selectedBackgroundColor == Color.Unspecified) {
                    accentColor.copy(alpha = 0.2f)
                } else {
                    selectedBackgroundColor
                }
            } else {
                Color.Transparent
            }
        )
        // 候选栏在 LazyRow 内且外层还有滚动手势：用 tolerantClick 容忍轻点的小位移，
        // 避免 ROM 手势判定吃掉点击（部分平板/高采样率屏幕会表现为“点候选没反应”）
        .tolerantClick(
            onClick = onClick,
            onLongClick = onLongClick,
        )
        .padding(horizontal = 4.dp, vertical = 2.dp)

    if (commentLayout != CandidateCommentLayout.HORIZONTAL) {
        val commentFontSize = (fontSize.value * 11f / 19f).sp
        val commentBlock: @Composable () -> Unit = {
            if (comment.isNotEmpty()) {
                Text(
                    text = comment,
                    color = if (isSelected) selectedTextColor.copy(alpha = 0.6f) else textColor.copy(alpha = 0.5f),
                    fontSize = commentFontSize,
                    lineHeight = commentFontSize,
                    fontWeight = FontWeight.Normal,
                    maxLines = 1,
                    fontFamily = commentFontFamily,
                )
            } else {
                Spacer(
                    modifier = Modifier.height(
                        with(LocalDensity.current) { commentFontSize.toDp() }
                    )
                )
            }
        }
        val mainBlock: @Composable () -> Unit = {
            CandidateTextWithBadge(
                text = text,
                badgeIndex = badgeIndex,
                color = if (isSelected) selectedTextColor else textColor,
                fontSize = fontSize,
                fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                fontFamily = candidateFontFamily,
                lineHeight = (fontSize.value * 1.1f).sp,
            )
        }
        Column(
            modifier = containerModifier,
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (commentLayout == CandidateCommentLayout.VERTICAL_REVERSE) {
                commentBlock()
                Spacer(modifier = Modifier.height(1.dp))
                mainBlock()
            } else {
                mainBlock()
                Spacer(modifier = Modifier.height(1.dp))
                commentBlock()
            }
        }
    } else {
        Row(
            modifier = containerModifier,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CandidateTextWithBadge(
                text = text,
                badgeIndex = badgeIndex,
                color = if (isSelected) selectedTextColor else textColor,
                fontSize = fontSize,
                fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                fontFamily = candidateFontFamily,
            )
            if (comment.isNotEmpty()) {
                Spacer(modifier = Modifier.width(3.dp))
                Text(
                    text = comment,
                    color = if (isSelected) selectedTextColor.copy(alpha = 0.6f) else textColor.copy(alpha = 0.5f),
                    fontSize = (fontSize.value * 11f / 19f).sp,
                    fontWeight = FontWeight.Normal,
                    maxLines = 1,
                    fontFamily = commentFontFamily
                )
            }
        }
    }
}

/**
 * 编码气泡：独立小窗里的圆角胶囊，浮在候选栏上沿之外。
 *
 * 为什么要单开一个窗口：输入法窗口必须按键盘高度裁剪（窗口一放大，窗口背景模糊就会
 * 把键盘上方的应用画面一起糊掉），而气泡要画在候选栏顶边之外——窗口内越界绘制会被裁。
 * 小窗不受输入法窗口裁剪，两者可以并存。
 *
 * 视觉：浅色近白底 / 深色深灰底的圆角胶囊（62% 不透明），无边框无阴影，编码文字
 * 垂直居中，与候选栏之间留 2dp 间隙。深浅底色由候选文字亮度推断（候选栏传入的
 * backgroundColor 可能是透明，实底由外层绘制）。
 */
/** 气泡贴在候选栏左上，右缘超界时整体左移；始终位于候选栏上方。 */
internal fun preeditBubbleOffset(
    anchorBounds: IntRect,
    windowSize: IntSize,
    popupContentSize: IntSize,
    leftInsetPx: Int,
    gapPx: Int,
    screenMarginPx: Int,
): IntOffset {
    val maxX = (windowSize.width - popupContentSize.width - screenMarginPx)
        .coerceAtLeast(screenMarginPx)
    val x = (anchorBounds.left + leftInsetPx).coerceIn(screenMarginPx, maxX)
    return IntOffset(x = x, y = anchorBounds.top - popupContentSize.height - gapPx)
}

/** -1/越界表示光标在末尾或非编辑态，不显示竖线；有效偏移原样返回。 */
internal fun preeditCaretDisplayOffset(caretOffset: Int, textLength: Int): Int? =
    caretOffset.takeIf { it in 0 until textLength }

@Composable
private fun PreeditBubblePopup(
    text: String,
    caretOffset: Int,
    bubbleColor: Color,
    textColor: Color,
) {
    val density = LocalDensity.current
    val gapPx = with(density) { 2.dp.roundToPx() }
    val leftInsetPx = with(density) { 8.dp.roundToPx() }
    val screenMarginPx = with(density) { 4.dp.roundToPx() }
    val isDarkTheme = textColor.luminance() > 0.5f
    val bubbleBaseColor = if (bubbleColor.alpha > 0.01f) {
        bubbleColor
    } else {
        if (isDarkTheme) Color(0xFF2D2F31) else Color(0xFFFAFAFA)
    }
    val positionProvider = remember(leftInsetPx, gapPx, screenMarginPx) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset = preeditBubbleOffset(
                anchorBounds = anchorBounds,
                windowSize = windowSize,
                popupContentSize = popupContentSize,
                leftInsetPx = leftInsetPx,
                gapPx = gapPx,
                screenMarginPx = screenMarginPx,
            )
        }
    }
    Popup(
        popupPositionProvider = positionProvider,
        properties = PopupProperties(
            // 气泡只负责显示：不抢焦点、不吃触摸、允许画到输入法窗口顶边之外。
            flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
        onDismissRequest = {},
    ) {
        Row(
            modifier = Modifier
                .background(bubbleBaseColor.copy(alpha = 0.62f), RoundedCornerShape(4.dp))
                .padding(horizontal = 8.dp, vertical = 2.dp)
                .clearAndSetSemantics {},
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val caret = preeditCaretDisplayOffset(caretOffset, text.length)
            if (caret != null) {
                Text(
                    text = text.substring(0, caret),
                    color = textColor.copy(alpha = 0.9f),
                    fontSize = 12.sp,
                    lineHeight = 14.sp,
                    maxLines = 1,
                )
                Box(
                    modifier = Modifier
                        .width(1.5.dp)
                        .height(14.dp)
                        .background(textColor)
                )
                Text(
                    text = text.substring(caret),
                    color = textColor.copy(alpha = 0.9f),
                    fontSize = 12.sp,
                    lineHeight = 14.sp,
                    maxLines = 1,
                )
            } else {
                Text(
                    text = text,
                    color = textColor.copy(alpha = 0.9f),
                    fontSize = 12.sp,
                    lineHeight = 14.sp,
                    maxLines = 1,
                )
            }
        }
    }
}
