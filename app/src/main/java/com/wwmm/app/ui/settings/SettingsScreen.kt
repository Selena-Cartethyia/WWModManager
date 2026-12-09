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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
 * 设置页：修改路径、切换 symlink/copy 模式、重新执行接管、导出/导入配置、关于。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onNeedSetup: () -> Unit) {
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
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
            Text(
                "切换模式后，已启用的 MOD 需要重新开关一次才会按新模式重建 target 侧的链接/副本。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = vm::save, enabled = !s.busy) { Text("保存") }
                OutlinedButton(onClick = vm::retake, enabled = !s.busy) { Text("重新执行目录接管") }
            }
            s.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }

            HorizontalDivider()
            Text("配置文件", style = MaterialTheme.typography.titleSmall)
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

            OutlinedButton(onClick = onNeedSetup, modifier = Modifier.fillMaxWidth()) {
                Text("打开初始设置页")
            }

            HorizontalDivider()
            Text("关于", style = MaterialTheme.typography.titleSmall)
            Text(
                "WWModManager 仅管理 3DMigoto 的 Mods 目录（机制借鉴 PC 端 Integrated Mod Manager），" +
                    "不修改游戏本体、不注入任何进程或代码。MOD 属于本地客户端美化，" +
                    "官方态度与封禁风险请自行评估与承担。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
