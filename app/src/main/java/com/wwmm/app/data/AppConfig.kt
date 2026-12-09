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
    /**
     * 主题模式："system"（跟随系统）/ "light"（浅色）/ "dark"（深色）。
     * 默认值保证旧版 data.json（无此字段）反序列化兼容。
     */
    val themeMode: String = "system",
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

        /**
         * 叠加层根目录 = targetDir 下的标记目录 "DO NOT MODIFY (Managed by WWMM)"。
         * hook（hook/MainHook）在目标进程中把 /data/user/0/<游戏包名>/<相对路径>
         * 重定向到 <overlayDir>/<相对路径>，用户在此目录按游戏数据目录的相对结构
         * 放置覆盖文件即可叠加原文件（同名才生效）。
         */
        const val OVERLAY_DIR_NAME = MARKER_TARGET

        /** hook 配置 SharedPreferences 的文件名（hook 侧经 XSharedPreferences 读取） */
        const val HOOK_PREFS_NAME = "wwmm_overlay"
        const val HOOK_KEY_OVERLAY_DIR = "overlay_dir"
        const val HOOK_KEY_ENABLED = "enabled"

        /** Xposed 作用域的默认目标游戏包名（鸣潮官方安卓客户端） */
        const val GAME_PACKAGE = "com.kurogame.wutheringwaves"

        /** hook 心跳标记文件名（位于游戏 cacheDir，Manager 侧据此判断 hook 是否活跃） */
        const val HOOK_HEARTBEAT_FILE = "wwmm_hook_active"

        /** targetDir 配置后可用的叠加层根目录完整路径 */
        fun overlayDirPath(targetDir: String): String = "$targetDir/$OVERLAY_DIR_NAME"
    }
}
