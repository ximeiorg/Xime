package com.kingzcheung.xime.ui.settings

import android.widget.Toast
import com.kingzcheung.xime.R

import com.kingzcheung.xime.i18n.tr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableIntStateOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kingzcheung.xime.model.ModelManager
import com.kingzcheung.xime.speech.AsrSupport
import com.kingzcheung.xime.speech.AsrModelManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 集成在语音转文本设置页内的离线模型状态卡片。
 * 模型由"模型中心"下载（filesDir/models/<id>/），本卡片展示已安装模型的
 * 状态，并提供已安装模型间的切换（试加载成功后生效）。
 * 生效模型只从已安装模型里选；未下载任何模型时不默认指定模型，整卡可点跳转
 * 扩展商店的模型页（[onNavigateToDownload]）。
 */
@Composable
internal fun OfflineModelCard(
    onNavigateToDownload: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val modelManager = remember { AsrModelManager(context) }

    var showModelPicker by remember { mutableStateOf(false) }

    // 模型清单来自「模型中心」远程索引；进入本页时确保索引已加载，
    // 并订阅 StateFlow，索引返回后自动重组刷新可选项
    val indexedModels by ModelManager.modelsFlow.collectAsStateWithLifecycle()
    var refresh by remember { mutableIntStateOf(0) }
    var switching by remember { mutableStateOf(false) }
    var installedModels by remember { mutableStateOf(emptyList<AsrModelManager.AsrModelInfo>()) }
    var model by remember { mutableStateOf<AsrModelManager.AsrModelInfo?>(null) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            ModelManager.loadFromRemote(context)
        }
    }

    LaunchedEffect(indexedModels, refresh) {
        val snapshot = withContext(Dispatchers.IO) {
            val installed = modelManager.getAsrModels().filter { modelManager.isModelInstalled(it.id) }
            installed to modelManager.getSelectedModelInfo()
        }
        installedModels = snapshot.first
        model = snapshot.second
    }
    val downloaded = model != null

    // 有多个已安装模型时才需要切换入口
    val switchable = installedModels.size > 1

    Card(
        enabled = !switching,
        onClick = {
            // 无已安装模型：点击跳扩展商店下载；否则打开已安装模型选择（与"在线服务"一致的交互）
            if (installedModels.isEmpty()) onNavigateToDownload() else showModelPicker = true
        },
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (downloaded)
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                    else
                        MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Icon(
                        Icons.Default.Memory,
                        contentDescription = null,
                        tint = if (downloaded)
                            MaterialTheme.colorScheme.primary
                        else
                            MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp).size(24.dp)
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tr(R.string.s_lixianyuyinshibie),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = model?.let { "${it.name} · ${it.size}" } ?: tr(R.string.s_shangweianzhuangmoxing),
                        style = MaterialTheme.typography.bodySmall,
                        color = settingsSecondaryColor()
                    )
                }

                if (downloaded) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primary
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = tr(R.string.s_yianzhuang),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimary,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                when {
                    switchable -> {
                        Text(
                            text = tr(R.string.s_qiehuan),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    // 无已安装模型：右侧给出去下载入口，与整卡点击一致
                    installedModels.isEmpty() -> {
                        Text(
                            text = tr(R.string.s_quxiazai),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Text(
                text = model?.let { tr(R.string.s_shiyong_lixianshibie_wuwangluo_58a45, it.name) }
                    ?: tr(R.string.s_shangweianzhuangmoxing_dianjiq_fd6b5),
                style = MaterialTheme.typography.bodyMedium,
                color = settingsSecondaryColor()
            )

            if (downloaded) {
                TextButton(onClick = onNavigateToDownload, enabled = !switching) {
                    Text(tr(R.string.s_moxingguanli))
                }
            }

            if (showModelPicker) {
                SettingsSingleChoiceDialog(
                    title = tr(R.string.s_xuanzelixianyuyinmoxing),
                    options = installedModels
                        .map {
                            SettingsChoiceOption(
                                id = it.id,
                                title = it.name,
                                subtitle = "${it.size} · ${it.language}"
                            )
                        },
                    selectedId = model?.id,
                    onSelect = { id ->
                        showModelPicker = false
                        if (id != model?.id) {
                            switching = true
                            scope.launch {
                                try {
                                    val ok = withContext(Dispatchers.IO) { AsrSupport.select(context, id) }
                                    if (!ok) {
                                        Toast.makeText(context, tr(R.string.asr_switch_failed), Toast.LENGTH_LONG).show()
                                    }
                                } finally {
                                    switching = false
                                    refresh++
                                }
                            }
                        }
                    },
                    onDismiss = { showModelPicker = false }
                )
            }
        }
    }
}
