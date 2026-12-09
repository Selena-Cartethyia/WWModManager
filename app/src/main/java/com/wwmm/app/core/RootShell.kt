package com.wwmm.app.core

import com.topjohnwu.superuser.Shell
import java.io.File

/**
 * 命令执行结果。out/err 分开保存，便于上层区分报错来源。
 */
data class CommandResult(val code: Int, val out: List<String>, val err: List<String>) {
    val isSuccess: Boolean get() = code == 0
    val errorText: String
        get() = err.joinToString("\n").ifBlank { "exit=$code" }
}

/**
 * 目录一级条目信息，供扫描 MOD 仓库使用。
 */
data class FileInfo(
    val name: String,
    val isDir: Boolean,
    val size: Long,
    val lastModified: Long,
)

/**
 * Root 操作层（单例）：所有文件操作通过 libsu 的 root shell 执行。
 *
 * 为什么全部走 root shell：
 * - MOD 目录可能在 /storage/emulated/0 任意深处（例如 Winlator 容器的 drive_c），
 *   Android 11+ 的分区存储下普通 App 无法直接读写这些路径；
 * - 有了 root 就完全不需要存储权限，也不受 SAF 的功能限制。
 *
 * 为什么默认用 symlink（与 PC 端 IMM 一致）：
 * - 启用一个 MOD 只是在 target 下创建指向 source 的符号链接，不占额外空间；
 * - source 中的文件改动实时反映到游戏加载目录，改材质不用重新启用；
 * - 禁用只删除链接本身（rm -f / rm -rf 对 symlink 不穿透），绝不会误删 source 数据。
 *
 * Windows / Winlator 兼容性说明：
 * - 3DMigoto 在 Windows 下遍历 Mods 目录时，junction/symlink 目录通常可以正常递归加载；
 * - 但 Winlator 的 Wine 把 Android 文件系统挂在 FUSE 上，个别版本对 symlink 目录的
 *   getdents/属性读取行为不稳定，可能出现扫不到内容或加载失败；
 * - 因此必须提供 COPY 模式备选：启用 = cp -a 复制到 target，禁用 = 删除副本。
 *   两种模式在设置页可随时切换（切换后需对已启用的 MOD 重新开关一次才生效）。
 */
object RootShell {

    /** 在 Application.onCreate 里调用一次，初始化 libsu 的默认 shell */
    fun init() {
        Shell.enableVerboseLogging = false
        Shell.setDefaultBuilder(
            Shell.Builder.create()
                .setTimeout(20)
        )
    }

    fun run(cmd: String): CommandResult {
        val r = Shell.cmd(cmd).exec()
        // 只在命令产生 stderr 输出（即 errorText 来自真实错误）时记日志，
        // 成功且无输出的命令不记，避免刷屏
        val errText = r.err.joinToString("\n")
        if (errText.isNotBlank()) {
            AppLog.e("RootShell", "命令失败 (exit=${r.code}): $cmd\n$errText")
        }
        return CommandResult(r.code, r.out, r.err)
    }

    /**
     * 单引号转义：防止路径里的空格、括号（如 IMM 标记目录名）破坏 shell 语句。
     * 这是所有拼接命令前必须经过的一步。
     */
    fun quote(path: String): String = "'" + path.replace("'", "'\\''") + "'"

    /**
     * 检测 root 可用性：执行 `id -u`，uid 为 0 才算成功。
     * libsu 在 su 不可用时会静默降级到 sh，所以不能只看命令是否成功，还要看 uid。
     * 返回 (是否可用, 附加信息)。
     */
    fun checkRoot(): Pair<Boolean, String?> {
        return try {
            val r = run("id -u")
            if (r.isSuccess && r.out.firstOrNull()?.trim() == "0") {
                val who = run("id").out.firstOrNull()
                true to (who ?: "uid=0 (root)")
            } else {
                false to r.errorText.ifBlank { "未获得 root 授权（id -u 结果：${r.out.firstOrNull()}）" }
            }
        } catch (t: Throwable) {
            false to (t.message ?: "无法连接 root shell")
        }
    }

    fun exists(path: String): Boolean {
        val r = run("if [ -e ${quote(path)} ]; then echo Y; else echo N; fi")
        return r.out.firstOrNull()?.trim() == "Y"
    }

    fun mkdirs(path: String): CommandResult = run("mkdir -p ${quote(path)}")

    /**
     * 创建符号链接 link -> target。
     * 若 link 已存在先移除（只删链接本身，不会动到 target 指向的内容）。
     */
    fun createSymlink(link: String, target: String): CommandResult {
        mkdirs(link.substringBeforeLast('/'))
        removeSymlink(link)
        return run("ln -s ${quote(target)} ${quote(link)}")
    }

    /** 删除符号链接。rm -f 对 symlink 只删链接本身，是禁用 MOD 的安全操作 */
    fun removeSymlink(link: String): CommandResult = run("rm -f ${quote(link)}")

    fun deleteRecursive(path: String): CommandResult = run("rm -rf ${quote(path)}")

    /** cp -a：保留权限与时间戳，MOD 目录里有 .ini 等配置时很重要 */
    fun copyRecursive(src: String, dst: String): CommandResult =
        run("cp -a ${quote(src)} ${quote(dst)}")

    fun moveRecursive(src: String, dst: String): CommandResult =
        run("mv ${quote(src)} ${quote(dst)}")

    /**
     * 读取文本文件。MOD 目录应用进程可能读不到，统一走 root 的 cat。
     * 失败时返回空列表，由上层决定如何兜底。
     */
    fun readFileLines(path: String): List<String> {
        val r = run("cat ${quote(path)}")
        return if (r.isSuccess) r.out else emptyList()
    }

    /**
     * 写文本文件：App 进程对任意目录没有写权限，先写到应用 cache，
     * 再由 root cp 过去。用于生成 mod.json。
     */
    fun writeFileText(path: String, content: String): CommandResult {
        val tmp = File.createTempFile("wwmm_", ".tmp")
        try {
            tmp.writeText(content)
            return run("cp -a ${quote(tmp.absolutePath)} ${quote(path)}")
        } finally {
            tmp.delete()
        }
    }

    /**
     * 列出一级目录内容。
     * 不用 `ls -l`（本地化日期难解析），改用 find + stat -c，
     * 输出为制表符分隔的 路径/类型/大小/mtime，稳定且无 i18n 问题。
     */
    fun listDir(path: String): List<FileInfo> {
        val r = run(
            "find ${quote(path)} -maxdepth 1 -mindepth 1 " +
                "-exec stat -c '%n\t%F\t%s\t%Y' {} \\;"
        )
        if (!r.isSuccess) return emptyList()
        val prefix = path.trimEnd('/') + "/"
        val result = mutableListOf<FileInfo>()
        for (line in r.out) {
            val parts = line.split('\t', limit = 5)
            if (parts.size < 4) continue
            val name = parts[0].removePrefix(prefix).substringAfterLast('/')
            result.add(
                FileInfo(
                    name = name,
                    isDir = parts[1].startsWith("directory"),
                    size = parts[2].toLongOrNull() ?: 0L,
                    lastModified = parts[3].toLongOrNull() ?: 0L,
                )
            )
        }
        return result
    }

    /** 递归列出目录下所有匹配文件名通配符的普通文件的完整路径 */
    fun findFiles(path: String, nameGlob: String): List<String> {
        val r = run("find ${quote(path)} -type f -name ${quote(nameGlob)}")
        return if (r.isSuccess) r.out.filter { it.isNotBlank() } else emptyList()
    }
}
