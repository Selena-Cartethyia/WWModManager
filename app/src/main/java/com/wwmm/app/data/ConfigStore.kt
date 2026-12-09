package com.wwmm.app.data

import android.content.Context
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

/**
 * 应用自身配置的持久化（私有目录 filesDir/data.json）。
 * 这里用普通 java.io 即可 —— 私有目录不需要 root；
 * MOD 目录相关的所有 IO 才走 RootShell。
 *
 * config 状态同时暴露为 StateFlow（configFlow），供 MainActivity 订阅并在
 * 主题模式变化时实时重建主题。
 */
class ConfigStore(context: Context) {

    private val file = File(context.filesDir, "data.json")

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _config = MutableStateFlow(load())

    /** 配置状态流：save() 时更新，观察者（如 MainActivity 的主题）随之刷新 */
    val configFlow: StateFlow<AppConfig> = _config.asStateFlow()

    var config: AppConfig
        get() = _config.value
        private set(value) {
            _config.value = value
        }

    private fun load(): AppConfig = try {
        if (file.exists()) {
            json.decodeFromString(AppConfig.serializer(), file.readText())
        } else {
            AppConfig()
        }
    } catch (_: Exception) {
        // 配置损坏时回退到未配置状态，让用户重新走初始设置
        AppConfig()
    }

    fun save(next: AppConfig) {
        config = next
        file.writeText(json.encodeToString(AppConfig.serializer(), config))
    }

    /** 配置导出（设置页的 JSON 导出/导入） */
    fun toJson(): String = json.encodeToString(AppConfig.serializer(), config)

    fun fromJson(text: String): AppConfig? = try {
        json.decodeFromString(AppConfig.serializer(), text)
    } catch (_: Exception) {
        null
    }
}
