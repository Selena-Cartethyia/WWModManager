# WWModManager（鸣潮 MOD 管理器）

Android 端的 3DMigoto MOD 管理器，机制设计借鉴 PC 端 Integrated Mod Manager（IMM），
面向「在 Winlator 里运行鸣潮 PC 客户端」的场景，通过 Root shell 管理 Mods 目录。

## 功能

- **首次接管**：在 source 下创建 `managedSRC`（MOD 仓库）与
  `DISABLED - ALL MODS ARE STORED HERE (Managed by WWMM)` 标记目录；
  在 target 下创建 `managedTGT`（实际加载目录）与
  `DO NOT MODIFY (Managed by WWMM)` 标记目录；已有 MOD 自动迁移到「未分类」
- **启用 / 禁用**：SYMLINK 模式（`ln -s` 指向 source，同 IMM）或 COPY 模式（`cp -a` 复制到 target），设置中可随时切换
- **导入**：SAF 选择 `.zip` / `.7z`（commons-compress 解压）或 `.rar`（junrar 8.x，支持 RAR4/RAR5；加密 RAR 不支持），自动「扁平化套娃目录」，自动写入 `mod.json` 元数据
- **冲突检测**：递归解析 `.ini` 的 `hash=`（3DMigoto 纹理哈希），同时启用且跨分类共享 hash 的 MOD 归为冲突组，可一键「只保留一个」
- **分类管理**：折叠分组、搜索、重命名、备注、卸载；MOD 封面支持自定义（cover.png 优先于作者自带 preview.png），点缩略图查看大图
- **兼容迁移**：检测旧版 IMM 的标记目录名并自动改名；配置支持 JSON 导出 / 导入
- **LSPosed 模块**（v2.0 起）：叠加层文件重定向 Hook，主页实时显示模块工作状态
- **桌面图标隐藏**：设置中一键隐藏，拨号盘暗码 `*#*#9966#*#*` 唤回

## 构建

1. 用 Android Studio（Ladybug 或更新版本，内置 JDK 17）打开项目根目录，等待 Gradle Sync 完成即可编译；
2. 或命令行：先 `gradle wrapper`（本仓库未提交 wrapper 二进制），再 `./gradlew :app:assembleDebug`；
3. 产物：`app/build/outputs/apk/debug/app-debug.apk`。

技术栈：AGP 8.5 / Kotlin 2.0 / Jetpack Compose (Material 3) / libsu 6.0.0 / kotlinx-serialization / commons-compress 1.26.2 / junrar 8.1.2 / Xposed API 82（compileOnly，LSPosed 运行时提供）/ Coil。minSdk 26，targetSdk 34。

## 使用前提

- Android 10+，设备已 Root（Magisk / KernelSU / APatch 等）；
- 已在 Winlator 中安装鸣潮 PC 客户端与 XXMI（3DMigoto loader）。

## 如何找到 Mods 目录（targetDir）

1. 先弄清 Winlator 容器 C 盘在 Android 侧的真实路径：
   一般在 `/storage/emulated/0/Android/data/<winlator包名>/...` 下的某个 `drive_c`
   或 `.wine/drive_c`，不同版本与容器名不同，请用文件管理器实际确认；
2. 在 C 盘中找到 XXMI importer 的安装目录，用文本编辑器打开其中的 **`d3dx.ini`**；
3. 搜索 **`include_recursive`** 行 —— 3DMigoto 会递归加载该行指向的目录，
   这个目录（或它的上级 `Mods` 目录）就是 **targetDir**；
4. **sourceDir** 建议选一个独立目录（例如 `/storage/emulated/0/WWMM`），
   本应用会在其中创建 `managedSRC` 存放全部 MOD；
5. 把两个路径填入应用的「初始设置」页，点「检测 Root」确认授权，再执行「首次接管」。

> 说明：所有文件操作通过 root shell 完成，不受 Android 存储权限限制；
> SAF 目录选择只是辅助（SAF 本身拿不到绝对路径，转换失败时手输路径最可靠）。

## LSPosed 模块使用（v2.0 起）

WWModManager 同时是一个 LSPosed（Xposed API）模块，提供 Java 层的文件叠加加载能力。

### 启用步骤

1. 设备安装 LSPosed（Zygisk 版或 Riru 版），在 Magisk 中启用并重启；
2. 安装 WWModManager 2.0+，打开 LSPosed 管理器 → 模块 → 启用 WWModManager；
3. 在模块作用域中勾选 **鸣潮**（`com.kurogame.wutheringwaves`，Manifest 已预填）；
4. 重启鸣潮进程（建议重启手机）；
5. 回到 WWModManager 主页，顶部"模块工作状态"卡应显示：LSPosed 已安装、
   模块已启用、作用域已含鸣潮、Hook 心跳活跃（心跳为 Hook 写入游戏 cache 的
   时间戳，5 分钟内视为活跃）。

### 作用机制

- Hook 点：`libcore.io.ForwardingOs.open(String, int, int)`，即目标进程所有
  Java 层的文件打开操作都会经过它；
- 配置：Manager 在保存配置/开关 MOD 时把 `overlay_dir` 与 `enabled` 写入模块
  私有 SharedPreferences `wwmm_overlay`，hook 侧经 `XSharedPreferences`
  读取（LSPosed 会自动代理本模块的 prefs 文件，MODE_WORLD_READABLE 在
  Android 7+ 失效不影响使用）；
- 叠加层根目录：`targetDir` 下的 **`DO NOT MODIFY (Managed by WWMM)`** 目录
  （首次接管时已创建）。在其中按**游戏数据目录的相对结构**放置文件即可，
  例如游戏内文件 `/data/user/0/com.kurogame.wutheringwaves/files/config.txt`
  的叠加版本应放在
  `<targetDir>/DO NOT MODIFY (Managed by WWMM)/files/config.txt`。
  Hook 只在叠加目录中存在**同相对路径**文件时把读取重定向到叠加版本，
  原文件不做任何修改；
- 心跳：Hook 安装成功与每次重定向都会刷新游戏 `cacheDir/wwmm_hook_active`
  时间戳，主页状态卡据此展示 Hook 是否活跃。

### 能力边界（重要，诚实声明）

鸣潮为 **UE4 引擎**游戏，绝大多数美术与关卡资产打包在 `.pak` 归档内，运行时
由引擎自身的文件抽象层（IPlatformFile / FPakPlatformFile）读取，**不经过
Java 层的 `Os.open`**。因此：

- 本 Hook 对 **.pak 内部资源的替换无效**；
- 只对目标应用通过 Java 层文件 API（java.io / kotlin.io / JNI 包装的 open）
  直接访问的文件生效（配置、补丁、解包散图等），实际效果完全取决于目标
  应用的文件访问方式；
- 引擎级资源替换（.pak 层）需要原生 Hook（Dobby / Substrate 等拦截引擎
  文件访问层），超出本模块（纯 Java Xposed API）的能力范围。

### 桌面图标隐藏与唤回

- 设置 → 桌面图标 → 关闭"显示桌面图标"（需 Root，经 `pm disable`
  LauncherAlias 实现；失败会提示并自动回弹）；
- 隐藏后唤回方式：
  1. 系统拨号盘输入 `*#*#9966#*#*`（拨号盘暗码广播唤起）；
  2. 从 LSPosed 管理器打开本模块的设置页；
- 隐藏不会删除应用与数据，打开开关或上述任意方式即可恢复。

## 免责声明

本应用仅做 MOD 文件的目录管理与符号链接/复制，不修改游戏本体、不注入任何进程或代码。
MOD 属于本地客户端美化，官方态度与封禁风险请自行评估与承担。
