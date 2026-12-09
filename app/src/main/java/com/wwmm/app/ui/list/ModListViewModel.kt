package com.wwmm.app.ui.list

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wwmm.app.data.ConflictGroup
import com.wwmm.app.data.ModInfo
import com.wwmm.app.repo.ModRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ModListViewModel(private val repo: ModRepository) : ViewModel() {

    /** SAF 选中的待导入文件（选完文件后弹分类对话框） */
    data class PendingImport(val uri: Uri, val fileName: String)

    data class UiState(
        val loading: Boolean = true,
        val allMods: List<ModInfo> = emptyList(),
        val conflicts: List<ConflictGroup> = emptyList(),
        val query: String = "",
        val busy: Boolean = false,
        val message: String? = null,
        /** 未配置路径时主页自动引导到初始设置页 */
        val needSetup: Boolean = false,
        val pendingImport: PendingImport? = null,
        val showConflicts: Boolean = false,
        val renameTarget: ModInfo? = null,
        val noteTarget: ModInfo? = null,
        val uninstallTarget: ModInfo? = null,
        /** 封面对话框当前展示的 MOD（点缩略图打开） */
        val coverTarget: ModInfo? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** 按名称/分类/备注过滤（供 UI 分组前调用） */
    fun filtered(): List<ModInfo> {
        val s = _state.value
        val q = s.query.trim()
        return if (q.isEmpty()) s.allMods else s.allMods.filter {
            it.name.contains(q, true) || it.category.contains(q, true) || it.note.contains(q, true)
        }
    }

    fun setQuery(q: String) = _state.update { it.copy(query = q) }
    fun setShowConflicts(v: Boolean) = _state.update { it.copy(showConflicts = v) }
    fun clearMessage() = _state.update { it.copy(message = null) }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            try {
                val mods = withContext(Dispatchers.IO) { repo.scanMods() }
                val conflicts = withContext(Dispatchers.IO) { repo.detectConflicts(mods) }
                _state.update {
                    it.copy(
                        loading = false,
                        allMods = mods,
                        conflicts = conflicts,
                        needSetup = repo.config.sourceDir.isBlank(),
                    )
                }
            } catch (t: Throwable) {
                _state.update {
                    it.copy(
                        loading = false,
                        message = "扫描失败: ${t.message}",
                        needSetup = repo.config.sourceDir.isBlank(),
                    )
                }
            }
        }
    }

    /** 开关：toggleMod 按 mod.enabled 取反执行 */
    fun onToggle(mod: ModInfo, @Suppress("UNUSED_PARAMETER") newChecked: Boolean) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            try {
                withContext(Dispatchers.IO) { repo.toggleMod(mod) }
                refresh()
            } catch (t: Throwable) {
                _state.update { it.copy(busy = false, message = "切换失败: ${t.message}") }
            }
        }
    }

    // ------------------------------------------------------------------
    // 导入
    // ------------------------------------------------------------------

    fun onFilePicked(uri: Uri) {
        viewModelScope.launch {
            val name = withContext(Dispatchers.IO) {
                repo.queryDisplayName(repo.appContext.contentResolver, uri) ?: "unknown"
            }
            _state.update { it.copy(pendingImport = PendingImport(uri, name)) }
        }
    }

    fun confirmImport(category: String) {
        val p = _state.value.pendingImport ?: return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, pendingImport = null) }
            val r = withContext(Dispatchers.IO) {
                repo.importMod(p.uri, category.ifBlank { "未分类" })
            }
            _state.update { it.copy(busy = false, message = r.message) }
            refresh()
        }
    }

    fun dismissImport() = _state.update { it.copy(pendingImport = null) }

    // ------------------------------------------------------------------
    // 重命名 / 备注 / 卸载
    // ------------------------------------------------------------------

    fun openRename(mod: ModInfo?) = _state.update { it.copy(renameTarget = mod) }
    fun openNote(mod: ModInfo?) = _state.update { it.copy(noteTarget = mod) }
    fun openUninstall(mod: ModInfo?) = _state.update { it.copy(uninstallTarget = mod) }
    fun openCover(mod: ModInfo?) = _state.update { it.copy(coverTarget = mod) }

    /** 自定义封面：把 SAF 选中的图片拷贝为 MOD 目录下的 cover.png */
    fun confirmCover(mod: ModInfo, uri: Uri) {
        viewModelScope.launch {
            _state.update { it.copy(coverTarget = null, busy = true) }
            val ok = withContext(Dispatchers.IO) { repo.setCustomCover(mod, uri) }
            _state.update {
                it.copy(busy = false, message = if (ok) "封面已更新: ${mod.name}" else "封面设置失败")
            }
            refresh()
        }
    }

    /** 恢复默认封面：删除自定义 cover.png（作者自带的 preview.png 保留） */
    fun removeCover(mod: ModInfo) {
        viewModelScope.launch {
            _state.update { it.copy(coverTarget = null, busy = true) }
            val ok = withContext(Dispatchers.IO) { repo.removeCustomCover(mod) }
            _state.update {
                it.copy(busy = false, message = if (ok) "已恢复默认封面" else "恢复封面失败")
            }
            refresh()
        }
    }

    fun confirmRename(mod: ModInfo, newName: String) {
        viewModelScope.launch {
            _state.update { it.copy(renameTarget = null, busy = true) }
            val ok = withContext(Dispatchers.IO) { repo.renameMod(mod, newName) }
            _state.update {
                it.copy(
                    busy = false,
                    message = if (ok != null) "已重命名为 ${ok.name}"
                    else "重命名失败（重名、为空或含非法字符）",
                )
            }
            refresh()
        }
    }

    fun confirmNote(mod: ModInfo, note: String) {
        viewModelScope.launch {
            _state.update { it.copy(noteTarget = null) }
            withContext(Dispatchers.IO) { repo.updateNote(mod, note) }
            refresh()
        }
    }

    fun confirmUninstall(mod: ModInfo) {
        viewModelScope.launch {
            _state.update { it.copy(uninstallTarget = null, busy = true) }
            try {
                withContext(Dispatchers.IO) { repo.uninstallMod(mod) }
                _state.update { it.copy(busy = false, message = "已卸载 ${mod.name}") }
            } catch (t: Throwable) {
                _state.update { it.copy(busy = false, message = "卸载失败: ${t.message}") }
            }
            refresh()
        }
    }

    /** 快捷解决冲突：保留组内第一个启用的 MOD，禁用其余 */
    fun keepOne(group: ConflictGroup) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            try {
                withContext(Dispatchers.IO) {
                    group.mods.drop(1).forEach { m ->
                        if (m.enabled) repo.toggleMod(m)
                    }
                }
                _state.update {
                    it.copy(busy = false, message = "已保留 ${group.mods.firstOrNull()?.name ?: "第一个"}")
                }
            } catch (t: Throwable) {
                _state.update { it.copy(busy = false, message = "处理失败: ${t.message}") }
            }
            refresh()
        }
    }
}
