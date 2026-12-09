package com.wwmm.app.ui.setup

import android.net.Uri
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
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.wwmm.app.core.SafPathUtil
import com.wwmm.app.data.LinkMode

/**
 * 初始设置页：配置 sourceDir / targetDir、启用方式、检测 Root、执行首次接管。
 */
@Composable
fun SetupScreen(onSetupDone: () -> Unit) {
    val app = LocalContext.current.applicationContext as WwmmApp
    val vm: SetupViewModel = viewModel(factory = viewModelFactory {
        initializer { SetupViewModel(app.container.repository) }
    })
    val s by vm.state.collectAsState()

    LaunchedEffect(s.done) { if (s.done) onSetupDone() }

    // SAF 目录选择：拿到 treeUri 后尽力转换成真实路径，失败则填 treeUri 并提示手输
    val srcPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            val real = SafPathUtil.treeToRealPath(uri)
            if (real != null) vm.setSource(real) else { vm.setSource(uri.toString()); vm.hintSafFallback() }
        }
    }
    val tgtPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            val real = SafPathUtil.treeToRealPath(uri)
            if (real != null) vm.setTarget(real) else { vm.setTarget(uri.toString()); vm.hintSafFallback() }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("WWModManager", style = MaterialTheme.typography.headlineMedium)
        Text(
            "管理鸣潮（Winlator 中运行的 PC 客户端）的 3DMigoto Mods 目录。" +
                "sourceDir 是 MOD 仓库（存放全部 MOD），targetDir 是 3DMigoto 实际加载的目录。" +
                "Winlator 的 drive_c 路径因人而异：可用下方 SAF 按钮选取（转换失败时手输最可靠），" +
                "查找方法见 README（d3dx.ini 的 include_recursive 行）。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        OutlinedTextField(
            value = s.sourceDir,
            onValueChange = vm::setSource,
            label = { Text("sourceDir（MOD 仓库）") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        OutlinedButton(onClick = { srcPicker.launch(null) }, modifier = Modifier.fillMaxWidth()) {
            Text("SAF 选择 sourceDir")
        }

        OutlinedTextField(
            value = s.targetDir,
            onValueChange = vm::setTarget,
            label = { Text("targetDir（3DMigoto 加载目录）") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        OutlinedButton(onClick = { tgtPicker.launch(null) }, modifier = Modifier.fillMaxWidth()) {
            Text("SAF 选择 targetDir")
        }

        Text("启用方式", style = MaterialTheme.typography.titleSmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(
                selected = s.linkMode == LinkMode.SYMLINK,
                onClick = { vm.setMode(LinkMode.SYMLINK) },
            )
            Text("符号链接（推荐）")
            Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = s.linkMode == LinkMode.COPY,
                    onClick = { vm.setMode(LinkMode.COPY) },
                )
                Text("复制模式")
            }
        }
        Text(
            "符号链接省空间且 source 改动实时生效；若 Winlator 的 Wine 遍历 symlink 目录异常，" +
                "请改用复制模式（之后可在设置里切换）。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Button(onClick = vm::checkRoot, enabled = !s.busy) { Text("检测 Root") }
        s.rootMessage?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = if (s.rootOk == true) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.error,
            )
        }

        Button(
            onClick = vm::runSetup,
            enabled = !s.busy && s.sourceDir.isNotBlank() && s.targetDir.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (s.busy) "处理中…" else "执行首次接管")
        }
        s.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
