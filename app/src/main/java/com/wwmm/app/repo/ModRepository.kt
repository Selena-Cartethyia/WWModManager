package com.wwmm.app.repo

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.wwmm.app.core.IniParser
import com.wwmm.app.core.RootShell
import com.wwmm.app.data.AppConfig
import com.wwmm.app.data.ConfigStore
import com.wwmm.app.data.ConflictGroup
import com.wwmm.app.data.ImportResult
import com.wwmm.app.data.LinkMode
import com.wwmm.app.data.ModInfo
import com.wwmm.app.data.ModJson
import com.wwmm.app.data.ModMeta
import java.io.File
import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.zip.ZipFile

/**
 * 核心业务层：目录接管、MOD 扫描/导入/开关/卸载/冲突检测。
 * 所有对 MOD 目录的 IO 都经由 RootShell（root shell）完成。
 */
class ModRepository(private val context: Context, private val store: ConfigStore) {

    val config: AppConfig get() = store.config

    /** 给 ViewModel 读写 SAF 文件用的应用上下文 */
    val appContext: Context get() = context.applicationContext

    fun saveConfig(next: AppConfig) = store.save(next)

    fun exportConfigJson(): String = store.toJson()

    fun importConfigJson(text: String): AppConfig? {
        val cfg = store.fromJson(text) ?: return null
        store.save(cfg)
        return cfg
    }

    // ------------------------------------------------------------------
    // 首次接管
    // ------------------------------------------------------------------

    /**
     * 首次接管（机制与 PC 端 IMM 一致）：
     * 1. 建 source/managedSRC 与 target/managedTGT，以及两个防误改标记目录；
     * 2. 把 target 下已有的一级 MOD 目录整体 mv 到 source/managedSRC/未分类，
     *    之后 target 只保留 managedTGT 与标记目录；
     * 3. 顺带执行 migrateLegacy() 兼容旧版 IMM 的目录名。
     */
    fun firstTimeSetup(): String {
        val cfg = store.config
        if (cfg.sourceDir.isBlank() || cfg.targetDir.isBlank()) {
            error("sourceDir / targetDir 未配置")
        }
        RootShell.mkdirs(cfg.sourceDir)
        RootShell.mkdirs(cfg.targetDir)
        val srcRoot = "${cfg.sourceDir}/${AppConfig.MANAGED_SRC}"
        val tgtRoot = "${cfg.targetDir}/${AppConfig.MANAGED_TGT}"
        RootShell.mkdirs(srcRoot)
        RootShell.mkdirs(tgtRoot)
        RootShell.mkdirs("${cfg.sourceDir}/${AppConfig.MARKER_SOURCE}")
        RootShell.mkdirs("${cfg.targetDir}/${AppConfig.MARKER_TARGET}")

        migrateLegacy()

        // 迁移 target 下已有内容（只动一级目录；3DMigoto 的 .USER_PREFS、
        // managedTGT 自身和标记目录必须跳过）
        val skip = setOf(
            AppConfig.MANAGED_TGT,
            AppConfig.MARKER_TARGET,
            AppConfig.LEGACY_MARKER_TARGET,
            AppConfig.SKIP_TGT_ENTRY,
        )
        var moved = 0
        for (f in RootShell.listDir(cfg.targetDir)) {
            if (!f.isDir || f.name in skip) continue
            val dst = "$srcRoot/${AppConfig.DEFAULT_CATEGORY}/${f.name}"
            RootShell.mkdirs(dst.substringBeforeLast('/'))
            if (RootShell.exists(dst)) {
                // 同名冲突：加时间戳后缀，绝不覆盖用户的既有数据
                RootShell.moveRecursive(
                    "${cfg.targetDir}/${f.name}",
                    "$dst-${System.currentTimeMillis()}",
                )
            } else {
                RootShell.moveRecursive("${cfg.targetDir}/${f.name}", dst)
            }
            moved++
        }
        return "接管完成，迁移了 $moved 个已有目录"
    }

    /**
     * 兼容旧版 PC 端 IMM：检测到旧标记目录名就改名成 WWMM 版本。
     * 两代的 MOD 目录结构一致（分类/MOD 目录/mod.json），无需额外迁移。
     */
    fun migrateLegacy() {
        val cfg = store.config
        val oldSrc = "${cfg.sourceDir}/${AppConfig.LEGACY_MARKER_SOURCE}"
        val newSrc = "${cfg.sourceDir}/${AppConfig.MARKER_SOURCE}"
        if (RootShell.exists(oldSrc) && !RootShell.exists(newSrc)) {
            RootShell.moveRecursive(oldSrc, newSrc)
        }
        val oldTgt = "${cfg.targetDir}/${AppConfig.LEGACY_MARKER_TARGET}"
        val newTgt = "${cfg.targetDir}/${AppConfig.MARKER_TARGET}"
        if (RootShell.exists(oldTgt) && !RootShell.exists(newTgt)) {
            RootShell.moveRecursive(oldTgt, newTgt)
        }
    }

    // ------------------------------------------------------------------
    // 扫描与元数据
    // ------------------------------------------------------------------

    /** 扫描 sourceDir/managedSRC 下的 <分类>/<MOD名>/，产出 ModInfo 列表 */
    fun scanMods(): List<ModInfo> {
        val cfg = store.config
        if (cfg.sourceDir.isBlank() || cfg.targetDir.isBlank()) return emptyList()
        val srcRoot = "${cfg.sourceDir}/${AppConfig.MANAGED_SRC}"
        val tgtRoot = "${cfg.targetDir}/${AppConfig.MANAGED_TGT}"
        if (!RootShell.exists(srcRoot)) return emptyList()

        val mods = mutableListOf<ModInfo>()
        for (cat in RootShell.listDir(srcRoot).filter { it.isDir }) {
            val catPath = "$srcRoot/${cat.name}"
            for (m in RootShell.listDir(catPath).filter { it.isDir }) {
                val modPath = "$catPath/${m.name}"
                val meta = readModMeta(modPath)
                mods += ModInfo(
                    name = m.name,
                    category = cat.name,
                    path = modPath,
                    enabled = RootShell.exists("$tgtRoot/${cat.name}/${m.name}"),
                    installedAt = meta.installedAt,
                    addedAt = meta.addedAt,
                    source = meta.source,
                    note = meta.note,
                    tags = meta.tags,
                    hashes = collectHashes(modPath),
                    hasPreview = RootShell.exists("$modPath/preview.png"),
                )
            }
        }
        return mods.sortedWith(compareBy({ it.category }, { it.name }))
    }

    /** 读 mod.json；不存在或损坏时返回默认值 */
    fun readModMeta(modPath: String): ModMeta {
        val f = "$modPath/mod.json"
        if (!RootShell.exists(f)) return ModMeta()
        return ModJson.decode(RootShell.readFileLines(f).joinToString("\n")) ?: ModMeta()
    }

    fun writeModMeta(modPath: String, meta: ModMeta) {
        RootShell.writeFileText("$modPath/mod.json", ModJson.encode(meta))
    }

    /**
     * 递归收集 MOD 内所有 .ini 的 hash=（3DMigoto 纹理哈希）。
     * 冲突检测的数据来源；一个 MOD 收集到空列表说明没有 .ini 或没有 hash。
     */
    fun collectHashes(modPath: String): List<String> {
        val hashes = LinkedHashSet<String>()
        for (ini in RootShell.findFiles(modPath, "*.ini")) {
            hashes.addAll(IniParser.parse(RootShell.readFileLines(ini)).hashes)
        }
        return hashes.toList()
    }

    // ------------------------------------------------------------------
    // 导入
    // ------------------------------------------------------------------

    /**
     * 导入 MOD（SAF 选中的 .zip / .7z）：
     * 1. 流式拷贝到应用 cache（SAF 只能给流）；
     * 2. commons-compress 解压到临时目录（zip 用 ZipFile，7z 用 SevenZFile）；
     * 3. 扁平化套娃目录：解压结果若是“单目录包裹”就上提一层，直到根下能直接看到
     *    .ini 或出现多个同级条目（同 IMM 的处理）；
     * 4. mv 到 sourceDir/managedSRC/<category>/<modName>，重名追加时间戳；
     * 5. 写 mod.json，扫描 hash，返回导入结果（含“无 .ini”警告）。
     */
    fun importMod(uri: Uri, category: String): ImportResult {
        val cfg = store.config
        return try {
            val resolver = context.contentResolver
            val displayName = queryDisplayName(resolver, uri) ?: "mod"
            val lower = displayName.lowercase()
            val baseName = sanitizeFileName(displayName.substringBeforeLast('.').ifBlank { "mod" })

            val cacheDir = File(context.cacheDir, "import_${System.currentTimeMillis()}")
            cacheDir.mkdirs()
            try {
                val archive = File(cacheDir, "archive${archiveExt(lower)}")
                resolver.openInputStream(uri)?.use { input ->
                    archive.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
                } ?: return ImportResult(false, "无法读取所选文件（SAF 输入流为空）")

                val extractDir = File(cacheDir, "extract")
                extractDir.mkdirs()
                when {
                    lower.endsWith(".zip") -> extractZip(archive, extractDir)
                    lower.endsWith(".7z") -> extract7z(archive, extractDir)
                    else -> return ImportResult(false, "仅支持 .zip / .7z 归档")
                }

                // 扁平化：根下没有直接可见的 .ini 且只有一个子目录时，进入子目录再来一轮
                var root: File = extractDir
                while (true) {
                    val children = root.listFiles() ?: break
                    val directIni = children.any { it.isFile && it.name.lowercase().endsWith(".ini") }
                    if (!directIni && children.size == 1 && children[0].isDirectory) {
                        root = children[0]
                    } else {
                        break
                    }
                }
                // 扁平化后根下若直接就是 MOD 内容（有 .ini），MOD 名取压缩包文件名；
                // 否则取最外层目录名
                val rootHasIni = root.listFiles()
                    ?.any { it.isFile && it.name.lowercase().endsWith(".ini") } == true
                val modName = if (rootHasIni) baseName else sanitizeFileName(root.name.ifBlank { baseName })

                val dstPath = "${cfg.sourceDir}/${AppConfig.MANAGED_SRC}/$category/$modName"
                val finalPath = if (RootShell.exists(dstPath)) {
                    "$dstPath (${System.currentTimeMillis()})"
                } else {
                    dstPath
                }
                val mv = RootShell.moveRecursive(root.absolutePath, finalPath)
                if (!mv.isSuccess) {
                    return ImportResult(false, "移动 MOD 失败: ${mv.errorText}")
                }

                val now = System.currentTimeMillis()
                writeModMeta(
                    finalPath,
                    ModMeta(source = displayName, addedAt = now, installedAt = 0),
                )
                val hashes = collectHashes(finalPath)
                val hasIni = hashes.isNotEmpty() || RootShell.findFiles(finalPath, "*.ini").isNotEmpty()
                val message = if (hasIni) {
                    "导入成功: $modName"
                } else {
                    "导入成功: $modName（警告：目录里没找到 .ini，请确认压缩包内容）"
                }
                ImportResult(
                    success = true,
                    message = message,
                    mod = ModInfo(
                        name = finalPath.substringAfterLast('/'),
                        category = category,
                        path = finalPath,
                        enabled = false,
                        installedAt = 0,
                        addedAt = now,
                        source = displayName,
                        note = "",
                        tags = emptyList(),
                        hashes = hashes,
                        hasPreview = RootShell.exists("$finalPath/preview.png"),
                    ),
                )
            } finally {
                cacheDir.deleteRecursively()
            }
        } catch (e: Exception) {
            ImportResult(false, "导入失败: ${e.message}")
        }
    }

    private fun archiveExt(lowerName: String): String =
        if (lowerName.endsWith(".zip")) ".zip" else ".7z"

    private fun sanitizeFileName(name: String): String =
        name.replace(Regex("""[/\\:*?"<>|]"""), "_").trim()

    /** zip 解压（commons-compress ZipFile），带 Zip-Slip 防护 */
    private fun extractZip(archive: File, dest: File) {
        ZipFile(archive).use { zf ->
            val entries = zf.entries
            while (entries.hasMoreElements()) {
                val e = entries.nextElement()
                val out = File(dest, e.name)
                ensureInsideDest(out, dest, e.name)
                if (e.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    zf.getInputStream(e).use { input ->
                        out.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
                    }
                }
            }
        }
    }

    /**
     * 7z 解压。SevenZFile(File) 只能打开未加密包；这里先按无加密打开，
     * 抛 PasswordRequiredException 再用空密码重试一次（兼容“密码为空的加密包”），
     * 真加密包会作为失败返回 —— MOD 包基本不会加密。
     */
    private fun extract7z(archive: File, dest: File) {
        val sz: SevenZFile = try {
            SevenZFile.Builder().setArchive(archive).get()
        } catch (e: PasswordRequiredException) {
            SevenZFile.Builder().setArchive(archive).setPassword("").get()
        }
        sz.use { file ->
            for (e in file.entries) {
                val out = File(dest, e.name)
                ensureInsideDest(out, dest, e.name)
                if (e.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    file.getInputStream(e).use { input ->
                        out.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
                    }
                }
            }
        }
    }

    /** 防 Zip-Slip / 路径穿越：解压目标必须留在 dest 内 */
    private fun ensureInsideDest(out: File, dest: File, entryName: String) {
        val ok = out.canonicalPath == dest.canonicalPath ||
            out.canonicalPath.startsWith(dest.canonicalPath + File.separator)
        if (!ok) throw SecurityException("压缩包内含越界路径: $entryName")
    }

    fun queryDisplayName(resolver: ContentResolver, uri: Uri): String? = try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (_: Exception) {
        null
    }

    // ------------------------------------------------------------------
    // 启用 / 禁用 / 卸载 / 重命名
    // ------------------------------------------------------------------

    /**
     * 切换 MOD 启用状态（按当前状态取反）。
     *
     * SYMLINK 模式：target 下创建指向 source 的符号链接，与 PC 端 IMM 行为一致 ——
     * 省空间、source 改动即时生效；rm -rf 一个 symlink 只删除链接本身，不会穿透。
     *
     * COPY 模式：把 MOD 完整 cp -a 到 target。这是 Winlator 兼容性备选 ——
     * Wine 对 FUSE 上 Android symlink 目录的遍历在部分版本不可靠，此时切 COPY。
     */
    fun toggleMod(mod: ModInfo): ModInfo {
        val cfg = store.config
        val tgt = "${cfg.targetDir}/${AppConfig.MANAGED_TGT}/${mod.category}/${mod.name}"
        if (mod.enabled) {
            // 禁用：SYMLINK 时删链接，COPY 时删副本；source 侧数据不受影响
            RootShell.deleteRecursive(tgt)
        } else {
            RootShell.mkdirs(tgt.substringBeforeLast('/'))
            when (cfg.linkMode) {
                LinkMode.SYMLINK -> {
                    val r = RootShell.createSymlink(tgt, mod.path)
                    if (!r.isSuccess) throw IllegalStateException("创建符号链接失败: ${r.errorText}")
                }
                LinkMode.COPY -> {
                    RootShell.deleteRecursive(tgt) // 清掉旧副本再整体复制
                    val r = RootShell.copyRecursive(mod.path, tgt)
                    if (!r.isSuccess) throw IllegalStateException("复制 MOD 失败: ${r.errorText}")
                }
            }
            // 首次启用记录 installedAt（同 mod.json 的语义）
            val meta = readModMeta(mod.path)
            if (meta.installedAt == 0L) {
                writeModMeta(mod.path, meta.copy(installedAt = System.currentTimeMillis()))
            }
        }
        return mod.copy(enabled = RootShell.exists(tgt))
    }

    /**
     * 卸载：先确保 target 侧已清干净（不再留链接/副本），
     * 再 rm -rf source 侧整个 MOD 目录（UI 层负责确认对话框）。
     */
    fun uninstallMod(mod: ModInfo) {
        val cfg = store.config
        if (mod.enabled) {
            RootShell.deleteRecursive(
                "${cfg.targetDir}/${AppConfig.MANAGED_TGT}/${mod.category}/${mod.name}"
            )
        }
        RootShell.deleteRecursive(mod.path)
        // 分类目录空了顺手清掉，保持仓库结构干净
        val catDir = mod.path.substringBeforeLast('/')
        if (RootShell.listDir(catDir).isEmpty()) {
            RootShell.deleteRecursive(catDir)
        }
    }

    /**
     * 重命名（source 侧目录 mv）。已启用的 MOD 先禁用清掉 target 侧旧链接/副本，
     * 改名后按新路径重新启用，保证 target 侧状态一致。
     */
    fun renameMod(mod: ModInfo, newNameRaw: String): ModInfo? {
        val newName = newNameRaw.trim()
        if (newName.isEmpty() || newName.contains('/') || newName == mod.name) return null
        val newPath = "${mod.path.substringBeforeLast('/')}/$newName"
        if (RootShell.exists(newPath)) return null
        val wasEnabled = mod.enabled
        if (wasEnabled) toggleMod(mod) // 当前 enabled=true → 执行禁用
        val r = RootShell.moveRecursive(mod.path, newPath)
        if (!r.isSuccess) return null
        val renamed = mod.copy(name = newName, path = newPath, enabled = false)
        if (wasEnabled) toggleMod(renamed) // enabled=false → 重新启用
        return renamed.copy(enabled = wasEnabled)
    }

    /** 修改备注（写回 mod.json 的 note 字段） */
    fun updateNote(mod: ModInfo, note: String): ModInfo {
        val meta = readModMeta(mod.path).copy(note = note)
        writeModMeta(mod.path, meta)
        return mod.copy(note = note)
    }

    // ------------------------------------------------------------------
    // 冲突检测
    // ------------------------------------------------------------------

    /**
     * 冲突检测（核心算法，与 PC 端 IMM 的机制对齐）：
     * 1. 全库按 hash 聚合，统计每个 hash 被哪些分类使用；
     * 2. “全库只有一个分类在用”的 hash 直接排除 —— 同一分类下多个 MOD 共享 hash，
     *    多半是同一作者的不同版本/变体，按分类过滤可避免大量误报；
     * 3. 剩余 hash 中，找出 ≥2 个“同时启用”的 MOD（按 path 去重）即构成冲突组。
     */
    fun detectConflicts(allMods: List<ModInfo>): List<ConflictGroup> {
        val hashCategories = HashMap<String, MutableSet<String>>()
        for (m in allMods) {
            for (h in m.hashes) {
                hashCategories.getOrPut(h) { mutableSetOf() }.add(m.category)
            }
        }
        val candidateHashes = hashCategories.filterValues { it.size >= 2 }.keys

        val enabledByHash = HashMap<String, LinkedHashMap<String, ModInfo>>()
        for (m in allMods.filter { it.enabled }) {
            for (h in m.hashes) {
                if (h !in candidateHashes) continue
                enabledByHash.getOrPut(h) { LinkedHashMap() }.putIfAbsent(m.path, m)
            }
        }
        return enabledByHash
            .filter { it.value.size >= 2 }
            .map { ConflictGroup(it.key, it.value.values.toList()) }
            .sortedByDescending { it.mods.size }
    }
}
