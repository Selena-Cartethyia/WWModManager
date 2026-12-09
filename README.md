# WWModManager（鸣潮 MOD 管理器）

Android 端的 3DMigoto MOD 管理器，机制设计借鉴 PC 端 Integrated Mod Manager（IMM），
面向「在 Winlator 里运行鸣潮 PC 客户端」的场景，通过 Root shell 管理 Mods 目录。

## 功能

- **首次接管**：在 source 下创建 `managedSRC`（MOD 仓库）与
  `DISABLED - ALL MODS ARE STORED HERE (Managed by WWMM)` 标记目录；
  在 target 下创建 `managedTGT`（实际加载目录）与
  `DO NOT MODIFY (Managed by WWMM)` 标记目录；已有 MOD 自动迁移到「未分类」
- **启用 / 禁用**：SYMLINK 模式（`ln -s` 指向 source，同 IMM）或 COPY 模式（`cp -a` 复制到 target），设置中可随时切换
- **导入**：SAF 选择 `.zip` / `.7z`（commons-compress 解压），自动「扁平化套娃目录」，自动写入 `mod.json` 元数据
- **冲突检测**：递归解析 `.ini` 的 `hash=`（3DMigoto 纹理哈希），同时启用且跨分类共享 hash 的 MOD 归为冲突组，可一键「只保留一个」
- **分类管理**：折叠分组、搜索、重命名、备注、卸载；展示 MOD 内 `preview.png` 预览图（Coil）
- **兼容迁移**：检测旧版 IMM 的标记目录名并自动改名；配置支持 JSON 导出 / 导入

## 构建

1. 用 Android Studio（Ladybug 或更新版本，内置 JDK 17）打开项目根目录，等待 Gradle Sync 完成即可编译；
2. 或命令行：先 `gradle wrapper`（本仓库未提交 wrapper 二进制），再 `./gradlew :app:assembleDebug`；
3. 产物：`app/build/outputs/apk/debug/app-debug.apk`。

技术栈：AGP 8.5 / Kotlin 2.0 / Jetpack Compose (Material 3) / libsu 6.0.0 / kotlinx-serialization / commons-compress 1.26.2 / Coil。minSdk 26，targetSdk 34。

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

## 免责声明

本应用仅做 MOD 文件的目录管理与符号链接/复制，不修改游戏本体、不注入任何进程或代码。
MOD 属于本地客户端美化，官方态度与封禁风险请自行评估与承担。
