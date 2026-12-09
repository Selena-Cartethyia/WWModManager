package com.wwmm.app.hook

import java.io.File
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XC_MethodHook.MethodHookParam
import de.robv.android.xposed.XSharedPreferences
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage

/**
 * WWMM 叠加层 Hook（LSPosed 模块入口，见 assets/xposed_init）。
 *
 * ── 工作原理 ─────────────────────────────────────────────────────────────
 * 这是**通用的 Java 层文件叠加框架**：hook `libcore.io.ForwardingOs.open`，
 * 当目标进程用 Java/JNI 包装的 POSIX open 读取应用私有数据目录中的文件时，
 * 若叠加目录（Manager 侧写入配置的 overlay_dir）中存在同相对路径的文件，
 * 就把 open 的 path 参数替换为叠加文件路径 —— 原文件保持不动，读到的是叠加副本。
 *
 * ── 鸣潮（UE4 引擎）能力边界（诚实声明）──────────────────────────────────
 * 鸣潮是 UE4 引擎游戏，绝大部分美术资产打包在 .pak 中，运行时通过引擎自身的
 * 文件抽象层（IPlatformFile / FPakPlatformFile）访问，通常不走 Java 层
 * `Os.open`。因此：
 * - 对 .pak 内部资源的替换，本 Hook 无效；
 * - 本 Hook 只对"目标应用以 Java 层文件 API（java.io / kotlin.io / JNI 包装的
 *   open）直接访问的文件"生效，例如 Java 侧读取的配置、补丁文件、解包后的
 *   散图等，实际效果完全取决于目标应用的文件访问方式；
 * - 引擎级资源替换（.pak 层）需要原生 Hook（如 Dobby / Substrate_inline_hook）
 *   拦截引擎的文件访问层，超出本模块（纯 Java Xposed API）的能力范围。
 *
 * ── 安全性 ───────────────────────────────────────────────────────────────
 * hook 侧运行在游戏进程里，任何异常都会炸掉游戏：
 * 所有 hook 逻辑全部 try-catch 包裹，出问题只写 XposedBridge.log，绝不向上抛。
 */
class MainHook : IXposedHookLoadPackage {

    companion object {
        private const val TAG = "WWMM"

        /** hook 配置最多每 10 秒重新读一次（XSharedPreferences 读文件有开销） */
        private const val CONFIG_RELOAD_INTERVAL_MS = 10_000L
    }

    /** 缓存的配置值 + 上次刷新时间（handleLoadPackage 只跑一次，状态存实例里） */
    @Volatile private var cachedEnabled: Boolean = false
    @Volatile private var cachedOverlayDir: String = ""
    @Volatile private var lastConfigLoadMs: Long = 0L
    private lateinit var prefs: XSharedPreferences
    private lateinit var targetPkg: String

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        // 只在目标游戏包名中激活，其他进程（包括本模块自己）直接返回
        targetPkg = readTargetPkg(lpparam.packageName) ?: return
        if (lpparam.packageName != targetPkg) return
        try {
            prefs = XSharedPreferences("com.wwmm.app", "wwmm_overlay")
            // 非致命：LSPosed 会代理读取模块的 SharedPreferences；读不到就用默认值
            runCatching { prefs.reload() }
            refreshConfig(force = true)
            // hook 装载成功即打第一次心跳，Manager 侧据此判断模块已激活
            beat()
            installOpenHook(lpparam.classLoader)
            XposedBridge.log("[$TAG] hook installed: pkg=$targetPkg overlay=${cachedOverlayDir.ifBlank { "<未配置>" }}")
        } catch (t: Throwable) {
            // 初始化失败同样不能炸游戏进程
            XposedBridge.log("[$TAG] init failed: ${t.message}")
        }
    }

    /**
     * 读取模块配置中的目标包名（可选 key target_pkg，Manager 当前不写入，
     * 默认鸣潮官方安卓客户端）；读取失败返回 null → 不在任何进程中激活。
     */
    private fun readTargetPkg(currentPkg: String): String? {
        return try {
            val p = XSharedPreferences("com.wwmm.app", "wwmm_overlay")
            runCatching { p.reload() }
            p.getString("target_pkg", "com.kurogame.wutheringwaves")?.takeIf { it.isNotBlank() }
        } catch (_: Throwable) {
            "com.kurogame.wutheringwaves"
        }
    }

    /** 带节流的配置刷新：XSharedPreferences 读文件有 IO 开销，最多每 10 秒一次 */
    private fun refreshConfig(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastConfigLoadMs < CONFIG_RELOAD_INTERVAL_MS) return
        lastConfigLoadMs = now
        runCatching {
            prefs.reload()
            cachedEnabled = prefs.getBoolean("enabled", false)
            cachedOverlayDir = prefs.getString("overlay_dir", "") ?: ""
        }
    }

    /**
     * hook ForwardingOs.open(String, int, int)：
     * 目标进程所有 Java 层的文件打开（libcore Os 委托）都会经过这里。
     * 先尝试精确签名 findAndHookMethod，失败（ROM 差异/签名变化）时
     * 用 hookAllMethods 对 ForwardingOs 的全部 open 重载兜底。
     */
    private fun installOpenHook(classLoader: ClassLoader) {
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                try {
                    // 配置加载自带 10 秒节流；handleLoadPackage 已做首次强制加载
                    refreshConfig()
                    if (!cachedEnabled || cachedOverlayDir.isBlank()) return

                    val path = (param.args.firstOrNull() as? String) ?: return
                    val rel = relativePathInGameData(path) ?: return
                    val overlay = File(cachedOverlayDir, rel)
                    if (overlay.isFile) {
                        param.args[0] = overlay.absolutePath
                        XposedBridge.log("[$TAG] redirect: $path -> ${overlay.absolutePath}")
                        beat()
                    }
                } catch (t: Throwable) {
                    // hook 侧绝不能抛异常炸游戏进程
                    XposedBridge.log("[$TAG] open hook error: ${t.message}")
                }
            }
        }

        try {
            XposedHelpers.findAndHookMethod(
                "libcore.io.ForwardingOs",
                classLoader,
                "open",
                String::class.java,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                hook,
            )
        } catch (t: Throwable) {
            XposedBridge.log("[$TAG] findAndHookMethod(open) failed, fallback to hookAllMethods: ${t.message}")
            try {
                val cls = XposedHelpers.findClass("libcore.io.ForwardingOs", classLoader)
                XposedBridge.hookAllMethods(cls, "open", hook)
            } catch (t2: Throwable) {
                XposedBridge.log("[$TAG] hookAllMethods(open) also failed: ${t2.message}")
            }
        }
    }

    /**
     * 判断 path 是否位于目标游戏的数据目录，是则返回去掉目录前缀后的相对路径。
     * 覆盖 /data/user/0/<pkg>/ 与 /data/data/<pkg>/ 两种前缀（同一目录的两种写法）。
     */
    private fun relativePathInGameData(path: String): String? {
        val prefixes = listOf(
            "/data/user/0/$targetPkg/",
            "/data/data/$targetPkg/",
        )
        for (p in prefixes) {
            if (path.startsWith(p)) {
                val rel = path.removePrefix(p)
                if (rel.isNotBlank()) return rel
            }
        }
        return null
    }

    /**
     * 心跳：往游戏 cacheDir 写 wwmm_hook_active，内容为当前时间戳毫秒。
     * Manager 侧（LsposedStatus.checkHookHeartbeat）5 分钟内读到该文件即认为 Hook 活跃。
     * currentApplication() 在进程早期可能为 null，静默跳过即可。
     */
    private fun beat() {
        try {
            val app = currentApplication() ?: return
            File(app.cacheDir, "wwmm_hook_active")
                .writeText(System.currentTimeMillis().toString())
        } catch (_: Throwable) {
            // 心跳失败不影响 hook 本身
        }
    }

    /** 等价于 Xposed API 的 currentApplication()：api:82 不含该工具类，用 ActivityThread 反射替代 */
    private fun currentApplication(): android.content.Context? = try {
        Class.forName("android.app.ActivityThread")
            .getDeclaredMethod("currentApplication")
            .invoke(null) as? android.content.Context
    } catch (t: Throwable) { null }
}
