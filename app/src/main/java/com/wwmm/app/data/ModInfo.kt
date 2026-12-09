package com.wwmm.app.data

    /**
     * 运行时的 MOD 条目（由 ModRepository 扫描得到，不直接持久化；
     * 持久化部分在 mod.json = ModMeta）。
     */
    data class ModInfo(
        val name: String,
        val category: String,
        /** source 侧 MOD 目录的绝对路径 */
        val path: String,
        /** target 侧是否存在对应的链接/副本 */
        val enabled: Boolean,
        val installedAt: Long,
        val addedAt: Long,
        val source: String,
        val note: String,
        val tags: List<String>,
        /** MOD 内所有 .ini 收集到的 hash（小写、去重），冲突检测用 */
        val hashes: List<String>,
        /** 目录内是否有 preview.png（3DMigoto/作者自带预览） */
        val hasPreview: Boolean = false,
        /**
         * 封面图完整路径（custom cover.png 优先，其次 preview.png；都没有为 null）。
         * UI 显示封面、CoverDialog 大图均以此为准。
         */
        val coverPath: String? = null,
    )

/**
 * 一组冲突：同一个 hash 被多个“同时启用”的 MOD 使用。
 */
data class ConflictGroup(
    val hash: String,
    val mods: List<ModInfo>,
)

/**
 * 导入结果：success=false 时 message 说明失败原因；
 * success=true 时 message 可能是成功提示，也可能是“无 .ini”之类的警告。
 */
data class ImportResult(
    val success: Boolean,
    val message: String,
    val mod: ModInfo? = null,
)
