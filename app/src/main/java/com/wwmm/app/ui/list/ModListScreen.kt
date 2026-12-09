package com.wwmm.app.ui.list

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import coil.compose.AsyncImage
import com.wwmm.app.WwmmApp
import com.wwmm.app.data.ConflictGroup
import com.wwmm.app.data.ModInfo
import java.io.File

/**
 * 主页：按分类折叠分组展示 MOD，搜索、导入、冲突检测徽章、长按菜单。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ModListScreen(onOpenSettings: () -> Unit, onNeedSetup: () -> Unit) {
    val app = LocalContext.current.applicationContext as WwmmApp
    val vm: ModListViewModel = viewModel(factory = viewModelFactory {
        initializer { ModListViewModel(app.container.repository) }
    })
    val s by vm.state.collectAsState()

    LaunchedEffect(Unit) { vm.refresh() }
    LaunchedEffect(s.needSetup) { if (s.needSetup) onNeedSetup() }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(s.message) {
        s.message?.let {
            snackbar.showSnackbar(it)
            vm.clearMessage()
        }
    }

    // SAF 选导入文件：不限 MIME，导入时按扩展名判断 zip / 7z
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.onFilePicked(uri)
    }

    // 分类折叠状态（默认展开）
    val expandedCats = remember { mutableStateMapOf<String, Boolean>() }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("WWModManager") },
                actions = {
                    // 冲突计数徽章：点击弹出冲突列表
                    BadgedBox(
                        badge = {
                            if (s.conflicts.isNotEmpty()) Badge { Text("${s.conflicts.size}") }
                        }
                    ) {
                        IconButton(onClick = { vm.setShowConflicts(true) }) {
                            Icon(Icons.Default.Warning, contentDescription = "冲突")
                        }
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "设置")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { importPicker.launch(arrayOf("*/*")) }) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("导入 MOD")
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            OutlinedTextField(
                value = s.query,
                onValueChange = vm::setQuery,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text("搜索 MOD / 分类 / 备注") },
                singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            )
            if (s.loading || s.busy) LinearProgressIndicator(Modifier.fillMaxWidth())

            val grouped = remember(s.allMods, s.query) {
                vm.filtered().groupBy { it.category }
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 96.dp),
            ) {
                grouped.forEach { (cat, mods) ->
                    item(key = "header_$cat") {
                        val expanded = expandedCats[cat] ?: true
                        CategoryHeader(cat, mods.size, expanded) { expandedCats[cat] = !expanded }
                    }
                    if (expandedCats[cat] ?: true) {
                        items(mods, key = { it.path }) { mod ->
                            val conflicted = s.conflicts.any { g ->
                                g.mods.any { it.path == mod.path }
                            }
                            ModRow(mod, conflicted, vm)
                        }
                    }
                }
                if (grouped.isEmpty() && !s.loading) {
                    item {
                        Text(
                            "还没有 MOD。点右下角导入 .zip/.7z，或到设置里检查目录配置。",
                            Modifier.padding(16.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    // ===== 导入：选完文件后弹分类选择对话框 =====
    s.pendingImport?.let { pending ->
        ImportCategoryDialog(
            fileName = pending.fileName,
            categories = s.allMods.map { it.category }.distinct(),
            onConfirm = { vm.confirmImport(it) },
            onDismiss = { vm.dismissImport() },
        )
    }
    // ===== 重命名 =====
    s.renameTarget?.let { mod ->
        var text by remember(mod.path) { mutableStateOf(mod.name) }
        AlertDialog(
            onDismissRequest = { vm.openRename(null) },
            title = { Text("重命名") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    label = { Text("MOD 名称") },
                )
            },
            confirmButton = {
                TextButton(onClick = { vm.confirmRename(mod, text) }) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { vm.openRename(null) }) { Text("取消") } },
        )
    }
    // ===== 备注 =====
    s.noteTarget?.let { mod ->
        var text by remember(mod.path) { mutableStateOf(mod.note) }
        AlertDialog(
            onDismissRequest = { vm.openNote(null) },
            title = { Text("备注 - ${mod.name}") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("备注") },
                )
            },
            confirmButton = {
                TextButton(onClick = { vm.confirmNote(mod, text) }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { vm.openNote(null) }) { Text("取消") } },
        )
    }
    // ===== 卸载确认 =====
    s.uninstallTarget?.let { mod ->
        AlertDialog(
            onDismissRequest = { vm.openUninstall(null) },
            title = { Text("卸载 ${mod.name}？") },
            text = {
                Text("将删除 MOD 仓库中的整个目录（含 mod.json），此操作不可恢复。" +
                    "若 MOD 当前已启用，target 侧的链接/副本会一并清理。")
            },
            confirmButton = {
                TextButton(onClick = { vm.confirmUninstall(mod) }) { Text("卸载") }
            },
            dismissButton = { TextButton(onClick = { vm.openUninstall(null) }) { Text("取消") } },
        )
    }
    // ===== 冲突列表 =====
    if (s.showConflicts) {
        ConflictDialog(
            groups = s.conflicts,
            onKeep = { vm.keepOne(it) },
            onDismiss = { vm.setShowConflicts(false) },
        )
    }
}

@Composable
private fun CategoryHeader(cat: String, count: Int, expanded: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            "$cat ($count)",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/**
 * MOD 条目：预览图（preview.png，Coil；路径不可读时静默降级为占位图标）、
 * 名称 + 冲突红点、分类/备注/摘要、启用 Switch、更多操作菜单。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ModRow(mod: ModInfo, conflicted: Boolean, vm: ModListViewModel) {
    var menuOpen by remember(mod.path) { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = {}, onLongClick = { menuOpen = true })
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (mod.hasPreview) {
                AsyncImage(
                    model = File(mod.path, "preview.png"),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Icon(
                    Icons.Default.Extension,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(mod.name, style = MaterialTheme.typography.titleSmall)
                if (conflicted) {
                    Spacer(Modifier.width(6.dp))
                    Box(
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.error)
                    )
                }
            }
            Text(
                buildString {
                    append(mod.category)
                    if (mod.note.isNotBlank()) append(" · ${mod.note}")
                    if (mod.hashes.isNotEmpty()) append(" · ${mod.hashes.size} hash")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Switch(checked = mod.enabled, onCheckedChange = { vm.onToggle(mod, it) })
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Default.MoreVert, contentDescription = "更多操作")
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("重命名") },
                    onClick = { menuOpen = false; vm.openRename(mod) },
                )
                DropdownMenuItem(
                    text = { Text("改备注") },
                    onClick = { menuOpen = false; vm.openNote(mod) },
                )
                DropdownMenuItem(
                    text = { Text("卸载") },
                    onClick = { menuOpen = false; vm.openUninstall(mod) },
                )
            }
        }
    }
}

@Composable
private fun ImportCategoryDialog(
    fileName: String,
    categories: List<String>,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(categories.firstOrNull() ?: "未分类") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择分类") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("文件: $fileName", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    label = { Text("分类") },
                )
                categories.take(6).forEach { c ->
                    TextButton(onClick = { text = c }) { Text(c) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(text.trim()) }) { Text("导入") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun ConflictDialog(
    groups: List<ConflictGroup>,
    onKeep: (ConflictGroup) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("资源冲突（${groups.size} 组）") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (groups.isEmpty()) {
                    Text("当前启用的 MOD 没有检测到 hash 冲突")
                }
                groups.forEach { g ->
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                "hash: ${g.hash.take(20)}…",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                            g.mods.forEach {
                                Text(
                                    "• ${it.category} / ${it.name}",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            TextButton(onClick = { onKeep(g) }) {
                                Text("只保留第一个（禁用其余）")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}
