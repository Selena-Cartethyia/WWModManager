package com.wwmm.app.ui.setup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wwmm.app.core.RootShell
import com.wwmm.app.data.AppConfig
import com.wwmm.app.data.LinkMode
import com.wwmm.app.repo.ModRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SetupViewModel(private val repo: ModRepository) : ViewModel() {

    data class UiState(
        val sourceDir: String = "",
        val targetDir: String = "",
        val linkMode: LinkMode = LinkMode.SYMLINK,
        val rootOk: Boolean? = null,
        val rootMessage: String? = null,
        val busy: Boolean = false,
        val message: String? = null,
        val done: Boolean = false,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        // 已有配置时预填，方便重新进入初始设置页修改
        val cfg = repo.config
        if (cfg.sourceDir.isNotBlank()) {
            _state.update {
                it.copy(sourceDir = cfg.sourceDir, targetDir = cfg.targetDir, linkMode = cfg.linkMode)
            }
        }
    }

    fun setSource(v: String) = _state.update { it.copy(sourceDir = v, message = null) }
    fun setTarget(v: String) = _state.update { it.copy(targetDir = v, message = null) }
    fun setMode(m: LinkMode) = _state.update { it.copy(linkMode = m) }

    /** SAF 转不出真实路径时的提示 */
    fun hintSafFallback() = _state.update {
        it.copy(message = "SAF 无法转换出真实路径，已填入 treeUri；请手动改成绝对路径（root 可直接访问）")
    }

    fun checkRoot() {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val (ok, msg) = withContext(Dispatchers.IO) { RootShell.checkRoot() }
            _state.update {
                it.copy(
                    busy = false,
                    rootOk = ok,
                    rootMessage = if (ok) "Root 可用：$msg" else "Root 不可用：$msg",
                )
            }
        }
    }

    fun runSetup() {
        val s = _state.value
        if (s.sourceDir.isBlank() || s.targetDir.isBlank()) {
            _state.update { it.copy(message = "两个目录都不能为空") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(busy = true, message = null) }
            try {
                val result = withContext(Dispatchers.IO) {
                    // 先落盘配置，再执行接管
                    repo.saveConfig(
                        AppConfig(
                            sourceDir = s.sourceDir.trim(),
                            targetDir = s.targetDir.trim(),
                            linkMode = s.linkMode,
                            gameName = repo.config.gameName,
                        )
                    )
                    repo.firstTimeSetup()
                }
                _state.update { it.copy(busy = false, done = true, message = result) }
            } catch (t: Throwable) {
                _state.update { it.copy(busy = false, message = "接管失败: ${t.message}") }
            }
        }
    }
}
