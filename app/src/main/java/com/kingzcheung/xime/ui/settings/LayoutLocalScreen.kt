package com.kingzcheung.xime.ui.settings

import com.kingzcheung.xime.R

import com.kingzcheung.xime.i18n.tr

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.twotone.Storefront
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.kingzcheung.xime.data.InstalledItemStore
import com.kingzcheung.xime.settings.IMPORTED_LAYOUT_ID
import com.kingzcheung.xime.settings.LayoutStore
import com.kingzcheung.xime.settings.MarketLayoutItem
import com.kingzcheung.xime.settings.SettingsPreferences
import com.kingzcheung.xime.viewmodel.LayoutMarketViewModel

private data class DownloadedLayoutRow(
    val id: String,
    val item: MarketLayoutItem?,
    val name: String,
    val description: String,
    val author: String,
    val version: String,
    val coverUrl: String?,
)

/** 本地布局管理：统一列表展示默认布局、当前导入/自定义布局与已下载布局。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LayoutLocalContent(
    onBack: () -> Unit,
    onNavigateToMarket: () -> Unit = {},
) {
    val context = LocalContext.current
    val viewModel: LayoutMarketViewModel = viewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var confirmReset by remember { mutableStateOf(false) }
    var confirmApplyId by remember { mutableStateOf<String?>(null) }
    var pendingDeleteId by remember { mutableStateOf<String?>(null) }
    var showMenu by remember { mutableStateOf(false) }
    var showWirelessSheet by remember { mutableStateOf(false) }
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importLayout(uri)
    }

    if (showWirelessSheet) {
        WirelessImportSheet(
            onDismiss = {
                showWirelessSheet = false
                viewModel.refreshLocalState()
            },
            onRefresh = { viewModel.refreshLocalState() },
        )
    }

    LaunchedEffect(uiState.toastMessage) {
        uiState.toastMessage?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            viewModel.clearToast()
        }
    }

    val layoutById = remember(uiState.layouts) { uiState.layouts.associateBy { it.layout.id } }
    val downloadedRows = remember(uiState.downloadedVersions, layoutById) {
        uiState.downloadedVersions.mapNotNull { (id, version) ->
            if (!LayoutStore.isDownloaded(context, id)) return@mapNotNull null
            val item = layoutById[id]
            val meta = InstalledItemStore.get(context, InstalledItemStore.KIND_LAYOUT, id)
            val layout = item?.layout
            DownloadedLayoutRow(
                id = id,
                item = item,
                name = layout?.name?.ifBlank { id } ?: meta?.name?.ifBlank { id } ?: id,
                description = layout?.description.orEmpty().ifBlank {
                    if (LayoutStore.isLocal(id)) tr(R.string.s_bendidaorubuju) else ""
                },
                author = layout?.author.orEmpty(),
                version = version.ifBlank { meta?.version.orEmpty() },
                coverUrl = layout?.cover?.takeIf { it.isNotBlank() },
            )
        }.sortedBy { it.name }
    }

    val hasApplied = uiState.hasAppliedLayout || uiState.appliedLayoutId.isNotBlank()
    val appliedIsDownloaded = uiState.appliedLayoutId.isNotBlank() && downloadedRows.any { it.id == uiState.appliedLayoutId }
    val appliedMeta = if (uiState.appliedLayoutId.isNotBlank() && uiState.appliedLayoutId != IMPORTED_LAYOUT_ID) {
        InstalledItemStore.get(context, InstalledItemStore.KIND_LAYOUT, uiState.appliedLayoutId)
    } else null
    val appliedFiles = remember(uiState.appliedLayoutId, uiState.hasAppliedLayout) {
        SettingsPreferences.getAppliedLayoutFiles(context)
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(tr(R.string.s_huifumoren)) },
            text = { Text(tr(R.string.s_quedinghuifumorenbuju)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    viewModel.resetLayout()
                }) { Text(tr(R.string.s_huifumoren), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text(tr(R.string.s_quxiao)) }
            },
        )
    }

    confirmApplyId?.let { id ->
        val row = downloadedRows.firstOrNull { it.id == id }
        val marketItem = layoutById[id]
        val name = row?.name ?: marketItem?.layout?.name?.ifBlank { id } ?: id
        AlertDialog(
            onDismissRequest = { confirmApplyId = null },
            title = { Text(tr(R.string.s_yingyongbuju)) },
            text = {
                Column {
                    Text(tr(R.string.s_jiangfugaidangqiande_xime_cust_d2f7d, name))
                    marketItem?.layout?.warning?.takeIf { it.isNotEmpty() }?.let { warning ->
                        Spacer(Modifier.height(8.dp))
                        Text(
                            warning,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmApplyId = null
                    viewModel.applyLayout(id)
                }) { Text(tr(R.string.s_yingyong)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmApplyId = null }) { Text(tr(R.string.s_quxiao)) }
            },
        )
    }

    pendingDeleteId?.let { id ->
        val name = downloadedRows.firstOrNull { it.id == id }?.name ?: id
        val isApplied = hasApplied && uiState.appliedLayoutId == id
        AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            title = { Text(tr(R.string.s_shanchubuju)) },
            text = {
                Column {
                    Text(tr(R.string.s_queding_shanchubuju, name))
                    if (isApplied) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            tr(R.string.s_shanchudangqianbuju_tishi),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingDeleteId = null
                    viewModel.deleteDownloadedLayout(id)
                }) { Text(tr(R.string.s_shanchu), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteId = null }) { Text(tr(R.string.s_quxiao)) }
            },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tr(R.string.s_bujuguanli)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tr(R.string.s_fanhui))
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.loadLayouts(manual = true) }) {
                        Icon(Icons.Default.Refresh, contentDescription = tr(R.string.s_shuaxin))
                    }
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = tr(R.string.s_gengduo))
                        }
                        DropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false },
                            offset = DpOffset(0.dp, 4.dp),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            DropdownMenuItem(
                                text = { Text(tr(R.string.s_bujushichang)) },
                                onClick = {
                                    showMenu = false
                                    onNavigateToMarket()
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.TwoTone.Storefront,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(tr(R.string.s_congwenjiandaorubuju)) },
                                onClick = {
                                    showMenu = false
                                    importLauncher.launch(arrayOf("*/*"))
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.FileOpen,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(tr(R.string.s_liulanqidaoru)) },
                                onClick = {
                                    showMenu = false
                                    showWirelessSheet = true
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.Wifi,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                },
                            )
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
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        ) {
            // 默认布局
            item(key = "default") {
                LayoutItemCard(
                    row = DownloadedLayoutRow(
                        id = "__default__",
                        item = null,
                        name = tr(R.string.s_buju_moren),
                        description = tr(R.string.s_xitongneizhibuju),
                        author = "",
                        version = "",
                        coverUrl = null,
                    ),
                    applied = !hasApplied,
                    installing = false,
                    currentMeta = null,
                    statusText = if (hasApplied) tr(R.string.s_weishiyong) else tr(R.string.s_dangqianshiyongzhong),
                    onApply = { confirmReset = true },
                )
            }

            // 当前布局不在已下载列表中（本地导入 / 自定义 / 旧版已应用布局）时也显示一行
            if (hasApplied && !appliedIsDownloaded) {
                item(key = "current") {
                    val imported = uiState.appliedLayoutId == IMPORTED_LAYOUT_ID
                    val custom = uiState.appliedLayoutId.isBlank()
                    LayoutItemCard(
                        row = DownloadedLayoutRow(
                            id = "__current__",
                            item = null,
                            name = when {
                                imported -> tr(R.string.s_bendidaorubuju)
                                custom -> tr(R.string.s_zidingyibuju)
                                appliedMeta?.name?.isNotBlank() == true -> appliedMeta.name
                                else -> uiState.appliedLayoutId
                            },
                            description = when {
                                custom -> tr(R.string.s_jianceshi_zidingyi_buju)
                                appliedMeta?.name?.isNotBlank() == true -> "v${uiState.appliedVersion}"
                                else -> ""
                            },
                            author = "",
                            version = uiState.appliedVersion,
                            coverUrl = null,
                        ),
                        applied = true,
                        installing = false,
                        currentMeta = if (appliedFiles.isNotEmpty()) tr(R.string.s_gewenjian, appliedFiles.size) else null,
                        statusText = tr(R.string.s_dangqianshiyongzhong),
                        onApply = {},
                    )
                }
            }

            if (downloadedRows.isNotEmpty()) {
                item(key = "downloaded_header") {
                    Text(
                        tr(R.string.s_yixiazaibuju),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }
                items(downloadedRows, key = { "layout_${it.id}" }) { row ->
                    val applied = uiState.appliedLayoutId == row.id
                    LayoutItemCard(
                        row = row,
                        applied = applied,
                        installing = uiState.installingId == row.id,
                        currentMeta = null,
                        statusText = if (applied) {
                            tr(R.string.s_dangqianshiyongzhong)
                        } else {
                            tr(R.string.s_yixiazai)
                        },
                        onApply = { confirmApplyId = row.id },
                        onDelete = { pendingDeleteId = row.id },
                    )
                }
            }

            item { Spacer(Modifier.height(8.dp)) }
        }
    }
}

@Composable
private fun LayoutItemCard(
    row: DownloadedLayoutRow,
    applied: Boolean,
    installing: Boolean,
    currentMeta: String?,
    statusText: String,
    onApply: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    val schemeReady = row.item?.let { it.schemeReady } ?: true
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    modifier = Modifier.size(52.dp),
                    shape = RoundedCornerShape(11.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    if (row.coverUrl != null) {
                        AsyncImage(
                            model = row.coverUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Outlined.Keyboard,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        row.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (row.description.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            row.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = settingsSecondaryColor(),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val metaParts = buildList {
                        row.author.takeIf { it.isNotBlank() }?.let { add(tr(R.string.s_zuozhe_2, it)) }
                        row.version.takeIf { it.isNotBlank() }?.let {
                            add(if (it == LayoutStore.LOCAL_VERSION) it else "v$it")
                        }
                        currentMeta?.takeIf { it.isNotBlank() }?.let { add(it) }
                    }
                    if (metaParts.isNotEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            metaParts.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (installing) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(tr(R.string.s_yingyongzhong), style = MaterialTheme.typography.labelSmall)
                } else {
                    Text(
                        statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (applied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    )
                }
                Spacer(Modifier.weight(1f))
                if (!installing && !applied) {
                    if (!schemeReady) {
                        OutlinedButton(
                            onClick = {},
                            enabled = false,
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                        ) {
                            Text(tr(R.string.s_queshaoyilai), style = MaterialTheme.typography.labelSmall)
                        }
                    } else {
                        OutlinedButton(
                            onClick = onApply,
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                        ) {
                            Text(tr(R.string.s_yingyong), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                if (!installing && onDelete != null) {
                    if (!applied) Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = onDelete,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(tr(R.string.s_shanchu), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}
