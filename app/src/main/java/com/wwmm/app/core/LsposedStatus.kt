package com.wwmm.app.core

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.wwmm.app.data.AppConfig
import java.io.File

/**
 * 模块工作状态查询：
 * - checkLsposedEnabled：把 LSPosed 的 /data/adb/lspd/config/modules.db 复制到
 *   应用 cacheDir（root cp），用 SQLiteDatabase 只读打开，防御式解析 ——
 *   LSPosed 各版本的表结构不完全一致（modules 表的包名列与 enabled 列），
 *   按"先找列名再取值"的方式解析，任何 sqlite 异常都视为"状态未知"；
 * - checkHookHeartbeat：读取目标游戏 cacheDir 的 wwmm_hook_active 心跳文件
 *   （hook/MainHook 安装与每次重定向时写入），5 分钟内视为 Hook 活跃。
 *
 * 注意：本机无法验证真实 DB schema，所有解析都做了防御式处理。
 */
object LsposedStatus {

    private const val LSPD_DB = "/data/adb/lspd/config/modules.db"
    private const val HEARTBEAT_FRESH_MS = 5 * 60 * 1000L

    /**
     * 模块状态。Boolean 均为可空：null = 无法确定（DB 打不开 / 表结构不认识）。
     */
    data class ModuleStatus(
        /** LSPosed 是否已安装（modules.db 存在且可复制打开） */
        val lsposedInstalled: Boolean?,
        /** 本模块是否在 LSPosed 中启用（尽力解析；解析不了时为 null） */
        val moduleEnabled: Boolean?,
        /** LSPosed 作用域中是否包含鸣潮（scope 表能解析时才有效） */
        val scopedToGame: Boolean?,
        /** Hook 心跳是否活跃（5 分钟内） */
        val hookAlive: Boolean,
        /** 最近一次心跳的时间戳毫秒（0 = 从未收到） */
        val lastActiveMs: Long,
    ) {
        companion object {
            fun unknown(): ModuleStatus = ModuleStatus(null, null, null, false, 0L)
        }
    }

    /** 一次性查询全部状态（IO 线程调用） */
    fun query(context: Context): ModuleStatus {
        val heartbeat = checkHookHeartbeat()
        val lsposed = checkLsposedEnabled(context)
        return ModuleStatus(
            lsposedInstalled = lsposed.first,
            moduleEnabled = lsposed.second,
            scopedToGame = lsposed.third,
            hookAlive = heartbeat.first,
            lastActiveMs = heartbeat.second,
        )
    }

    /**
     * 检查 hook 心跳：root cat 游戏 cacheDir 的 wwmm_hook_active，
     * 内容为时间戳毫秒；5 分钟内视为活跃。
     */
    fun checkHookHeartbeat(): Pair<Boolean, Long> {
        val path = "/data/user/0/${AppConfig.GAME_PACKAGE}/cache/${AppConfig.HOOK_HEARTBEAT_FILE}"
        val ts = RootShell.readFileLines(path).firstOrNull()?.trim()?.toLongOrNull() ?: 0L
        val alive = ts > 0 && System.currentTimeMillis() - ts < HEARTBEAT_FRESH_MS
        return alive to ts
    }

    /**
     * LSPosed 安装与模块启用状态。
     * 返回三元组 (lsposedInstalled, moduleEnabled, scopedToGame)，未知项为 null。
     *
     * 解析策略（防御式，因各版本 schema 可能不同）：
     * 1. modules 表：包名列按候选名匹配（module_pkg_name / pkg_name / package_name /
     *    pkgname / name），enabled 列存在则用，不存在时"出现即视为启用"；
     * 2. scope 表：app_pkg_name 列里找鸣潮包名（找不到表也不影响其他结果）。
     */
    fun checkLsposedEnabled(context: Context): Triple<Boolean?, Boolean?, Boolean?> {
        val tmpDb = File(context.cacheDir, "lspd_modules_copy.db")
        return try {
            // 先确认 DB 存在，再复制到应用可读的 cache 目录
            if (!RootShell.exists(LSPD_DB)) return Triple(false, null, null)
            val cp = RootShell.run(
                "cp -f ${RootShell.quote(LSPD_DB)} ${RootShell.quote(tmpDb.absolutePath)}"
            )
            if (!cp.isSuccess || !tmpDb.exists()) return Triple(null, null, null)

            val db = SQLiteDatabase.openDatabase(
                tmpDb.absolutePath, null, SQLiteDatabase.OPEN_READONLY
            )
            db.use { d ->
                val moduleEnabled = queryModuleRow(d, context.packageName)
                val scoped = queryScope(d)
                AppLog.i(
                    "Lsposed",
                    "状态查询完成: moduleEnabled=${moduleEnabled ?: "未知"} scoped=$scoped",
                )
                Triple(true, moduleEnabled, scoped)
            }
        } catch (t: Throwable) {
            AppLog.e("Lsposed", "状态查询异常: ${t.message}")
            Triple(null, null, null)
        } finally {
            tmpDb.delete()
        }
    }

    /**
     * 在 modules 表里找本包名所在行，返回模块启用状态（未知返回 null）。
     */
    private fun queryModuleRow(db: SQLiteDatabase, selfPkg: String): Boolean? {
        return try {
            db.rawQuery("SELECT * FROM modules", null).use { c ->
                // 包名列：按候选名匹配，找不到就放弃解析
                val pkgCol = listOf(
                    "module_pkg_name", "pkg_name", "package_name", "pkgname", "name"
                ).firstOrNull { c.getColumnIndex(it) >= 0 }?.let { c.getColumnIndex(it) }
                    ?: return null
                val enabledCol = c.getColumnIndex("enabled")
                while (c.moveToNext()) {
                    if (c.getString(pkgCol) == selfPkg) {
                        // enabled 列存在且 >=0 才用它；老版本无此列时"出现即视为启用"
                        return if (enabledCol >= 0) c.getInt(enabledCol) != 0 else true
                    }
                }
                // 表能解析但没找到本包 → 模块未被 LSPosed 收录
                false
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * 在 scope 表里找鸣潮包名（作用域勾选）。表不存在/列不认识都返回 null。
     */
    private fun queryScope(db: SQLiteDatabase): Boolean? {
        return try {
            db.rawQuery("SELECT app_pkg_name FROM scope", null).use { c ->
                while (c.moveToNext()) {
                    if (c.getString(0) == AppConfig.GAME_PACKAGE) return true
                }
                false
            }
        } catch (_: Throwable) {
            null
        }
    }
}
