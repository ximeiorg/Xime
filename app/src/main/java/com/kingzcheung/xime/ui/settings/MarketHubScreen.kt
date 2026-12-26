package com.kingzcheung.xime.ui.settings

import com.kingzcheung.xime.R

import com.kingzcheung.xime.i18n.tr

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.SentimentSatisfiedAlt
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kingzcheung.xime.model.ModelCategory
import com.kingzcheung.xime.model.ModelDownloadState
import com.kingzcheung.xime.model.ModelInfo
import com.kingzcheung.xime.model.ModelVersion
import com.kingzcheung.xime.plugin.ExtensionManager
import com.kingzcheung.xime.plugin.core.runtime.PluginManager
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.kingzcheung.xime.settings.HomeSection
import com.kingzcheung.xime.settings.MarketPlugin
import com.kingzcheung.xime.settings.MarketLayoutItem
import com.kingzcheung.xime.settings.MarketScheme
import com.kingzcheung.xime.settings.MarketSchemeItem
import com.kingzcheung.xime.settings.MarketPluginItem
import com.kingzcheung.xime.settings.MarketUpdateChecker
import com.kingzcheung.xime.settings.PluginVersion
import com.kingzcheung.xime.settings.SchemeVersion
import com.kingzcheung.xime.settings.SettingsPreferences
import com.kingzcheung.xime.viewmodel.ModelManagementUiState
import com.kingzcheung.xime.viewmodel.LayoutMarketUiState
import com.kingzcheung.xime.viewmodel.LayoutMarketViewModel
import com.kingzcheung.xime.viewmodel.ModelManagementViewModel
import com.kingzcheung.xime.viewmodel.MarketHomeViewModel
import com.kingzcheung.xime.viewmodel.ModelItemState
import com.kingzcheung.xime.viewmodel.PluginMarketUiState
import com.kingzcheung.xime.viewmodel.PluginMarketViewModel
import com.kingzcheung.xime.viewmodel.SchemaMarketUiState
import com.kingzcheung.xime.viewmodel.SchemaMarketViewModel
import kotlinx.coroutines.delay

/**
 * 扩展商店：应用商店式统一页面。
 * 由 home.yaml 驱动轮播 / 分类 / 区块；分类切换后展示对应类型的完整列表。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MarketHubContent(
    onBack: () -> Unit,
    onNavigateToDetail: (String) -> Unit = {},
    onNavigateToModelDetail: (String) -> Unit = {},
    onNavigateToPluginDetail: (String) -> Unit = {},
    onNavigateToLayoutDetail: (String) -> Unit = {},
    onNavigateToLocal: () -> Unit = {},
    onNavigateToModelLocal: () -> Unit = {},
    /** 兼容原有入口：1 方案 / 2 模型 / 3 插件 / 4 布局（对应 home.yaml 分类 id）。 */
    initialTab: Int = 0,
) {
    val context = LocalContext.current
    val initialCategoryId = when (initialTab) {
        1 -> "schemes"
        2 -> "models"
        3 -> "plugins"
        4 -> "layouts"
        else -> null
    }
    var selectedCategoryId by rememberSaveable { mutableStateOf(initialCategoryId) }

    // 逛商店期间可能安装/更新扩展：清除可更新计数的节流时间戳并触发一次刷新，
    // 返回设置主页时角标会绕过节流强制重算，不残留过期计数
    LaunchedEffect(Unit) {
        MarketUpdateChecker.invalidate(context)
        MarketUpdateChecker.maybeRefresh(context)
    }
    // 分类更新角标与设置主页入口角标同源（MarketUpdateChecker 分市场计数）
    val marketUpdates by MarketUpdateChecker.summary.collectAsStateWithLifecycle()

    val homeViewModel: MarketHomeViewModel = viewModel()
    val schemaViewModel: SchemaMarketViewModel = viewModel()
    val modelViewModel: ModelManagementViewModel = viewModel()
    val pluginViewModel: PluginMarketViewModel = viewModel()
    val layoutViewModel: LayoutMarketViewModel = viewModel()
    val homeState by homeViewModel.uiState.collectAsStateWithLifecycle()

    val activeCategory = homeState.home.categories.firstOrNull { it.id == selectedCategoryId }
        ?: homeState.home.categories.firstOrNull { it.type.isBlank() && it.tag.isBlank() }
    val activeType = activeCategory?.type.orEmpty().lowercase()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tr(R.string.s_kuozhanshangdian)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tr(R.string.s_fanhui))
                    }
                },
                actions = {
                    when (activeType) {
                        "scheme" -> TextButton(onClick = onNavigateToLocal) {
                            Text(tr(R.string.s_bendiguanli), style = MaterialTheme.typography.labelMedium)
                        }
                        "model" -> TextButton(onClick = onNavigateToModelLocal) {
                            Text(tr(R.string.s_bendiguanli), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        },
    ) { padding ->
        HomeMarketTab(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            homeViewModel = homeViewModel,
            schemaViewModel = schemaViewModel,
            modelViewModel = modelViewModel,
            pluginViewModel = pluginViewModel,
            layoutViewModel = layoutViewModel,
            selectedCategoryId = selectedCategoryId,
            onSelectCategory = { selectedCategoryId = it },
            marketUpdates = marketUpdates,
            onNavigateToDetail = onNavigateToDetail,
            onNavigateToModelDetail = onNavigateToModelDetail,
            onNavigateToPluginDetail = onNavigateToPluginDetail,
            onNavigateToLayoutDetail = onNavigateToLayoutDetail,
        )
    }
}

/* ------------------------------- 首页 Tab ------------------------------- */

private sealed interface HomeEntry {
    val key: String
    val type: String
    val title: String
    val subtitle: String
    val tags: List<String>
}

private data class HomeSchemeEntry(val item: MarketSchemeItem) : HomeEntry {
    override val key get() = "scheme:${item.scheme.id}"
    override val type get() = "scheme"
    override val title get() = item.scheme.name.ifEmpty { item.scheme.id }
    override val subtitle get() = item.scheme.description
    override val tags get() = item.scheme.tags
}

private data class HomeModelEntry(val item: ModelItemState) : HomeEntry {
    override val key get() = "model:${item.model.id}"
    override val type get() = "model"
    override val title get() = item.model.name.ifEmpty { item.model.id }
    override val subtitle get() = item.model.description
    override val tags get() = emptyList<String>()
}

private data class HomePluginEntry(val item: MarketPluginItem) : HomeEntry {
    override val key get() = "plugin:${item.plugin.id}"
    override val type get() = "plugin"
    override val title get() = item.plugin.name.ifEmpty { item.plugin.id }
    override val subtitle get() = item.plugin.description
    override val tags get() = item.plugin.tags
}

private data class HomeLayoutEntry(val item: MarketLayoutItem) : HomeEntry {
    override val key get() = "layout:${item.layout.id}"
    override val type get() = "layout"
    override val title get() = item.layout.name.ifEmpty { item.layout.id }
    override val subtitle get() = item.layout.description
    override val tags get() = item.layout.tags
}

private fun findHomeEntry(
    type: String,
    id: String,
    schemaState: SchemaMarketUiState,
    modelState: ModelManagementUiState,
    pluginState: PluginMarketUiState,
    layoutState: LayoutMarketUiState,
): HomeEntry? = when (type.trim().lowercase()) {
    "scheme" -> schemaState.schemes.firstOrNull { it.scheme.id == id }?.let(::HomeSchemeEntry)
    "model" -> modelState.models.firstOrNull { it.model.id == id }?.let(::HomeModelEntry)
    "plugin" -> pluginState.plugins.firstOrNull { it.plugin.id == id }?.let(::HomePluginEntry)
    "layout" -> layoutState.layouts.firstOrNull { it.layout.id == id }?.let(::HomeLayoutEntry)
    else -> null
}

private fun resolveHomeSection(
    section: HomeSection,
    schemaState: SchemaMarketUiState,
    modelState: ModelManagementUiState,
    pluginState: PluginMarketUiState,
    layoutState: LayoutMarketUiState,
): List<HomeEntry> {
    val query = section.query
    val sectionType = section.type.ifBlank { query?.type.orEmpty() }
    if (section.items.isNotEmpty()) {
        return section.items.mapNotNull { id ->
            findHomeEntry(sectionType, id, schemaState, modelState, pluginState, layoutState)
        }
    }
    if (query == null) return emptyList()
    val type = query.type.ifBlank { sectionType }
    val all: List<HomeEntry> = when (type.trim().lowercase()) {
        "scheme" -> schemaState.schemes.map(::HomeSchemeEntry)
        "model" -> modelState.models.map(::HomeModelEntry)
        "plugin" -> pluginState.plugins.map(::HomePluginEntry)
        "layout" -> layoutState.layouts.map(::HomeLayoutEntry)
        else -> return emptyList()
    }
    val filtered = if (query.tag.isBlank()) all else all.filter { query.tag in it.tags }
    return if (query.limit > 0) filtered.take(query.limit) else filtered
}

@Composable
private fun HomeBannerCarousel(
    banners: List<com.kingzcheung.xime.settings.HomeBanner>,
    onBannerClick: (com.kingzcheung.xime.settings.HomeBanner) -> Unit,
) {
    if (banners.isEmpty()) return
    val context = LocalContext.current
    val pagerState = rememberPagerState(pageCount = { banners.size })
    if (banners.size > 1) {
        LaunchedEffect(banners.size) {
            while (true) {
                delay(4500)
                if (!pagerState.isScrollInProgress) {
                    pagerState.animateScrollToPage((pagerState.currentPage + 1) % banners.size)
                }
            }
        }
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = 12.dp),
            pageSpacing = 10.dp,
            modifier = Modifier.fillMaxWidth(),
        ) { page ->
            val banner = banners[page]
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable { onBannerClick(banner) },
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(context).data(banner.image).crossfade(true).build(),
                    contentDescription = banner.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        if (banners.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(banners.size) { index ->
                    val active = pagerState.currentPage == index
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .height(6.dp)
                            .width(if (active) 18.dp else 6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(
                                if (active) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant
                            ),
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeSectionHeader(title: String, subtitle: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (subtitle.isNotBlank()) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = settingsSecondaryColor(),
            )
        }
    }
}

@Composable
private fun HomeEntryRow(
    entry: HomeEntry,
    schemaState: SchemaMarketUiState,
    modelState: ModelManagementUiState,
    pluginState: PluginMarketUiState,
    layoutState: LayoutMarketUiState,
    schemaViewModel: SchemaMarketViewModel,
    modelViewModel: ModelManagementViewModel,
    pluginViewModel: PluginMarketViewModel,
    layoutViewModel: LayoutMarketViewModel,
    onNavigateToDetail: (String) -> Unit,
    onNavigateToModelDetail: (String) -> Unit,
    onNavigateToPluginDetail: (String) -> Unit,
    onNavigateToLayoutDetail: (String) -> Unit,
) {
    when (entry) {
        is HomeSchemeEntry -> {
            val item = entry.item
            val scheme = item.scheme
            val (iconContainer, iconContent) = schemeCategoryColors(scheme.tags.firstOrNull())
            MarketStoreRowContent(
                icon = schemeCategoryIcon(scheme.tags.firstOrNull()),
                iconContainerColor = iconContainer,
                iconContentColor = iconContent,
                title = entry.title,
                subtitle = entry.subtitle,
                metaLine = buildString {
                    if (scheme.author.isNotEmpty()) append(tr(R.string.s_zuozhe_2, scheme.author))
                },
                onCardClick = { onNavigateToDetail(scheme.id) },
                trailing = {
                    SchemeTrailingButton(
                        item = item,
                        uiState = schemaState,
                        onDownload = { schemaViewModel.downloadScheme(item) },
                        onUpdate = { schemaViewModel.updateScheme(item) },
                    )
                },
            )
        }

        is HomeModelEntry -> {
            val item = entry.item
            val (iconContainer, iconContent) = modelCategoryColors(item.model.category)
            MarketStoreRowContent(
                icon = modelCategoryIcon(item.model.category),
                iconContainerColor = iconContainer,
                iconContentColor = iconContent,
                title = entry.title,
                subtitle = entry.subtitle.ifEmpty { item.model.id },
                metaLine = buildString {
                    append(modelCategoryLabel(item.model.category))
                    val sizeLabel = if (item.isDownloaded && item.diskSize > 0) {
                        modelFormatSize(item.diskSize)
                    } else item.model.size.ifEmpty { null }?.let { tr(R.string.s_yue, it) }
                    if (sizeLabel != null) append("  ·  $sizeLabel")
                },
                onCardClick = { onNavigateToModelDetail(item.model.id) },
                trailing = {
                    ModelTrailingButton(
                        item = item,
                        onDownload = { modelViewModel.downloadModel(item.model.id) },
                    )
                },
            )
        }

        is HomePluginEntry -> {
            val item = entry.item
            val (iconContainer, iconContent) = pluginCategoryColors(item.plugin.pluginType)
            MarketStoreRowContent(
                icon = pluginCategoryIcon(item.plugin.pluginType),
                iconText = item.plugin.icon,
                iconContainerColor = iconContainer,
                iconContentColor = iconContent,
                title = entry.title,
                subtitle = entry.subtitle,
                metaLine = buildString {
                    if (item.plugin.author.isNotEmpty()) append(tr(R.string.s_zuozhe_2, item.plugin.author))
                    val typeLabel = pluginCategoryLabel(item.plugin.pluginType)
                    if (typeLabel.isNotEmpty()) {
                        if (isNotEmpty()) append("  ·  ")
                        append(typeLabel)
                    }
                },
                onCardClick = { onNavigateToPluginDetail(item.plugin.id) },
                trailing = {
                    PluginTrailingButton(
                        item = item,
                        uiState = pluginState,
                        onDownload = { pluginViewModel.downloadPlugin(item.plugin.id) },
                    )
                },
            )
        }

        is HomeLayoutEntry -> {
            val item = entry.item
            val layout = item.layout
            MarketStoreRowContent(
                icon = Icons.Outlined.Keyboard,
                iconUrl = layout.cover.ifBlank { layout.screenshots.firstOrNull() },
                iconContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                iconContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                title = entry.title,
                subtitle = entry.subtitle,
                metaLine = buildString {
                    if (layout.author.isNotEmpty()) append(tr(R.string.s_zuozhe_2, layout.author))
                    if (layout.license.isNotEmpty()) {
                        if (isNotEmpty()) append("  ·  ")
                        append(layout.license)
                    }
                },
                onCardClick = { onNavigateToLayoutDetail(layout.id) },
                trailing = {
                    LayoutTrailingButton(
                        item = item,
                        downloading = layoutState.downloadingId == layout.id,
                        downloadProgress = layoutState.downloadProgress,
                        onDownload = { layoutViewModel.downloadLayout(item, layout.currentVersion) },
                    )
                },
            )
        }
    }
}

@Composable
private fun HomeEntryGroup(
    entries: List<HomeEntry>,
    schemaState: SchemaMarketUiState,
    modelState: ModelManagementUiState,
    pluginState: PluginMarketUiState,
    layoutState: LayoutMarketUiState,
    schemaViewModel: SchemaMarketViewModel,
    modelViewModel: ModelManagementViewModel,
    pluginViewModel: PluginMarketViewModel,
    layoutViewModel: LayoutMarketViewModel,
    onNavigateToDetail: (String) -> Unit,
    onNavigateToModelDetail: (String) -> Unit,
    onNavigateToPluginDetail: (String) -> Unit,
    onNavigateToLayoutDetail: (String) -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column {
            entries.forEachIndexed { index, entry ->
                HomeEntryRow(
                    entry = entry,
                    schemaState = schemaState,
                    modelState = modelState,
                    pluginState = pluginState,
                    layoutState = layoutState,
                    schemaViewModel = schemaViewModel,
                    modelViewModel = modelViewModel,
                    pluginViewModel = pluginViewModel,
                    layoutViewModel = layoutViewModel,
                    onNavigateToDetail = onNavigateToDetail,
                    onNavigateToModelDetail = onNavigateToModelDetail,
                    onNavigateToPluginDetail = onNavigateToPluginDetail,
                    onNavigateToLayoutDetail = onNavigateToLayoutDetail,
                )
                if (index != entries.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 82.dp, end = 14.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeMarketTab(
    modifier: Modifier = Modifier,
    homeViewModel: MarketHomeViewModel,
    schemaViewModel: SchemaMarketViewModel,
    modelViewModel: ModelManagementViewModel,
    pluginViewModel: PluginMarketViewModel,
    layoutViewModel: LayoutMarketViewModel,
    selectedCategoryId: String?,
    onSelectCategory: (String?) -> Unit,
    marketUpdates: MarketUpdateChecker.Summary,
    onNavigateToDetail: (String) -> Unit,
    onNavigateToModelDetail: (String) -> Unit,
    onNavigateToPluginDetail: (String) -> Unit,
    onNavigateToLayoutDetail: (String) -> Unit,
) {
    val context = LocalContext.current
    val homeState by homeViewModel.uiState.collectAsStateWithLifecycle()
    val schemaState by schemaViewModel.uiState.collectAsStateWithLifecycle()
    val modelState by modelViewModel.uiState.collectAsStateWithLifecycle()
    val pluginState by pluginViewModel.uiState.collectAsStateWithLifecycle()
    val layoutState by layoutViewModel.uiState.collectAsStateWithLifecycle()

    var isRefreshing by remember { mutableStateOf(false) }
    val pullRefreshState = rememberPullToRefreshState()

    fun refreshAll() {
        isRefreshing = true
        homeViewModel.loadHome(manual = true)
        schemaViewModel.loadSchemes(manual = true)
        modelViewModel.refresh()
        pluginViewModel.refresh()
        layoutViewModel.loadLayouts(manual = true)
    }

    LaunchedEffect(homeState.isLoading, schemaState.isLoading, modelState.isLoading, pluginState.isLoading, layoutState.isLoading) {
        if (!homeState.isLoading && !schemaState.isLoading && !modelState.isLoading &&
            !pluginState.isLoading && !layoutState.isLoading
        ) {
            isRefreshing = false
        }
    }

    LaunchedEffect(homeState.toastMessage) {
        homeState.toastMessage?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            homeViewModel.clearToast()
        }
    }
    LaunchedEffect(schemaState.toastMessage) {
        schemaState.toastMessage?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            schemaViewModel.clearToast()
        }
    }
    LaunchedEffect(modelState.toastMessage) {
        modelState.toastMessage?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            modelViewModel.clearToast()
        }
    }
    LaunchedEffect(pluginState.toastMessage) {
        pluginState.toastMessage?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            pluginViewModel.clearToast()
        }
    }
    LaunchedEffect(layoutState.toastMessage) {
        layoutState.toastMessage?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            layoutViewModel.clearToast()
        }
    }

    fun openItem(type: String, id: String) {
        when (type.trim().lowercase()) {
            "scheme" -> onNavigateToDetail(id)
            "model" -> onNavigateToModelDetail(id)
            "plugin" -> onNavigateToPluginDetail(id)
            "layout" -> onNavigateToLayoutDetail(id)
        }
    }

    val home = homeState.home
    val categories = home.categories
    val activeCategory = categories.firstOrNull { it.id == selectedCategoryId }
        ?: categories.firstOrNull { it.type.isBlank() && it.tag.isBlank() }
    val activeType = activeCategory?.type.orEmpty()
    val activeTag = activeCategory?.tag.orEmpty()
    val allFeed = activeType.isBlank() && activeTag.isBlank()
    val showBanners = home.categories.isEmpty() || allFeed
    val visibleSections: List<Pair<HomeSection, List<HomeEntry>>> = if (allFeed) {
        home.sections.mapNotNull { section ->
            val entries = resolveHomeSection(section, schemaState, modelState, pluginState, layoutState)
            if (entries.isEmpty()) null else section to entries
        }
    } else {
        emptyList()
    }
    val categoryEntries: List<HomeEntry> = if (allFeed) emptyList() else {
        when (activeType.trim().lowercase()) {
            "scheme" -> schemaState.schemes.map(::HomeSchemeEntry)
            "model" -> modelState.models.map(::HomeModelEntry)
            "plugin" -> pluginState.plugins.map(::HomePluginEntry)
            "layout" -> layoutState.layouts.map(::HomeLayoutEntry)
            else -> emptyList()
        }.filter { activeTag.isBlank() || activeTag in it.tags }
    }
    val marketLoading = schemaState.isLoading || modelState.isLoading ||
        pluginState.isLoading || layoutState.isLoading
    val categoryBadges: Map<String, Int> = categories.associate { category ->
        category.label to when (category.type.trim().lowercase()) {
            "scheme" -> marketUpdates.schemeUpdates
            "model" -> marketUpdates.modelUpdates
            "plugin" -> marketUpdates.pluginUpdates
            "layout" -> marketUpdates.layoutUpdates
            else -> if (category.type.isBlank() && category.tag.isBlank()) marketUpdates.totalUpdates else 0
        }
    }

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = { refreshAll() },
        state = pullRefreshState,
        modifier = modifier,
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when {
                homeState.isLoading && home.banners.isEmpty() && home.sections.isEmpty() -> item {
                    MarketCenterBox(
                        modifier = Modifier.fillParentMaxSize(),
                        content = { CircularProgressIndicator() },
                    )
                }

                homeState.errorMessage != null && home.banners.isEmpty() && home.sections.isEmpty() -> item {
                    MarketCenterBox(
                        modifier = Modifier.fillParentMaxSize(),
                        content = {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    homeState.errorMessage ?: tr(R.string.s_jiazaishibai),
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Spacer(Modifier.height(12.dp))
                                Button(onClick = { homeViewModel.loadHome(manual = true) }) {
                                    Text(tr(R.string.s_zhongshi))
                                }
                            }
                        },
                    )
                }

                else -> {
                    if (showBanners && home.banners.isNotEmpty()) {
                        item(key = "home_banners") {
                            HomeBannerCarousel(
                                banners = home.banners,
                                onBannerClick = { banner -> openItem(banner.item.type, banner.item.id) },
                            )
                        }
                    }
                    if (categories.isNotEmpty()) {
                        item(key = "home_categories") {
                            CategoryChips(
                                categories = categories.map { it.label },
                                selected = activeCategory?.label,
                                badges = categoryBadges,
                                onSelect = { label ->
                                    onSelectCategory(categories.firstOrNull { it.label == label }?.id)
                                },
                            )
                        }
                    }
                    if (!allFeed) {
                        if (categoryEntries.isEmpty()) {
                            item {
                                if (marketLoading) {
                                    MarketCenterBox(
                                        modifier = Modifier.fillParentMaxSize(),
                                        content = { CircularProgressIndicator() },
                                    )
                                } else {
                                    MarketCenterBox(
                                        modifier = Modifier.fillParentMaxSize(),
                                        content = {
                                            Text(
                                                tr(R.string.s_zanwuneirong),
                                                style = MaterialTheme.typography.bodyMedium,
                                            )
                                        },
                                    )
                                }
                            }
                        } else {
                            item(key = "home_category_header") {
                                HomeSectionHeader(activeCategory?.label.orEmpty(), "")
                            }
                            item(key = "home_category_items") {
                                HomeEntryGroup(
                                    entries = categoryEntries,
                                    schemaState = schemaState,
                                    modelState = modelState,
                                    pluginState = pluginState,
                                    layoutState = layoutState,
                                    schemaViewModel = schemaViewModel,
                                    modelViewModel = modelViewModel,
                                    pluginViewModel = pluginViewModel,
                                    layoutViewModel = layoutViewModel,
                                    onNavigateToDetail = onNavigateToDetail,
                                    onNavigateToModelDetail = onNavigateToModelDetail,
                                    onNavigateToPluginDetail = onNavigateToPluginDetail,
                                    onNavigateToLayoutDetail = onNavigateToLayoutDetail,
                                )
                            }
                        }
                    } else if (visibleSections.isEmpty()) {
                        item {
                            if (marketLoading || homeState.isLoading) {
                                MarketCenterBox(
                                    modifier = Modifier.fillParentMaxSize(),
                                    content = { CircularProgressIndicator() },
                                )
                            } else {
                                MarketCenterBox(
                                    modifier = Modifier.fillParentMaxSize(),
                                    content = {
                                        Text(
                                            tr(R.string.s_zanwuneirong),
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                    },
                                )
                            }
                        }
                    } else {
                        visibleSections.forEach { (section, entries) ->
                            item(key = "home_section_${section.id}_header") {
                                HomeSectionHeader(section.title, section.subtitle)
                            }
                            item(key = "home_section_${section.id}_items") {
                                HomeEntryGroup(
                                    entries = entries,
                                    schemaState = schemaState,
                                    modelState = modelState,
                                    pluginState = pluginState,
                                    layoutState = layoutState,
                                    schemaViewModel = schemaViewModel,
                                    modelViewModel = modelViewModel,
                                    pluginViewModel = pluginViewModel,
                                    layoutViewModel = layoutViewModel,
                                    onNavigateToDetail = onNavigateToDetail,
                                    onNavigateToModelDetail = onNavigateToModelDetail,
                                    onNavigateToPluginDetail = onNavigateToPluginDetail,
                                    onNavigateToLayoutDetail = onNavigateToLayoutDetail,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/* ------------------------------- 方案 Tab ------------------------------- */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SchemesMarketTab(
    viewModel: SchemaMarketViewModel,
    onNavigateToDetail: (String) -> Unit,
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var isRefreshing by remember { mutableStateOf(false) }
    val pullRefreshState = rememberPullToRefreshState()

    LaunchedEffect(uiState.toastMessage) {
        uiState.toastMessage?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            viewModel.clearToast()
        }
    }
    LaunchedEffect(uiState.isLoading) {
        if (!uiState.isLoading) isRefreshing = false
    }
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = {
            isRefreshing = true
            viewModel.loadSchemes()
        },
        state = pullRefreshState,
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (uiState.availableTags.isNotEmpty()) {
                CategoryChips(
                    categories = uiState.availableTags,
                    selected = uiState.selectedTag,
                    onSelect = { viewModel.selectTag(if (it == uiState.selectedTag) null else it) },
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when {
                    uiState.isLoading && uiState.schemes.isEmpty() -> item {
                        MarketCenterBox(
                            modifier = Modifier.fillParentMaxSize(),
                            content = {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator()
                                    Spacer(Modifier.height(12.dp))
                                    Text(tr(R.string.s_zhengzaijiazaifanganshichang), style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        )
                    }

                    uiState.errorMessage != null && uiState.schemes.isEmpty() -> item {
                        MarketCenterBox(
                            modifier = Modifier.fillParentMaxSize(),
                            content = {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        uiState.errorMessage ?: tr(R.string.s_jiazaishibai),
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    Button(onClick = { viewModel.loadSchemes() }) { Text(tr(R.string.s_zhongshi)) }
                                }
                            }
                        )
                    }

                    uiState.filteredSchemes.isEmpty() -> item {
                        MarketCenterBox(
                            modifier = Modifier.fillParentMaxSize(),
                            content = {
                                Text(tr(R.string.s_meiyoupipeidefangan), style = MaterialTheme.typography.bodyMedium)
                            }
                        )
                    }

                    else -> {
                        items(uiState.filteredSchemes, key = { it.scheme.id }) { item ->
                            val (iconContainer, iconContent) = schemeCategoryColors(item.scheme.tags.firstOrNull())
                            MarketStoreCard(
                                icon = schemeCategoryIcon(item.scheme.tags.firstOrNull()),
                                iconContainerColor = iconContainer,
                                iconContentColor = iconContent,
                                title = item.scheme.name.ifEmpty { item.scheme.id },
                                subtitle = item.scheme.description,
                                metaLine = buildString {
                                    if (item.scheme.author.isNotEmpty()) append(tr(R.string.s_zuozhe_2, item.scheme.author))
                                    val totalBytes = item.scheme.versions
                                        .firstOrNull { it.version == uiState.selectedVersions[item.scheme.id] }
                                        ?.downloadUrls?.sumOf { dl ->
                                            dl.size?.removeSuffix(" MB")?.trim()?.toDoubleOrNull()
                                                ?.let { (it * 1024.0 * 1024.0).toLong() } ?: 0L
                                        } ?: 0L
                                    if (totalBytes > 0) {
                                        if (item.scheme.author.isNotEmpty()) append("  ·  ")
                                        append("${"%.1f".format(totalBytes / (1024.0 * 1024.0))} MB")
                                    }
                                },
                                onCardClick = { onNavigateToDetail(item.scheme.id) },
                                trailing = {
                                    SchemeTrailingButton(
                                        item = item,
                                        uiState = uiState,
                                        onDownload = { viewModel.downloadScheme(item) },
                                        onUpdate = { viewModel.updateScheme(item) },
                                    )
                                },
                            )
                        }
                        item {
                            Spacer(Modifier.height(8.dp))
                            val updatedAt = uiState.updatedAt.takeIf { it.isNotBlank() }
                            val sourceLabel = if (uiState.source.isNotBlank()) tr(R.string.s_laiyuan, uiState.source) else tr(R.string.s_laizi_xime_guanfangyuan)
                            val footerText = buildString {
                                append(tr(R.string.s_gong_gefangan, uiState.filteredSchemes.size, sourceLabel))
                                if (updatedAt != null) append(tr(R.string.s_gengxinyu, updatedAt))
                                append("）")
                            }
                            Text(
                                footerText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline,
                                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SchemeTrailingButton(
    item: MarketSchemeItem,
    uiState: SchemaMarketUiState,
    onDownload: () -> Unit,
    onUpdate: () -> Unit = onDownload,
) {
    val scheme = item.scheme
    when {
        uiState.downloadingId == scheme.id -> {
            OutlinedButton(onClick = onDownload, enabled = false) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("${(uiState.downloadProgress * 100).toInt()}%")
                }
            }
        }

        !item.compatible -> OutlinedButton(onClick = {}, enabled = false) {
            Text(tr(R.string.s_xu_app, item.minAppVersion))
        }

        scheme.id in uiState.downloadedIds && item.hasUpdate -> Button(
            onClick = onUpdate,
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(
                // 更新按钮用第三色与「获取」的主色区分，便于一眼定位可更新项
                containerColor = MaterialTheme.colorScheme.tertiary,
                contentColor = MaterialTheme.colorScheme.onTertiary,
            ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(tr(R.string.s_gengxin))
        }

        scheme.id in uiState.downloadedIds -> Text(
            tr(R.string.s_yianzhuang),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
        )

        else -> Button(
            onClick = onDownload,
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(tr(R.string.s_xiazai))
        }
    }
}

/* ------------------------------- 模型 Tab ------------------------------- */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelsMarketTab(
    viewModel: ModelManagementViewModel,
    onNavigateToDetail: (String) -> Unit,
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var isRefreshing by remember { mutableStateOf(false) }
    val pullRefreshState = rememberPullToRefreshState()

    // 从本地模型管理页删除后返回时，重新检查本地下载状态
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshDownloadedState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(uiState.toastMessage) {
        uiState.toastMessage?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            viewModel.clearToast()
        }
    }
    LaunchedEffect(uiState.isLoading) {
        if (!uiState.isLoading) isRefreshing = false
    }

    val categories = listOf(
        null to tr(R.string.s_quanbu),
        ModelCategory.PREDICTION to tr(R.string.s_lianxiang),
        ModelCategory.HANDWRITING to tr(R.string.s_shouxie),
        ModelCategory.ASR to tr(R.string.s_yuyin),
        ModelCategory.OTHER to tr(R.string.s_qita),
    )

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = {
            isRefreshing = true
            viewModel.refresh()
        },
        state = pullRefreshState,
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            CategoryChips(
                categories = categories.map { it.second },
                selected = uiState.selectedCategory?.let { c ->
                    categories.firstOrNull { it.first == c }?.second
                },
                onSelect = { label ->
                    val target = categories.firstOrNull { it.second == label }?.first
                    viewModel.selectCategory(if (target == uiState.selectedCategory) null else target)
                },
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when {
                    uiState.isLoading && uiState.models.isEmpty() -> item {
                        MarketCenterBox(
                            modifier = Modifier.fillParentMaxSize(),
                            content = {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator()
                                    Spacer(Modifier.height(12.dp))
                                    Text(tr(R.string.s_zhengzaijiazaimoxingshichang), style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        )
                    }

                    uiState.filteredModels.isEmpty() -> item {
                        MarketCenterBox(
                            modifier = Modifier.fillParentMaxSize(),
                            content = {
                                Text(tr(R.string.s_zanwumoxing), style = MaterialTheme.typography.bodyMedium)
                            }
                        )
                    }

                    else -> {
                        items(uiState.filteredModels, key = { it.model.id }) { item ->
                            val (iconContainer, iconContent) = modelCategoryColors(item.model.category)
                            MarketStoreCard(
                                icon = modelCategoryIcon(item.model.category),
                                iconContainerColor = iconContainer,
                                iconContentColor = iconContent,
                                title = item.model.name,
                                subtitle = item.model.description.ifEmpty { item.model.id },
                                metaLine = buildString {
                                    append(modelCategoryLabel(item.model.category))
                                    val sizeLabel = if (item.isDownloaded && item.diskSize > 0) {
                                        modelFormatSize(item.diskSize)
                                    } else {
                                        item.model.size.ifEmpty { null }?.let { tr(R.string.s_yue, it) }
                                    }
                                    if (sizeLabel != null) {
                                        append("  ·  $sizeLabel")
                                    }
                                },
                                onCardClick = { onNavigateToDetail(item.model.id) },
                                trailing = {
                                    ModelTrailingButton(
                                        item = item,
                                        onDownload = { viewModel.downloadModel(item.model.id) },
                                    )
                                },
                            )
                        }
                        item {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                tr(R.string.s_gong_gemoxing_moxingweibenditu_a2f7f, uiState.filteredModels.size),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline,
                                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelTrailingButton(
    item: ModelItemState,
    onDownload: () -> Unit,
) {
    val downloadState = item.downloadState
    when {
        downloadState is ModelDownloadState.Downloading -> {
            Column(
                modifier = Modifier.width(96.dp),
                horizontalAlignment = Alignment.End,
            ) {
                Text(
                    "${(downloadState.progress * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { downloadState.progress },
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f),
                )
            }
        }
        downloadState is ModelDownloadState.Error -> {
            Text(
                tr(R.string.s_xiazaishibai_3),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(end = 4.dp),
            )
        }
        item.isDownloaded && item.hasUpdate -> {
            Column(horizontalAlignment = Alignment.End) {
                Button(
                    onClick = onDownload,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        // 更新按钮用第三色与「获取」的主色区分，便于一眼定位可更新项
                        containerColor = MaterialTheme.colorScheme.tertiary,
                        contentColor = MaterialTheme.colorScheme.onTertiary,
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(tr(R.string.s_gengxin))
                }
                Text(
                    item.installedVersion.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        item.isDownloaded -> Text(
            tr(R.string.s_yianzhuang),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
        )
        else -> Button(
            onClick = onDownload,
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(tr(R.string.s_xiazai))
        }
    }
}

/* ------------------------------- 插件 Tab ------------------------------- */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PluginsMarketTab(
    viewModel: PluginMarketViewModel,
    onNavigateToDetail: (String) -> Unit,
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var isRefreshing by remember { mutableStateOf(false) }
    val pullRefreshState = rememberPullToRefreshState()

    // 每次进入插件 Tab 时刷新本地已安装状态（如从插件设置页卸载后返回），
    // 不重新拉取网络索引，避免缓存 installed=true 残留
    LaunchedEffect(Unit) {
        viewModel.refreshInstalledState()
    }

    LaunchedEffect(uiState.toastMessage) {
        uiState.toastMessage?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            viewModel.clearToast()
        }
    }
    LaunchedEffect(uiState.isLoading) {
        if (!uiState.isLoading) isRefreshing = false
    }

    // 分类筛选展示本地化名称，选中值仍用 pluginType 原值；按常用分类优先排序
    val categoryOrder = listOf("tool", "speech", "prediction", "emoji", "clipboard_sync", "backup")
    val orderedCategories = uiState.availableCategories.sortedBy { type ->
        categoryOrder.indexOf(type).takeIf { it >= 0 } ?: Int.MAX_VALUE
    }
    val categories = listOf(null to tr(R.string.s_quanbu)) +
        orderedCategories.map { it to pluginCategoryLabel(it) }

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = {
            isRefreshing = true
            viewModel.refresh()
        },
        state = pullRefreshState,
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (categories.size > 1) {
                CategoryChips(
                    categories = categories.map { it.second },
                    selected = uiState.selectedCategory?.let { c ->
                        categories.firstOrNull { it.first == c }?.second
                    },
                    onSelect = { label ->
                        val target = categories.firstOrNull { it.second == label }?.first
                        viewModel.selectCategory(if (target == uiState.selectedCategory) null else target)
                    },
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when {
                    uiState.isLoading && uiState.plugins.isEmpty() -> item {
                        MarketCenterBox(
                            modifier = Modifier.fillParentMaxSize(),
                            content = {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator()
                                    Spacer(Modifier.height(12.dp))
                                    Text(tr(R.string.s_zhengzaijiazaichajianshichang), style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        )
                    }

                    uiState.errorMessage != null && uiState.plugins.isEmpty() -> item {
                        MarketCenterBox(
                            modifier = Modifier.fillParentMaxSize(),
                            content = {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        uiState.errorMessage ?: tr(R.string.s_jiazaishibai),
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    Button(onClick = { viewModel.loadPlugins() }) { Text(tr(R.string.s_zhongshi)) }
                                }
                            }
                        )
                    }

                    uiState.filteredPlugins.isEmpty() -> item {
                        MarketCenterBox(
                            modifier = Modifier.fillParentMaxSize(),
                            content = {
                                Text(tr(R.string.s_zanwuchajian), style = MaterialTheme.typography.bodyMedium)
                            }
                        )
                    }

                    else -> {
                        items(uiState.filteredPlugins, key = { it.plugin.id }) { item ->
                            val icon = pluginCategoryIcon(item.plugin.pluginType)
                            val (iconContainer, iconContent) = pluginCategoryColors(item.plugin.pluginType)
                            MarketStoreCard(
                                icon = icon,
                                iconText = item.plugin.icon,
                                iconContainerColor = iconContainer,
                                iconContentColor = iconContent,
                                title = item.plugin.name.ifEmpty { item.plugin.id },
                                subtitle = item.plugin.description,
                                metaLine = buildString {
                                    if (item.plugin.author.isNotEmpty()) append(tr(R.string.s_zuozhe_2, item.plugin.author))
                                    val typeLabel = pluginCategoryLabel(item.plugin.pluginType)
                                    if (typeLabel.isNotEmpty()) {
                                        if (item.plugin.author.isNotEmpty()) append("  ·  ")
                                        append(typeLabel)
                                    }
                                },
                                onCardClick = { onNavigateToDetail(item.plugin.id) },
                                trailing = {
                                    PluginTrailingButton(
                                        item = item,
                                        uiState = uiState,
                                        onDownload = {
                                            viewModel.downloadPlugin(item.plugin.id)
                                        },
                                    )
                                },
                            )
                        }
                        item {
                            Spacer(Modifier.height(8.dp))
                            val updatedAt = uiState.updatedAt.takeIf { it.isNotBlank() }
                            val sourceLabel = if (uiState.source.isNotBlank()) tr(R.string.s_laiyuan, uiState.source) else tr(R.string.s_laizi_xime_guanfangyuan)
                            val footerText = buildString {
                                append(tr(R.string.s_gong_gechajian, uiState.filteredPlugins.size, sourceLabel))
                                if (updatedAt != null) append(tr(R.string.s_gengxinyu, updatedAt))
                                append("）")
                            }
                            Text(
                                footerText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline,
                                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PluginTrailingButton(
    item: MarketPluginItem,
    uiState: PluginMarketUiState,
    onDownload: () -> Unit,
) {
    val plugin = item.plugin
    when {
        uiState.downloadingId == plugin.id -> {
            OutlinedButton(onClick = onDownload, enabled = false) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("${(uiState.downloadProgress * 100).toInt()}%")
                }
            }
        }

        !item.compatible -> OutlinedButton(onClick = {}, enabled = false) {
            Text(tr(R.string.s_xu_app, item.minAppVersion))
        }

        item.installed && item.hasUpdate -> Button(
            onClick = onDownload,
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(
                // 更新按钮用第三色与「获取」的主色区分，便于一眼定位可更新项
                containerColor = MaterialTheme.colorScheme.tertiary,
                contentColor = MaterialTheme.colorScheme.onTertiary,
            ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(tr(R.string.s_gengxin))
        }

        item.installed -> Text(
            tr(R.string.s_yianzhuang),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
        )

        else -> Button(
            onClick = onDownload,
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(tr(R.string.s_xiazai))
        }
    }
}

/* ------------------------- 通用商店卡片 & 组件 ------------------------- */

/**
 * Tab 文字的更新角标：count > 0 时在文字右侧显示红色数字徽标（M3 Badge），
 * 告知用户该分类下有多少项可更新。横排占位而非 BadgedBox 叠加——Tab 的
 * text 区域是紧凑单行文本，叠加式角标会压在文字上；count == 0 时不渲染。
 */
@Composable
private fun TabUpdateBadge(count: Int, content: @Composable () -> Unit) {
    if (count <= 0) {
        content()
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        content()
        Spacer(Modifier.width(5.dp))
        Badge {
            Text(
                text = if (count > 99) "99+" else "$count",
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

/** 紧凑商店条目内容：封面 / 分类图标 + 标题 / 描述 + 右侧操作区，用于独立卡片与分组列表。 */
@Composable
private fun MarketStoreRowContent(
    icon: ImageVector,
    iconContainerColor: Color,
    iconContentColor: Color,
    title: String,
    subtitle: String,
    metaLine: String,
    onCardClick: () -> Unit,
    trailing: @Composable () -> Unit,
    /** 索引 v2 的 manifest.icon 字符图标：非空时优先于分类图标渲染。 */
    iconText: String = "",
    /** 可选图片图标（布局封面），设置后优先于 icon / iconText。 */
    iconUrl: String? = null,
    iconSize: Dp = 56.dp,
) {
    val context = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCardClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(iconSize)
                .clip(RoundedCornerShape(12.dp))
                .background(iconContainerColor),
            contentAlignment = Alignment.Center,
        ) {
            if (!iconUrl.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context).data(iconUrl).crossfade(true).build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else if (iconText.isNotEmpty()) {
                Text(
                    iconText,
                    color = iconContentColor,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            } else {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = iconContentColor,
                    modifier = Modifier.size(iconSize * 0.5f),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (metaLine.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    metaLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = settingsSecondaryColor(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (subtitle.isNotEmpty()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = settingsSecondaryColor(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        trailing()
    }
}

/** 独立商店卡片（列表 Tab 使用）。 */
@Composable
private fun MarketStoreCard(
    icon: ImageVector,
    iconContainerColor: Color,
    iconContentColor: Color,
    title: String,
    subtitle: String,
    metaLine: String,
    onCardClick: () -> Unit,
    trailing: @Composable () -> Unit,
    iconText: String = "",
    iconUrl: String? = null,
    iconSize: Dp = 56.dp,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        MarketStoreRowContent(
            icon = icon,
            iconContainerColor = iconContainerColor,
            iconContentColor = iconContentColor,
            title = title,
            subtitle = subtitle,
            metaLine = metaLine,
            onCardClick = onCardClick,
            trailing = trailing,
            iconText = iconText,
            iconUrl = iconUrl,
            iconSize = iconSize,
        )
    }
}

/** 横向滚动的分类 FilterChip 行（二级分类导航）。 */
@Composable
private fun CategoryChips(
    categories: List<String>,
    selected: String?,
    badges: Map<String, Int> = emptyMap(),
    onSelect: (String) -> Unit,
) {
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        contentPadding = PaddingValues(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(categories) { _, category ->
            FilterChip(
                selected = category == selected,
                onClick = { onSelect(category) },
                shape = RoundedCornerShape(50),
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                ),
                label = {
                    val count = badges[category] ?: 0
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(category, style = MaterialTheme.typography.labelMedium)
                        if (count > 0) {
                            Spacer(Modifier.width(5.dp))
                            Badge {
                                Text(
                                    text = if (count > 99) "99+" else "$count",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                    }
                },
            )
        }
    }
}

/** 居中容器：空态/加载/错误占位。 */
@Composable
internal fun MarketCenterBox(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            content()
        }
    }
}

/** 详情页标签 chip。 */
@Composable
private fun MarketTag(text: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/** 详情页元信息行（key: value）。 */
@Composable
private fun DetailMetaRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = settingsSecondaryColor(),
            modifier = Modifier.width(96.dp),
        )
        Text(
            value,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

/* ------------------------------- 方案详情页 ------------------------------- */

/** 方案详情页。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MarketSchemeDetailContent(
    schemeId: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val viewModel: SchemaMarketViewModel = viewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(uiState.toastMessage) {
        uiState.toastMessage?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            viewModel.clearToast()
        }
    }

    val item = uiState.schemes.firstOrNull { it.scheme.id == schemeId }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tr(R.string.s_fanganxiangqing)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tr(R.string.s_fanhui))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        },
    ) { padding ->
        when {
            uiState.isLoading && item == null -> MarketCenterBox {
                CircularProgressIndicator()
            }

            item == null -> MarketCenterBox {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        tr(R.string.s_weizhaodaogaifangan),
                        style = MaterialTheme.typography.bodyMedium,
                        color = settingsSecondaryColor(),
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { viewModel.loadSchemes() }) { Text(tr(R.string.s_zhongxinjiazai)) }
                }
            }

            else -> SchemeDetailBody(
                item = item,
                uiState = uiState,
                viewModel = viewModel,
                modifier = Modifier.padding(padding),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SchemeDetailBody(
    item: MarketSchemeItem,
    uiState: SchemaMarketUiState,
    viewModel: SchemaMarketViewModel,
    modifier: Modifier = Modifier,
) {
    val scheme = item.scheme
    val (iconContainer, iconContent) = schemeCategoryColors(scheme.tags.firstOrNull())
    val selectedVersion = uiState.selectedVersions[scheme.id] ?: scheme.currentVersion
    val selectedVersionObj = scheme.versions.firstOrNull { it.version == selectedVersion }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(iconContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        schemeCategoryIcon(scheme.tags.firstOrNull()),
                        contentDescription = null,
                        tint = iconContent,
                        modifier = Modifier.size(36.dp),
                    )
                }
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        scheme.name.ifEmpty { scheme.id },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (scheme.author.isNotEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            scheme.author,
                            style = MaterialTheme.typography.bodyMedium,
                            color = settingsSecondaryColor(),
                        )
                    }
                }
            }
        }

        if (scheme.description.isNotEmpty()) {
            item {
                Text(
                    scheme.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = settingsSecondaryColor(),
                )
            }
        }

        if (scheme.tags.isNotEmpty()) {
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    scheme.tags.forEach { tag -> MarketTag(tag) }
                }
            }
        }

        if (scheme.dependencies.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        tr(R.string.s_yilai),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        scheme.dependencies.forEach { dep -> MarketTag(dep) }
                    }
                }
            }
        }

        if (scheme.warning.isNotEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                ) {
                    Text(
                        scheme.warning,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
        }

        item {
            Text(
                tr(R.string.s_banbenlishi),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }

        if (scheme.versions.isEmpty()) {
            item {
                Text(
                    tr(R.string.s_zanwubanbenxinxi),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
        } else {
            items(scheme.versions, key = { it.version }) { v ->
                SchemeVersionCard(
                    version = v,
                    selected = v.version == selectedVersion,
                    onClick = { viewModel.selectVersion(scheme.id, v.version) },
                    trailing = {
                        SchemeVersionDownloadButton(
                            item = item,
                            uiState = uiState,
                            version = v.version,
                            onDownload = { viewModel.downloadScheme(item, v.version) },
                        )
                    },
                )
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (scheme.appVersion.isNotEmpty()) {
                    DetailMetaRow(tr(R.string.s_app_banbenyaoqiu), scheme.appVersion)
                }
                if (scheme.license.isNotEmpty()) {
                    DetailMetaRow(tr(R.string.s_xukezheng), scheme.license)
                }
                if (scheme.homepage.isNotEmpty()) {
                    DetailMetaRow(tr(R.string.s_zhuye), scheme.homepage)
                }
            }
        }

        item {
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** 版本卡片内嵌下载按钮（Play Store 风格）。 */
@Composable
private fun SchemeVersionDownloadButton(
    item: MarketSchemeItem,
    uiState: SchemaMarketUiState,
    version: String,
    onDownload: () -> Unit,
) {
    val scheme = item.scheme
    when {
        uiState.downloadingId == scheme.id -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(6.dp))
                Text(
                    "${(uiState.downloadProgress * 100).toInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        !item.compatible -> OutlinedButton(
            onClick = {},
            enabled = false,
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        ) {
            Text(tr(R.string.s_xu_app, item.minAppVersion), style = MaterialTheme.typography.labelSmall)
        }

        scheme.id in uiState.downloadedIds -> OutlinedButton(
            onClick = onDownload,
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        ) {
            Text(tr(R.string.s_zhongxinxiazai), style = MaterialTheme.typography.labelSmall)
        }

        else -> Button(
            onClick = onDownload,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
        ) {
            Text(tr(R.string.s_xiazai), style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun SchemeVersionCard(
    version: SchemeVersion,
    selected: Boolean,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit = {},
) {
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onClick() }
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${version.version}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (selected) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = tr(R.string.s_dangqianbanben),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                trailing()
            }
            if (version.date.isNotEmpty()) {
                Text(
                    version.date,
                    style = MaterialTheme.typography.labelSmall,
                    color = settingsSecondaryColor(),
                )
            }
            if (version.changelog.isNotEmpty()) {
                Text(
                    version.changelog,
                    style = MaterialTheme.typography.bodySmall,
                    color = settingsSecondaryColor(),
                )
            }
            val totalBytes = version.downloadUrls.sumOf { dl ->
                dl.size?.removeSuffix(" MB")?.trim()?.toDoubleOrNull()
                    ?.let { (it * 1024.0 * 1024.0).toLong() } ?: 0L
            }
            if (totalBytes > 0) {
                Text(
                    "${"%.1f".format(totalBytes / (1024.0 * 1024.0))} MB",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
        }
    }
}

/* ------------------------------- 模型详情页 ------------------------------- */

/** 模型详情页。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MarketModelDetailContent(
    modelId: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val viewModel: ModelManagementViewModel = viewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(uiState.toastMessage) {
        uiState.toastMessage?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            viewModel.clearToast()
        }
    }

    val item = uiState.models.firstOrNull { it.model.id == modelId }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tr(R.string.s_moxingxiangqing)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tr(R.string.s_fanhui))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        },
    ) { padding ->
        when {
            uiState.isLoading && item == null -> MarketCenterBox {
                CircularProgressIndicator()
            }

            item == null -> MarketCenterBox {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        tr(R.string.s_weizhaodaogaimoxing),
                        style = MaterialTheme.typography.bodyMedium,
                        color = settingsSecondaryColor(),
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { viewModel.refresh() }) { Text(tr(R.string.s_zhongxinjiazai)) }
                }
            }

            else -> ModelDetailBody(
                item = item,
                uiState = uiState,
                viewModel = viewModel,
                modifier = Modifier.padding(padding),
            )
        }
    }
}

@Composable
private fun ModelDetailBody(
    item: ModelItemState,
    uiState: ModelManagementUiState,
    viewModel: ModelManagementViewModel,
    modifier: Modifier = Modifier,
) {
    val model = item.model
    val (iconContainer, iconContent) = modelCategoryColors(model.category)
    val selectedVersion = uiState.selectedVersions[model.id]
        ?: model.versions.firstOrNull()?.version.orEmpty()
    val selectedVersionObj = model.versions.firstOrNull { it.version == selectedVersion }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(iconContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        modelCategoryIcon(model.category),
                        contentDescription = null,
                        tint = iconContent,
                        modifier = Modifier.size(36.dp),
                    )
                }
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        model.name,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        modelCategoryLabel(model.category),
                        style = MaterialTheme.typography.bodyMedium,
                        color = settingsSecondaryColor(),
                    )
                }
            }
        }

        if (model.description.isNotEmpty()) {
            item {
                Text(
                    model.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = settingsSecondaryColor(),
                )
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Default.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        tr(R.string.s_shiyongbendimoxingshiyoudaijia_b08bc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }

        if (selectedVersionObj != null && selectedVersionObj.size.isNotEmpty()) {
            item {
                DetailMetaRow(tr(R.string.s_daxiao), selectedVersionObj.size)
            }
        } else if (model.size.isNotEmpty()) {
            item {
                DetailMetaRow(tr(R.string.s_daxiao), model.size)
            }
        }

        item {
            Text(
                tr(R.string.s_banbenlishi),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }

        if (model.versions.isEmpty()) {
            item {
                Text(
                    tr(R.string.s_zanwubanbenxinxi),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
        } else {
            items(model.versions, key = { it.version }) { v ->
                ModelVersionCard(
                    version = v,
                    selected = v.version == selectedVersion,
                    onClick = { viewModel.selectVersion(model.id, v.version) },
                    trailing = {
                        ModelVersionDownloadButton(
                            item = item,
                            version = v,
                            onDownload = { viewModel.downloadModel(model.id, v) },
                        )
                    },
                )
            }
        }

        item {
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** 模型版本卡片内嵌下载按钮（Play Store 风格）。 */
@Composable
private fun ModelVersionDownloadButton(
    item: ModelItemState,
    version: ModelVersion,
    onDownload: () -> Unit,
) {
    val downloadState = item.downloadState
    when {
        downloadState is ModelDownloadState.Downloading -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(6.dp))
                Text(
                    "${(downloadState.progress * 100).toInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        downloadState is ModelDownloadState.Error -> {
            Text(
                tr(R.string.s_xiazaishibai_3),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        item.isDownloaded -> Text(
            tr(R.string.s_yianzhuang),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
        )

        else -> Button(
            onClick = onDownload,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
        ) {
            Text(tr(R.string.s_xiazai), style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun ModelVersionCard(
    version: ModelVersion,
    selected: Boolean,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit = {},
) {
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onClick() }
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${version.version}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (selected) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = tr(R.string.s_dangqianbanben),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                trailing()
            }
            if (version.date.isNotEmpty()) {
                Text(
                    version.date,
                    style = MaterialTheme.typography.labelSmall,
                    color = settingsSecondaryColor(),
                )
            }
            if (version.changelog.isNotEmpty()) {
                Text(
                    version.changelog,
                    style = MaterialTheme.typography.bodySmall,
                    color = settingsSecondaryColor(),
                )
            }
            if (version.size.isNotEmpty()) {
                Text(
                    version.size,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
        }
    }
}

/* ------------------------------- 图标映射 ------------------------------- */

private fun schemeCategoryIcon(tag: String?): ImageVector = Icons.Default.AutoAwesome

/** 方案分类色块：统一用 primaryContainer，随主题变化。 */
@Composable
private fun schemeCategoryColors(tag: String?): Pair<Color, Color> {
    val scheme = MaterialTheme.colorScheme
    return scheme.primaryContainer to scheme.onPrimaryContainer
}

/** 模型分类色块：按类别用 M3 分层容器色。 */
@Composable
private fun modelCategoryColors(category: ModelCategory): Pair<Color, Color> {
    val scheme = MaterialTheme.colorScheme
    return when (category) {
        ModelCategory.PREDICTION ->
            scheme.primaryContainer to scheme.onPrimaryContainer
        ModelCategory.HANDWRITING ->
            scheme.secondaryContainer to scheme.onSecondaryContainer
        ModelCategory.ASR ->
            scheme.tertiaryContainer to scheme.onTertiaryContainer
        ModelCategory.OTHER ->
            scheme.surfaceContainerHighest to scheme.onSurfaceVariant
    }
}

private fun modelCategoryIcon(category: ModelCategory): ImageVector = when (category) {
    ModelCategory.PREDICTION -> Icons.Default.AutoAwesome
    ModelCategory.ASR -> Icons.Default.GraphicEq
    ModelCategory.HANDWRITING -> Icons.Outlined.Gesture
    ModelCategory.OTHER -> Icons.Default.AutoAwesome
}

/** 插件分类图标（pluginType 用 PluginCategory 的 id：emoji/speech/prediction）。 */
private fun pluginCategoryIcon(pluginType: String): ImageVector = when (pluginType) {
    "emoji" -> Icons.Default.SentimentSatisfiedAlt
    "speech" -> Icons.Default.GraphicEq
    "prediction" -> Icons.Default.AutoAwesome
    "clipboard_sync" -> Icons.Default.Sync
    "tool" -> Icons.Default.AutoFixHigh
    "backup" -> Icons.Default.CloudUpload
    else -> Icons.Default.Extension
}

/** 插件分类色块。 */
@Composable
private fun pluginCategoryColors(pluginType: String): Pair<Color, Color> {
    val scheme = MaterialTheme.colorScheme
    return when (pluginType) {
        "emoji" -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        "speech" -> scheme.primaryContainer to scheme.onPrimaryContainer
        "prediction" -> scheme.secondaryContainer to scheme.onSecondaryContainer
        else -> scheme.surfaceContainerHighest to scheme.onSurfaceVariant
    }
}

private fun pluginCategoryLabel(pluginType: String): String = when (pluginType) {
    "emoji" -> tr(R.string.s_biaoqing)
    "speech" -> tr(R.string.s_yuyinzhuanwenben)
    "prediction" -> tr(R.string.s_zhinengyuce)
    "clipboard_sync" -> tr(R.string.s_jiantiebantongbu)
    "tool" -> tr(R.string.s_gongju)
    "backup" -> tr(R.string.s_yunbeifen)
    else -> tr(R.string.s_qita)
}

/** 激活方式显示文案（索引 v2 activation）：single=单选激活 / multi=多选激活；未声明返回空。 */
private fun pluginActivationLabel(activation: String): String = when (activation) {
    "single" -> tr(R.string.s_danxuanjihuo)
    "multi" -> tr(R.string.s_duoxuanjihuo)
    else -> ""
}

/** 能力声明摘要（索引 v2 capabilities，已知能力拼接；无已知能力返回空）。 */
internal fun pluginCapabilitiesSummary(plugin: MarketPlugin): String = buildString {
    plugin.capabilities.speech?.let { speech ->
        if (speech.inputMode == "streaming") append(tr(R.string.s_liushishibie))
        if (speech.supportsPartialResults) {
            if (isNotEmpty()) append("、")
            append(tr(R.string.s_zhichibufenjieguo))
        }
    }
    plugin.capabilities.tool?.let { tool ->
        when (tool.display) {
            "direct" -> {
                if (isNotEmpty()) append("、")
                append(tr(R.string.s_zhijiediaoyong))
            }
            "passive" -> {
                if (isNotEmpty()) append("、")
                append(tr(R.string.s_beidongzhanshi))
            }
        }
    }
}

internal fun modelCategoryLabel(category: ModelCategory): String = when (category) {
    ModelCategory.PREDICTION -> tr(R.string.s_lianxiang)
    ModelCategory.ASR -> tr(R.string.s_yuyin)
    ModelCategory.HANDWRITING -> tr(R.string.s_shouxie)
    ModelCategory.OTHER -> tr(R.string.s_qita)
}

internal fun modelFormatSize(bytes: Long): String {
    return when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> "${"%.1f".format(bytes.toDouble() / (1024 * 1024))} MB"
    }
}

/* ---------------------------- 插件详情页 ---------------------------- */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PluginMarketDetailContent(
    pluginId: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val viewModel: PluginMarketViewModel = viewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    // 进入详情页时刷新本地已安装状态（卸载后返回不再残留 installed=true）
    LaunchedEffect(Unit) {
        viewModel.refreshInstalledState()
    }

    LaunchedEffect(uiState.toastMessage) {
        uiState.toastMessage?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            viewModel.clearToast()
        }
    }

    val item = uiState.plugins.firstOrNull { it.plugin.id == pluginId }
    val localItem = remember(item, pluginId) {
        if (item == null) {
            com.kingzcheung.xime.plugin.ExtensionManager.getAllInstalledPlugins()
                .find { it.id == pluginId }
                ?.let { info ->
                    MarketPluginItem(
                        plugin = MarketPlugin(
                            id = info.id,
                            name = info.name,
                            author = "",
                            description = info.description,
                            pluginType = info.category.id,
                            currentVersion = info.versionName,
                            versions = listOf(PluginVersion(version = info.versionName)),
                        ),
                        compatible = true,
                        minAppVersion = info.minHostVersion.orEmpty(),
                        installed = true,
                        installedVersion = info.versionName,
                    )
                }
        } else {
            null
        }
    }
    val displayItem = item ?: localItem

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tr(R.string.s_chajianxiangqing)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tr(R.string.s_fanhui))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        },
    ) { padding ->
        when {
            uiState.isLoading && displayItem == null -> MarketCenterBox {
                CircularProgressIndicator()
            }

            displayItem == null -> MarketCenterBox {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        tr(R.string.s_weizhaodaogaichajian),
                        style = MaterialTheme.typography.bodyMedium,
                        color = settingsSecondaryColor(),
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { viewModel.loadPlugins() }) { Text(tr(R.string.s_zhongxinjiazai)) }
                }
            }

            else -> PluginDetailBody(
                item = displayItem,
                uiState = uiState,
                viewModel = viewModel,
                modifier = Modifier.padding(padding),
            )
        }
    }
}

@Composable
private fun PluginDetailBody(
    item: MarketPluginItem,
    uiState: PluginMarketUiState,
    viewModel: PluginMarketViewModel,
    modifier: Modifier = Modifier,
) {
    val plugin = item.plugin
    val (iconContainer, iconContent) = pluginCategoryColors(plugin.pluginType)
    val selectedVersion = uiState.selectedVersions[plugin.id]
        ?: plugin.resolvedVersion()?.version.orEmpty()

    val installedPlugin = remember(item.plugin.id, item.installed) {
        if (item.installed) {
            PluginManager.getAllInstallPlugins().find { it.id == item.plugin.id }
        } else {
            null
        }
    }
    val context = LocalContext.current
    val declaredHosts = installedPlugin?.declaredHosts.orEmpty()
    val networkHosts = remember(installedPlugin?.id, plugin.id, plugin.network) {
        if (installedPlugin != null) {
            (declaredHosts +
                ExtensionManager.getConfiguredNetworkHosts(context, installedPlugin.id) +
                SettingsPreferences.getPluginPendingHosts(context, installedPlugin.id)).distinct()
        } else {
            // 未安装：用索引 v2 声明的域名做联网预览
            plugin.network.hosts
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(iconContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    if (plugin.icon.isNotEmpty()) {
                        Text(
                            plugin.icon,
                            color = iconContent,
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    } else {
                        Icon(
                            pluginCategoryIcon(plugin.pluginType),
                            contentDescription = null,
                            tint = iconContent,
                            modifier = Modifier.size(36.dp),
                        )
                    }
                }
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        plugin.name.ifEmpty { plugin.id },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        pluginCategoryLabel(plugin.pluginType).ifEmpty { tr(R.string.s_chajian) },
                        style = MaterialTheme.typography.bodyMedium,
                        color = settingsSecondaryColor(),
                    )
                }
            }
        }

        if (plugin.description.isNotEmpty()) {
            item {
                Text(
                    plugin.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = settingsSecondaryColor(),
                )
            }
        }

        if (plugin.author.isNotEmpty()) {
            item {
                DetailMetaRow(tr(R.string.s_zuozhe), plugin.author)
            }
        }

        val typeLabel = pluginCategoryLabel(plugin.pluginType)
        if (typeLabel.isNotEmpty()) {
            item {
                DetailMetaRow(tr(R.string.s_leixing), typeLabel)
            }
        }

        // 索引 v2 元信息（旧索引无这些字段时各行为空串不渲染）
        val activationLabel = pluginActivationLabel(plugin.activation)
        if (activationLabel.isNotEmpty()) {
            item {
                DetailMetaRow(tr(R.string.s_jihuofangshi), activationLabel)
            }
        }
        if (plugin.platforms.isNotEmpty()) {
            item {
                DetailMetaRow(tr(R.string.s_pingtai), plugin.platforms.joinToString("、") { "Android" })
            }
        }
        if (plugin.minHostVersion.isNotBlank()) {
            item {
                DetailMetaRow(tr(R.string.s_xusuzhubanben), plugin.minHostVersion)
            }
        }
        val capabilitiesSummary = pluginCapabilitiesSummary(plugin)
        if (capabilitiesSummary.isNotEmpty()) {
            item {
                DetailMetaRow(tr(R.string.s_nengli), capabilitiesSummary)
            }
        }

        if (plugin.warning.isNotEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                ) {
                    Text(
                        plugin.warning,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
        }

        if (plugin.tags.isNotEmpty()) {
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    plugin.tags.forEach { tag -> MarketTag(tag) }
                }
            }
        }

        if (networkHosts.isNotEmpty()) {
            item {
                Text(
                    tr(R.string.s_wangluoquanxian),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        NetworkAccessSection(
                            pluginId = item.plugin.id,
                            pluginName = plugin.name.ifEmpty { plugin.id },
                            hosts = networkHosts,
                        )
                    }
                }
            }
        }

        item {
            Text(
                tr(R.string.s_banbenlishi),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }

        if (plugin.versions.isEmpty()) {
            item {
                Text(
                    tr(R.string.s_zanwubanbenxinxi),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
        } else {
            items(plugin.versions, key = { it.version }) { v ->
                PluginVersionCard(
                    version = v,
                    selected = v.version == selectedVersion,
                    onClick = { viewModel.selectVersion(plugin.id, v.version) },
                    trailing = {
                        PluginVersionDownloadButton(
                            item = item,
                            uiState = uiState,
                            version = v,
                            onDownload = { viewModel.downloadPlugin(plugin.id, v.version) },
                        )
                    },
                )
            }
        }

        item {
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** 插件版本卡片内嵌下载按钮（对齐模型版本卡）。 */
@Composable
private fun PluginVersionDownloadButton(
    item: MarketPluginItem,
    uiState: PluginMarketUiState,
    version: PluginVersion,
    onDownload: () -> Unit,
) {
    when {
        uiState.downloadingId == item.plugin.id -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(6.dp))
                Text(
                    "${(uiState.downloadProgress * 100).toInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        !item.compatible -> Text(
            tr(R.string.s_xu_app, item.minAppVersion),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
        )

        // 逐版本判定：只有"本机装的这一版"说已安装，只有"索引当前版"给更新，
        // 其余历史版本给「下载」（旧实现用插件级 installed → 每张卡都显示已安装）
        else -> when (
            pluginVersionAction(
                installedVersion = item.installedVersion,
                hasUpdate = item.hasUpdate,
                currentVersion = item.plugin.currentVersion,
                version = version.version,
            )
        ) {
            PluginVersionAction.Installed -> Text(
                tr(R.string.s_yianzhuang),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
            )

            PluginVersionAction.Update -> Button(
                onClick = onDownload,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    // 更新按钮用第三色与「下载」的主色区分，便于一眼定位可更新项
                    containerColor = MaterialTheme.colorScheme.tertiary,
                    contentColor = MaterialTheme.colorScheme.onTertiary,
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
            ) {
                Text(tr(R.string.s_gengxin), style = MaterialTheme.typography.labelSmall)
            }

            PluginVersionAction.Download -> Button(
                onClick = onDownload,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
            ) {
                Text(tr(R.string.s_xiazai), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun PluginVersionCard(
    version: PluginVersion,
    selected: Boolean,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit = {},
) {
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onClick() }
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${version.version}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (selected) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = tr(R.string.s_dangqianbanben),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                trailing()
            }
            if (version.date.isNotEmpty()) {
                Text(
                    version.date,
                    style = MaterialTheme.typography.labelSmall,
                    color = settingsSecondaryColor(),
                )
            }
            if (version.changelog.isNotEmpty()) {
                Text(
                    version.changelog,
                    style = MaterialTheme.typography.bodySmall,
                    color = settingsSecondaryColor(),
                )
            }
            if (version.size.isNotEmpty()) {
                Text(
                    version.size,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
        }
    }
}

/* ------------------------------- 布局 Tab ------------------------------- */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LayoutsMarketTab(
    viewModel: LayoutMarketViewModel,
    onNavigateToDetail: (String) -> Unit,
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var isRefreshing by remember { mutableStateOf(false) }
    val pullRefreshState = rememberPullToRefreshState()
    var confirmApply by remember { mutableStateOf<MarketLayoutItem?>(null) }

    LaunchedEffect(uiState.toastMessage) {
        uiState.toastMessage?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            viewModel.clearToast()
        }
    }
    LaunchedEffect(uiState.isLoading) {
        if (!uiState.isLoading) isRefreshing = false
    }

    confirmApply?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmApply = null },
            title = { Text(tr(R.string.s_yingyongbuju)) },
            text = {
                Column {
                    Text(
                        tr(
                            R.string.s_jiangfugaidangqiande_xime_cust_d2f7d,
                            target.layout.name.ifBlank { target.layout.id },
                        ),
                    )
                    if (target.layout.warning.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            target.layout.warning,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmApply = null
                    viewModel.applyLayout(target)
                }) { Text(tr(R.string.s_xiazai)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmApply = null }) { Text(tr(R.string.s_quxiao)) }
            },
        )
    }

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = {
            isRefreshing = true
            viewModel.loadLayouts(manual = true)
        },
        state = pullRefreshState,
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (uiState.availableTags.isNotEmpty()) {
                CategoryChips(
                    categories = uiState.availableTags,
                    selected = uiState.selectedTag,
                    onSelect = { viewModel.selectTag(if (it == uiState.selectedTag) null else it) },
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (uiState.hasAppliedLayout) {
                    item(key = "reset_applied_layout") {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = tr(R.string.s_jianpanbuju),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedButton(
                                onClick = { viewModel.resetLayout() },
                                enabled = uiState.installingId == null,
                            ) { Text(tr(R.string.s_huifumoren)) }
                        }
                    }
                }
                when {
                    uiState.isLoading && uiState.layouts.isEmpty() -> item {
                        MarketCenterBox(
                            modifier = Modifier.fillParentMaxSize(),
                            content = {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator()
                                    Spacer(Modifier.height(12.dp))
                                    Text(tr(R.string.s_zhengzaijiazaizhutiyubuju), style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        )
                    }

                    uiState.errorMessage != null && uiState.layouts.isEmpty() -> item {
                        MarketCenterBox(
                            modifier = Modifier.fillParentMaxSize(),
                            content = {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        uiState.errorMessage ?: tr(R.string.s_jiazaishibai),
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    Button(onClick = { viewModel.loadLayouts(manual = true) }) { Text(tr(R.string.s_zhongshi)) }
                                }
                            }
                        )
                    }

                    uiState.filteredLayouts.isEmpty() -> item {
                        MarketCenterBox(
                            modifier = Modifier.fillParentMaxSize(),
                            content = {
                                Text(tr(R.string.s_zanwuneirong), style = MaterialTheme.typography.bodyMedium)
                            }
                        )
                    }

                    else -> {
                        items(uiState.filteredLayouts, key = { it.layout.id }) { item ->
                            val layout = item.layout
                            val applied = uiState.appliedLayoutId == layout.id
                            MarketStoreCard(
                                icon = Icons.Outlined.Keyboard,
                                iconUrl = layout.cover.ifBlank { layout.screenshots.firstOrNull() },
                                iconSize = 56.dp,
                                iconContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                iconContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                title = layout.name.ifEmpty { layout.id },
                                subtitle = layout.description.ifEmpty { layout.id },
                                metaLine = buildString {
                                    if (layout.author.isNotEmpty()) append(tr(R.string.s_zuozhe_2, layout.author))
                                    if (layout.license.isNotEmpty()) {
                                        if (isNotEmpty()) append("  ·  ")
                                        append(layout.license)
                                    }
                                    if (layout.requiresSchemes.isNotEmpty()) {
                                        if (isNotEmpty()) append("  ·  ")
                                        append(tr(R.string.s_xu_fangan, layout.requiresSchemes.joinToString("、")))
                                    }
                                    if (applied && item.hasUpdate) {
                                        if (isNotEmpty()) append("  ·  ")
                                        append(tr(R.string.s_yougengxin))
                                    }
                                },
                                onCardClick = { onNavigateToDetail(layout.id) },
                                trailing = {
                                    LayoutTrailingButton(
                                        item = item,
                                        downloading = uiState.downloadingId == layout.id,
                                        downloadProgress = uiState.downloadProgress,
                                        onDownload = { viewModel.downloadLayout(item, layout.currentVersion) },
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LayoutTrailingButton(
    item: MarketLayoutItem,
    downloading: Boolean,
    downloadProgress: Float,
    onDownload: () -> Unit,
) {
    when {
        downloading -> {
            OutlinedButton(onClick = onDownload, enabled = false) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("${(downloadProgress * 100).toInt()}%")
                }
            }
        }

        !item.compatible -> OutlinedButton(onClick = {}, enabled = false) {
            Text(tr(R.string.s_xu_app, item.minAppVersion))
        }

        item.downloaded && item.hasUpdate -> Button(
            onClick = onDownload,
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.tertiary,
                contentColor = MaterialTheme.colorScheme.onTertiary,
            ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(tr(R.string.s_gengxin))
        }

        item.downloaded -> Text(
            tr(R.string.s_yixiazai),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
        )

        else -> Button(
            onClick = onDownload,
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(tr(R.string.s_xiazai))
        }
    }
}
