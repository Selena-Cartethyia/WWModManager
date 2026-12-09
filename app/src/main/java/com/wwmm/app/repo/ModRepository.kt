package com.wwmm.app.repo

import android.content.ComponentName
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.OpenableColumns
import com.github.junrar.Archive
import com.github.junrar.RarFormat
import com.github.junrar.exception.RarException
import com.github.junrar.exception.UnsupportedRarVersionException
import com.wwmm.app.core.AppLog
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

    fun saveConfig(next: AppConfig) {
        store.save(next)
        syncHookPrefs()
    }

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
        AppLog.i("Setup", "首次接管完成，迁移了 $moved 个已有目录")
        syncHookPrefs()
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
                    coverPath = resolveCoverPath(modPath),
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
     * 解析 MOD 封面路径，优先级：自定义 cover.png > 自带 preview.png > null。
     */
    fun resolveCoverPath(modPath: String): String? = when {
        RootShell.exists("$modPath/cover.png") -> "$modPath/cover.png"
        RootShell.exists("$modPath/preview.png") -> "$modPath/preview.png"
        else -> null
    }

    /**
     * 设置自定义封面：把 SAF 选中的图片拷贝为 MOD 目录下的 cover.png（覆盖旧自定义封面）。
     * 流程：contentResolver 读流 → 应用 cache 临时文件 → root cp 到 MOD 目录。
     */
    fun setCustomCover(mod: ModInfo, uri: Uri): Boolean {
        return try {
            val tmp = File(context.cacheDir, "cover_${System.currentTimeMillis()}.png")
            val copied = context.contentResolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
                true
            } ?: false
            if (!copied) {
                tmp.delete()
                AppLog.e("Cover", "设置封面失败: 无法读取所选图片")
                return false
            }
            val r = RootShell.run(
                "cp -f ${RootShell.quote(tmp.absolutePath)} ${RootShell.quote("${mod.path}/cover.png")}"
            )
            tmp.delete()
            if (r.isSuccess) {
                AppLog.i("Cover", "已设置自定义封面: ${mod.path}/cover.png")
            } else {
                AppLog.e("Cover", "设置封面失败: cp exit=${r.code} ${r.errorText}")
            }
            r.isSuccess
        } catch (t: Throwable) {
            AppLog.e("Cover", "设置封面异常: ${t.message}")
            false
        }
    }

    /** 恢复默认封面：删除自定义 cover.png（作者自带的 preview.png 保留不动） */
    fun removeCustomCover(mod: ModInfo): Boolean {
        val r = RootShell.run("rm -f ${RootShell.quote("${mod.path}/cover.png")}")
        if (r.isSuccess) {
            AppLog.i("Cover", "已恢复默认封面: ${mod.name}")
        } else {
            AppLog.e("Cover", "恢复默认封面失败: rm exit=${r.code} ${r.errorText}")
        }
        return r.isSuccess
    }

    /**
     * 读取桌面图标当前可见性：查 LauncherAlias 组件的启用状态。
     * 组件状态查询走本应用自己的 PackageManager，不需要 root。
     */
    fun isLauncherIconVisible(): Boolean =
        appContext.packageManager.getComponentEnabledSetting(
            ComponentName("com.wwmm.app", "com.wwmm.app.LauncherAlias")
        ) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED

    // ------------------------------------------------------------------
    // 桌面图标显隐（pm enable/disable LauncherAlias）
    // ------------------------------------------------------------------

    /**
     * 显示 / 隐藏桌面图标：对 activity-alias 执行 pm enable|disable。
     * pm 修改组件状态需要特权身份，本应用自带 root，因此直接经 RootShell 执行。
     * 失败（无 root 等）由调用方回弹开关并提示。
     */
    fun setLauncherIconVisible(visible: Boolean): Boolean {
        val cmd = "pm ${if (visible) "enable" else "disable"} com.wwmm.app/com.wwmm.app.LauncherAlias"
        val r = RootShell.run(cmd)
        AppLog.i(
            "Launcher",
            "$cmd -> exit=${r.code}${if (r.errorText.isNotBlank()) " ${r.errorText}" else ""}",
        )
        return r.isSuccess
    }

    // ------------------------------------------------------------------
    // LSPosed hook 配置同步
    // ------------------------------------------------------------------

    /**
     * 把叠加层配置写入 SharedPreferences "wwmm_overlay"，供 hook/MainHook
     * 经 XSharedPreferences（LSPosed 会自动代理本模块的 prefs 文件）读取。
     * 仅两个 key：overlay_dir（= targetDir 下 "DO NOT MODIFY (Managed by WWMM)" 目录）
     * 与 enabled（hook 总开关，随模块配置存在即视为启用）。
     *
     * 优先尝试 MODE_WORLD_READABLE；Android 7.0 起该模式抛 SecurityException，
     * 降级为普通私有模式 —— LSPosed 服务会代理读取，两种模式都能被 hook 读到。
     */
    fun syncHookPrefs() {
        val cfg = store.config
        if (cfg.targetDir.isBlank()) return
        try {
            val prefs = try {
                @Suppress("DEPRECATION")
                context.getSharedPreferences(AppConfig.HOOK_PREFS_NAME, Context.MODE_WORLD_READABLE)
            } catch (_: Throwable) {
                // Android 7+ MODE_WORLD_READABLE 不可用；LSPosed 会代理读取私有 prefs
                context.getSharedPreferences(AppConfig.HOOK_PREFS_NAME, Context.MODE_PRIVATE)
            }
            prefs.edit()
                .putString(AppConfig.HOOK_KEY_OVERLAY_DIR, AppConfig.overlayDirPath(cfg.targetDir))
                .putBoolean(AppConfig.HOOK_KEY_ENABLED, true)
                .apply()
            AppLog.i(
                "Hook",
                "hook 配置已同步: overlay_dir=${AppConfig.overlayDirPath(cfg.targetDir)} enabled=true",
            )
        } catch (t: Throwable) {
            AppLog.e("Hook", "hook 配置同步失败: ${t.message}")
        }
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
     * 导入 MOD（SAF 选中的 .zip / .7z / .rar）：
     * 1. 流式拷贝到应用 cache（SAF 只能给流）；
     * 2. 解压到临时目录（zip 用 commons-compress ZipFile，7z 用 SevenZFile，
     *    rar 用 junrar Archive（8.x，RAR4/RAR5 均支持）；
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
            AppLog.i("Import", "开始导入: $displayName (category=$category)")

            val cacheDir = File(context.cacheDir, "import_${System.currentTimeMillis()}")
            cacheDir.mkdirs()
            try {
                val archive = File(cacheDir, "archive${archiveExt(lower)}")
                resolver.openInputStream(uri)?.use { input ->
                    archive.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
                } ?: run {
                    AppLog.e("Import", "导入失败: 无法读取所选文件（SAF 输入流为空）")
                    return ImportResult(false, "无法读取所选文件（SAF 输入流为空）")
                }

                val extractDir = File(cacheDir, "extract")
                extractDir.mkdirs()
                when {
                    lower.endsWith(".zip") -> extractZip(archive, extractDir)
                    lower.endsWith(".7z") -> extract7z(archive, extractDir)
                    lower.endsWith(".rar") -> extractRar(archive, extractDir)
                    else -> {
                        AppLog.e("Import", "导入失败: 不支持的归档格式 $displayName")
                        return ImportResult(false, "仅支持 .zip / .7z / .rar 归档")
                    }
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
                    AppLog.e("Import", "导入失败: 移动 MOD 失败: ${mv.errorText}")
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
                AppLog.i("Import", message)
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
                        coverPath = resolveCoverPath(finalPath),
                    ),
                )
            } finally {
                cacheDir.deleteRecursively()
            }
        } catch (e: Exception) {
            AppLog.e("Import", "导入失败: ${e.message}")
            ImportResult(false, "导入失败: ${e.message}")
        }
    }

    private fun archiveExt(lowerName: String): String = when {
        lowerName.endsWith(".zip") -> ".zip"
        lowerName.endsWith(".rar") -> ".rar"
        else -> ".7z"
    }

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
            SevenZFile(archive)
        } catch (e: PasswordRequiredException) {
            SevenZFile(archive, "".toByteArray())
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

    /**
     * RAR 解压（junrar 8.1.2，纯 Java，RAR4 / RAR5 均原生支持）。
     * - 复用 ensureInsideDest 做 Zip-Slip 防护；
     * - Archive 实现了 Iterable<FileHeader>，直接 for 遍历文件头；
     * - 加密包（导入流程没有密码输入 UI，含 RAR5 加密）不受支持，
     *   转换成用户可读的提示后抛出，由 importMod 的 catch 统一变成 "导入失败: <提示>"。
     */
    private fun extractRar(archive: File, dest: File) {
        val rar: Archive = try {
            Archive(archive)
        } catch (e: RarException) {
            throw mapRarError(e)
        }
        rar.use { a ->
            // RAR5 是 junrar 8.x 新增的原生解压路径，留一条 i 日志便于确认支持范围与排查
            val format = runCatching { a.format }.getOrNull()
            if (format == RarFormat.RAR50) {
                AppLog.i("Import", "检测到 RAR5 压缩包，使用 junrar 8.x 原生 RAR5 解压")
            }
            // 加密包提前拦截（RAR4/RAR5 均适用），避免解出损坏文件
            val passwordProtected = runCatching { a.isPasswordProtected }.getOrDefault(false)
            if (passwordProtected) {
                throw IllegalStateException("加密 RAR 不支持：导入不支持输入密码，请解密后再导入")
            }
            for (h in a) {
                val name = h.fileName ?: continue
                // 加密条目兜底检查（单条目加密而整包未标密码的场景）
                if (h.isEncrypted) {
                    throw IllegalStateException("加密 RAR 不支持：导入不支持输入密码，请解密后再导入")
                }
                val out = File(dest, name)
                ensureInsideDest(out, dest, name)
                if (h.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { output -> a.extractFile(h, output) }
                }
            }
        }
    }

    /** 把 junrar 的异常翻译成面向用户的提示（版本不支持 / 加密 / 其他） */
    private fun mapRarError(e: RarException): IllegalStateException {
        val msg = e.message ?: ""
        return when {
            // junrar 8.x 对过新 / 无法识别的 RAR 版本抛 UnsupportedRarVersionException
            // （RAR5 已原生支持，此分支只在真正不认识的版本上触发）
            e is UnsupportedRarVersionException ->
                IllegalStateException("该压缩包的 RAR 版本不受支持，请改用 zip/7z 或常见 RAR4/RAR5 包")

            msg.contains("encrypt", ignoreCase = true) ||
                msg.contains("password", ignoreCase = true) ||
                msg.contains("decrypt", ignoreCase = true) ||
                msg.contains("cipher", ignoreCase = true) ->
                IllegalStateException("加密 RAR 不支持：导入不支持输入密码，请解密后再导入")

            else -> IllegalStateException("RAR 解压失败: ${msg.ifBlank { e.javaClass.simpleName }}")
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
        AppLog.i(
            "Mod",
            "toggle: ${mod.path} mode=${cfg.linkMode} -> ${if (mod.enabled) "禁用" else "启用"}",
        )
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
        syncHookPrefs()
        return mod.copy(enabled = RootShell.exists(tgt))
    }

    /**
     * 卸载：先确保 target 侧已清干净（不再留链接/副本），
     * 再 rm -rf source 侧整个 MOD 目录（UI 层负责确认对话框）。
     */
    fun uninstallMod(mod: ModInfo) {
        val cfg = store.config
        AppLog.i("Mod", "uninstall: ${mod.path}")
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
        syncHookPrefs()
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
        AppLog.i("Mod", "rename: ${mod.path} -> $newName")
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
        val conflicts = enabledByHash
            .filter { it.value.size >= 2 }
            .map { ConflictGroup(it.key, it.value.values.toList()) }
            .sortedByDescending { it.mods.size }
        AppLog.i("Conflict", "冲突检测完成: ${conflicts.size} 组")
        return conflicts
    }
}
