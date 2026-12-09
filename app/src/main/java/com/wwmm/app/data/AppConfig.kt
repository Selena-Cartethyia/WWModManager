package com.wwmm.app.data

import kotlinx.serialization.Serializable

/** MOD 启用方式：SYMLINK = 符号链接（同 IMM 默认）；COPY = 复制到 target */
@Serializable
enum class LinkMode { SYMLINK, COPY }

/**
 * 应用配置（持久化到私有目录 data.json，与 MOD 目录无关）。
 */
@Serializable
data class AppConfig(
    val sourceDir: String = "",
    val targetDir: String = "",
    val linkMode: LinkMode = LinkMode.SYMLINK,
    val gameName: String = "鸣潮 (Winlator)",
) {
    companion object {
        /** source 下的仓库目录：所有 MOD 文件实际存放于此 */
        const val MANAGED_SRC = "managedSRC"

        /** target 下的加载目录：3DMigoto 只从这里读取 */
        const val MANAGED_TGT = "managedTGT"

        /** 首次接管时创建的标记目录（同 PC 端 IMM 的机制），防止用户误把 source 当作游戏目录改动 */
        const val MARKER_SOURCE = "DISABLED - ALL MODS ARE STORED HERE (Managed by WWMM)"
        const val MARKER_TARGET = "DO NOT MODIFY (Managed by WWMM)"

        /** 旧版 PC 端 IMM 的标记目录名，用于 migrateLegacy */
        const val LEGACY_MARKER_SOURCE = "DISABLED - ALL MODS ARE STORED HERE (Managed by IMM)"
        const val LEGACY_MARKER_TARGET = "DO NOT MODIFY (Managed by IMM)"

        /** 迁移已有 MOD 时的默认分类 */
        const val DEFAULT_CATEGORY = "未分类"

        /** 3DMigoto 自身的配置目录，接管迁移时必须跳过 */
        const val SKIP_TGT_ENTRY = ".USER_PREFS"
    }
}
