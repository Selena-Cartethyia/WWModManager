package com.wwmm.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.wwmm.app.WwmmApp
import com.wwmm.app.data.LinkMode

/**
 * 设置页（Nova 风格：20dp 大圆角卡片分组、tonal 底色、留白慷慨）：
 * 修改路径、启用方式、主题模式、桌面图标显隐、重新执行接管、导出/导入配置、日志入口、关于。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onNeedSetup: () -> Unit,
    onOpenLog: () -> Unit,
) {
    val app = LocalContext.current.applicationContext as WwmmApp
    val vm: SettingsViewModel = viewModel(factory = viewModelFactory {
        initializer { SettingsViewModel(app.container.repository) }
    })
    val s by vm.state.collectAsState()

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> if (uri != null) vm.exportTo(uri) }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) vm.importFrom(uri) }

    // 隐藏桌面图标前的确认对话框
    var showHideConfirm by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // ── 路径与启用方式 ──
            SettingsCard(title = "路径与启用方式") {
                OutlinedTextField(
                    value = s.sourceDir,
                    onValueChange = vm::setSource,
                    label = { Text("sourceDir（MOD 仓库）") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = s.targetDir,
                    onValueChange = vm::setTarget,
                    label = { Text("targetDir（3DMigoto 加载目录）") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = s.gameName,
                    onValueChange = vm::setGameName,
                    label = { Text("游戏名称") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Text("启用方式", style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(
                        selected = s.linkMode == LinkMode.SYMLINK,
                        onClick = { vm.setMode(LinkMode.SYMLINK) },
                    )
                    Text("符号链接")
                    Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = s.linkMode == LinkMode.COPY,
                            onClick = { vm.setMode(LinkMode.COPY) },
                        )
                        Text("复制")
                    }
                }
                SectionHint(
                    "切换模式后，已启用的 MOD 需要重新开关一次才会按新模式重建 target 侧的链接/副本。"
                )
            }

            // ── 外观 ──
            SettingsCard(title = "外观") {
                ThemeRadioRow("跟随系统", s.themeMode == "system") { vm.setThemeMode("system") }
                ThemeRadioRow("浅色", s.themeMode == "light") { vm.setThemeMode("light") }
                ThemeRadioRow("深色", s.themeMode == "dark") { vm.setThemeMode("dark") }
                SectionHint("切换后立即保存并生效。")
            }

            // ── 操作 ──
            SettingsCard(title = "操作") {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = vm::save, enabled = !s.busy) { Text("保存") }
                    OutlinedButton(onClick = vm::retake, enabled = !s.busy) {
                        Text("重新执行目录接管")
                    }
                }
                s.message?.let { SectionHint(it) }
            }

            // ── 桌面图标 ──
            SettingsCard(title = "桌面图标") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "显示桌面图标",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = s.launcherVisible,
                        onCheckedChange = { visible ->
                            if (visible) {
                                vm.setLauncherIcon(true)
                            } else {
                                // 隐藏前确认，说明唤回方式
                                showHideConfirm = true
                            }
                        },
                    )
                }
                SectionHint(
                    "隐藏后不会删除应用与数据：在系统拨号盘输入 *#*#9966#*#* 唤回，" +
                        "或从 LSPosed 管理器打开本模块。"
                )
            }

            // ── 配置文件 ──
            SettingsCard(title = "配置文件") {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(
                        onClick = { exportLauncher.launch("wwmm_config.json") },
                        enabled = !s.busy,
                    ) { Text("导出 JSON") }
                    OutlinedButton(
                        onClick = { importLauncher.launch(arrayOf("*/*")) },
                        enabled = !s.busy,
                    ) { Text("导入 JSON") }
                }
            }

            // ── 日志 ──
            SettingsCard(title = "日志") {
                SectionHint("应用运行日志（按天保存，自动清理 7 天前的旧文件）。")
                OutlinedButton(onClick = onOpenLog) { Text("查看日志") }
            }

            // ── 其他 ──
            SettingsCard(title = "其他") {
                OutlinedButton(onClick = onNeedSetup, modifier = Modifier.fillMaxWidth()) {
                    Text("打开初始设置页")
                }
            }

            // ── 关于 ──
            SettingsCard(title = "关于") {
                SectionHint(
                    "WWModManager 仅管理 3DMigoto 的 Mods 目录（机制借鉴 PC 端 " +
                        "Integrated Mod Manager），不修改游戏本体、不注入任何进程或代码。" +
                        "MOD 属于本地客户端美化，官方态度与封禁风险请自行评估与承担。"
                )
            }
        }
    }

    // 隐藏桌面图标确认
    if (showHideConfirm) {
        AlertDialog(
            onDismissRequest = { showHideConfirm = false },
            title = { Text("隐藏桌面图标？") },
            text = {
                Text(
                    "隐藏后桌面上将不再显示本应用图标（应用与数据保留）。\n\n" +
                        "唤回方式：\n" +
                        "1. 系统拨号盘输入 *#*#9966#*#*；\n" +
                        "2. 从 LSPosed 管理器打开本模块。"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showHideConfirm = false
                        vm.setLauncherIcon(false)
                    }
                ) { Text("隐藏") }
            },
            dismissButton = {
                TextButton(onClick = { showHideConfirm = false }) { Text("取消") }
            },
        )
    }
}

/** Nova 风格设置分组卡：20dp 圆角、tonal 底色、标题 + 内容 */
@Composable
private fun SettingsCard(
    title: String,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
        ),
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

/** 主题模式单选行（外观卡片用） */
@Composable
private fun ThemeRadioRow(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = onSelect)
        Text(label)
    }
}

/** 分组内的小字说明/提示 */
@Composable
private fun SectionHint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
