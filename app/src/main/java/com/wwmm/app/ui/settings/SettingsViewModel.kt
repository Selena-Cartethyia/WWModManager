package com.wwmm.app.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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

class SettingsViewModel(private val repo: ModRepository) : ViewModel() {

    data class UiState(
        val sourceDir: String = "",
        val targetDir: String = "",
        val linkMode: LinkMode = LinkMode.SYMLINK,
        val gameName: String = "",
        val busy: Boolean = false,
        val message: String? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        val c = repo.config
        _state.value = UiState(c.sourceDir, c.targetDir, c.linkMode, c.gameName)
    }

    fun setSource(v: String) = _state.update { it.copy(sourceDir = v, message = null) }
    fun setTarget(v: String) = _state.update { it.copy(targetDir = v, message = null) }
    fun setMode(m: LinkMode) = _state.update { it.copy(linkMode = m) }
    fun setGameName(v: String) = _state.update { it.copy(gameName = v) }

    /** 保存路径与模式。切换 symlink/copy 后需对已启用 MOD 重新开关一次才生效 */
    fun save() {
        val s = _state.value
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            try {
                withContext(Dispatchers.IO) {
                    repo.saveConfig(
                        AppConfig(
                            sourceDir = s.sourceDir.trim(),
                            targetDir = s.targetDir.trim(),
                            linkMode = s.linkMode,
                            gameName = s.gameName.ifBlank { "鸣潮 (Winlator)" },
                        )
                    )
                }
                _state.update { it.copy(busy = false, message = "已保存") }
            } catch (t: Throwable) {
                _state.update { it.copy(busy = false, message = "保存失败: ${t.message}") }
            }
        }
    }

    /** 重新执行目录接管（建目录/标记、迁移 target 下新出现的目录、处理旧 IMM 目录名） */
    fun retake() {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, message = null) }
            try {
                val msg = withContext(Dispatchers.IO) { repo.firstTimeSetup() }
                _state.update { it.copy(busy = false, message = msg) }
            } catch (t: Throwable) {
                _state.update { it.copy(busy = false, message = "接管失败: ${t.message}") }
            }
        }
    }

    fun exportTo(uri: Uri) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            try {
                withContext(Dispatchers.IO) {
                    repo.appContext.contentResolver.openOutputStream(uri)?.use {
                        it.write(repo.exportConfigJson().toByteArray())
                    } ?: error("无法写入所选位置")
                }
                _state.update { it.copy(busy = false, message = "配置已导出") }
            } catch (t: Throwable) {
                _state.update { it.copy(busy = false, message = "导出失败: ${t.message}") }
            }
        }
    }

    fun importFrom(uri: Uri) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            try {
                val text = withContext(Dispatchers.IO) {
                    repo.appContext.contentResolver.openInputStream(uri)?.use {
                        it.readBytes().decodeToString()
                    } ?: error("无法读取文件")
                }
                val cfg = withContext(Dispatchers.IO) { repo.importConfigJson(text) }
                if (cfg == null) {
                    _state.update { it.copy(busy = false, message = "JSON 解析失败") }
                } else {
                    _state.update {
                        it.copy(
                            busy = false,
                            message = "配置已导入",
                            sourceDir = cfg.sourceDir,
                            targetDir = cfg.targetDir,
                            linkMode = cfg.linkMode,
                            gameName = cfg.gameName,
                        )
                    }
                }
            } catch (t: Throwable) {
                _state.update { it.copy(busy = false, message = "导入失败: ${t.message}") }
            }
        }
    }
}
