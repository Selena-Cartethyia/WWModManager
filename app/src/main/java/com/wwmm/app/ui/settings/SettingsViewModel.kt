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
        /** 主题模式："system" / "light" / "dark" */
        val themeMode: String = "system",
        /** 桌面图标（LauncherAlias）当前是否可见 */
        val launcherVisible: Boolean = true,
        val busy: Boolean = false,
        val message: String? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        val c = repo.config
        _state.value = UiState(
            sourceDir = c.sourceDir,
            targetDir = c.targetDir,
            linkMode = c.linkMode,
            gameName = c.gameName,
            themeMode = c.themeMode,
            launcherVisible = repo.isLauncherIconVisible(),
        )
    }

    fun setSource(v: String) = _state.update { it.copy(sourceDir = v, message = null) }
    fun setTarget(v: String) = _state.update { it.copy(targetDir = v, message = null) }
    fun setMode(m: LinkMode) = _state.update { it.copy(linkMode = m) }
    fun setGameName(v: String) = _state.update { it.copy(gameName = v) }

    /**
     * 切换主题模式：立即持久化（在既有配置上只改 themeMode，不影响其他字段）。
     * MainActivity 订阅 configFlow，保存后主题马上生效，无需点“保存”。
     */
    fun setThemeMode(mode: String) {
        _state.update { it.copy(themeMode = mode) }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    repo.saveConfig(repo.config.copy(themeMode = mode))
                }
            } catch (_: Exception) {
                // 持久化失败时 UI 状态已切，下次进入设置页会回读真实配置
            }
        }
    }

    /**
     * 显示 / 隐藏桌面图标：root pm enable|disable LauncherAlias。
     * 成功后回读组件状态保证 UI 与真实状态一致；失败时提示需要 Root
     * 并回读真实状态让开关自然回弹。
     */
    fun setLauncherIcon(visible: Boolean) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { repo.setLauncherIconVisible(visible) }
            val actual = withContext(Dispatchers.IO) { repo.isLauncherIconVisible() }
            _state.update {
                it.copy(
                    launcherVisible = actual,
                    message = if (ok) {
                        if (actual) "桌面图标已显示" else "桌面图标已隐藏（拨号盘输入 *#*#9966#*#* 唤回）"
                    } else {
                        "修改失败：需要 Root 授权才能显示/隐藏桌面图标"
                    },
                )
            }
        }
    }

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
                            themeMode = s.themeMode,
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
                            themeMode = cfg.themeMode,
                        )
                    }
                }
            } catch (t: Throwable) {
                _state.update { it.copy(busy = false, message = "导入失败: ${t.message}") }
            }
        }
    }
}
