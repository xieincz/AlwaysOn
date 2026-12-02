# AlwaysOn（屏幕常亮）

> 超轻量、低内存的 Android 屏幕常亮工具 — 单 APK 支持**免 Root / Root（KernelSU、Magisk）/ LSPosed（0-RAM 系统级常亮）**自由组合。  
> *Ultra-lightweight Android keep-screen-on utility supporting Non-Root, Root, and LSPosed (API 102) 0-RAM mode in a single ~177 KB APK.*

---

## 核心特性

- **极致轻量与低内存**
  - 纯原生 Android Framework UI（零 Jetpack Compose / AppCompat / Material / Room / Coroutines 依赖）
  - Release APK 仅 **~177 KB**（开启 R8 压缩与资源裁剪）
  - 后台前台服务模式约 **1.0 MB Java Heap / 4.2 MB Private Dirty / 22.8 MB Total PSS**；开启纯 LSPosed 模式后可达 **0 KB 后台常驻内存**
- **四通道状态实时同步**
  - **下拉快捷磁贴（Quick Settings Tile）**：支持 Android 13+ 一键添加磁贴，长按磁贴可进入应用设置
  - **桌面小组件（Widgets）**：提供 **1×1 极简开关** 与 **2×1 状态卡片**，支持应用内一键固定到桌面
  - **长按桌面图标快捷方式（App Shortcuts）**：内置 `切换常亮`、`开启常亮`、`关闭常亮` 三个静态快捷方式
  - **应用内主开关**：大号电源按钮、实时内存/模式状态显示、一键配置快捷入口
- **灵活的日常行为与防误耗电**
  - **手动息屏自动关闭（默认开启）**：按电源键主动锁屏即自动关闭常亮；关闭此项可在解锁后保持启用状态并恢复常亮
  - **亮度模式**：默认保持正常亮度（Bright）；可选「允许屏幕变暗（省电）」（Dim），闲置时自动降暗但不熄屏
  - **定时自动关闭**：默认常开直到手动关闭，可选 `5 / 15 / 30 / 60 / 120 分钟`
  - **低电量保护**：可选在未充电且电量低于 `10% / 15% / 20% / 30%` 时自动关闭常亮
  - **中英双语**：支持跟随系统语言及应用内即时切换（浅色/深色主题自动适配）
- **适配范围**
  - **Android 11 – 16**（`minSdk 30` / `targetSdk 35`，兼容 Android 16）
  - 针对 **MIUI / HyperOS**、**ColorOS** 与 **原生 Android** 优化了保活引导与系统设置跳转

---

## 常亮引擎与保活方案（单 APK 可自由组合）

| 类别 | 机制 | 原理与特点 |
|---|---|---|
| **免 Root 常亮** | 前台服务 + WakeLock（默认） | `specialUse` 前台服务 + `SCREEN_BRIGHT_WAKE_LOCK` / `SCREEN_DIM_WAKE_LOCK` + 静默通知 |
| **免 Root 常亮** | 系统息屏时间覆盖 | 通过 `WRITE_SETTINGS` 临时将 `screen_off_timeout` 设为极长值，关闭或重启后自动恢复原值 |
| **免 Root 常亮** | 1×1 透明悬浮窗 | `TYPE_APPLICATION_OVERLAY` + `FLAG_KEEP_SCREEN_ON`，不可触摸、零遮挡，辅助防系统强制息屏 |
| **免 Root 保活** | 系统白名单与 OEM 跳转 | 一键请求忽略电池优化，直达 MIUI/HyperOS 与 ColorOS 自启动及省电策略页 |
| **免 Root 保活** | 轻量看门狗 | Alarm + JobScheduler 低频巡检恢复；**关闭常亮时零唤醒** |
| **免 Root 保活** | 最近任务隐藏 / 零事件无障碍 | 可选从最近任务列表隐藏；可选零事件 `AccessibilityService`（默认关闭，不监听任何界面内容） |
| **Root 增强** | KernelSU / Magisk | 一键配置 Doze 白名单与 AppOps 权限；写入 `oom_score_adj = -800`；无 `WRITE_SETTINGS` 时直接通过 Root 读写息屏超时 |
| **LSPosed 0-RAM** | `PowerManagerService` 系统 Hook | 基于 **Modern Xposed API 102**，直接 Hook `system_server`，支持 Bright / Dim 双模式与手动息屏即时检测同步；App 进程被杀或退出后依然生效（**0 KB RAM**） |
| **LSPosed 防杀** | 系统级防杀 / 防冻结 Hook | 仅针对本包名 `com.alwayson.screen`，拦截 `CachedAppOptimizer` 冻结、`killBackgroundProcesses`、MIUI `ProcessKiller` 及 ColorOS `Hans` 冻结 |

---

## LSPosed 模块使用说明

本应用同时是一个标准的 **Modern Xposed API 102** 模块（需配合支持 API 102 的 LSPosed，如 LSPosed v2.2.0+，支持 `autoHotReload=true` 免重启热更新）：

1. 安装 APK 后，在 **LSPosed Manager** 中启用 `AlwaysOn（屏幕常亮）`。
2. 勾选作用域：**系统框架（`system` / `android`）**（亦可在应用内点击「申请系统作用域」快捷授权）。
3. 重启设备（后续升级本模块支持热重载，通常无需重启）。
4. 进入应用，点击「**一键启用纯 LSPosed 零内存模式**」，即可关闭前台服务与常驻通知，由 `system_server` 直接接管常亮；按下电源键手动息屏时，系统会自动解除常亮并同步刷新磁贴与小组件状态。

---

## 权限说明

应用所有权限均为按需声明，绝不联网、无统计 SDK、不收集任何用户数据：

- `WAKE_LOCK` / `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_SPECIAL_USE`：非 Root 模式下保持屏幕唤醒
- `POST_NOTIFICATIONS`：Android 13+ 显示前台服务静默通知
- `WRITE_SETTINGS`（可选）：修改与恢复系统自动息屏超时
- `SYSTEM_ALERT_WINDOW`（可选）：启用 1×1 透明常亮悬浮窗
- `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`（可选）：申请电池优化白名单
- `RECEIVE_BOOT_COMPLETED`：开机或更新后检查并恢复未复原的系统超时设置
- `BIND_ACCESSIBILITY_SERVICE`（可选，默认关闭）：仅作零事件进程保活，不读取任何屏幕或输入事件

---

## 项目结构

```text
app/src/main/
├── AndroidManifest.xml
├── resources/META-INF/xposed/
│   ├── module.prop                        # Modern Xposed API 102 配置（含 autoHotReload=true）
│   ├── java_init.list                     # Xposed 入口类声明
│   └── scope.list                         # 推荐作用域（system）
└── java/com/alwayson/screen/
    ├── AlwaysOnApp.kt                     # Application 入口与 XposedService 初始化
    ├── core/
    │   ├── AlwaysOnController.kt          # 核心状态机与四通道同步调度
    │   ├── PrefsStore.kt                  # 持久化配置与 Xposed 通信键定义
    │   ├── XposedBridgeManager.kt         # XposedService 连接与 RemotePreferences 同步
    │   ├── SystemTimeoutHelper.kt         # screen_off_timeout 读写与原值恢复
    │   ├── WatchdogScheduler.kt           # 定时关闭与低频看门狗调度
    │   ├── RootHelper.kt                  # KernelSU/Magisk 命令封装与 OOM 保护
    │   ├── OemHelper.kt                   # MIUI/HyperOS/ColorOS 识别与设置页跳转
    │   └── LocaleHelper.kt                # 中英双语切换支持
    ├── service/
    │   ├── KeepAliveService.kt            # specialUse 前台服务（WakeLock + 1×1 浮窗 + 息屏/低电监听）
    │   ├── AlwaysOnTileService.kt         # 下拉快捷磁贴服务
    │   ├── WatchdogJobService.kt          # JobScheduler 恢复任务
    │   └── KeepAliveAccessibilityService.kt # 可选零事件无障碍保活服务
    ├── receiver/
    │   ├── AlwaysOnActionReceiver.kt      # 内部开关、定时到期与看门狗广播
    │   ├── SystemScreenOffReceiver.kt     # system_server 手动息屏同步接收器（DEVICE_POWER 权限保护）
    │   └── BootReceiver.kt                # 开机/更新状态清理与超时恢复
    ├── widget/
    │   ├── BaseAlwaysOnWidgetProvider.kt  # 桌面小组件基类与刷新逻辑
    │   ├── AlwaysOnWidgetSmall.kt         # 1×1 极简开关小组件
    │   └── AlwaysOnWidgetWide.kt          # 2×1 状态卡片小组件
    ├── ui/
    │   ├── MainActivity.kt                # 主界面与全量引擎配置页
    │   └── ShortcutTrampolineActivity.kt  # 无界面透明中转页（响应桌面长按快捷方式）
    └── xposed/
        ├── AlwaysOnXposedEntry.kt         # 原生 XposedModule（支持 API 102 热重载）
        ├── PowerManagerHook.kt            # PowerManagerService 常亮/变暗/手动息屏 Hook
        └── AntiKillHook.kt                # 仅保护本应用的系统防杀/防冻结 Hook
```

---

## 本地构建

### 环境要求

- **JDK 17+**
- **Android SDK**（`compileSdk 35`）
- **Gradle 8.13**（仓库内置 Gradle Wrapper，AGP `8.13.1` / Kotlin `2.2.0`）

### 构建命令

```bash
# 构建 Debug APK
./gradlew assembleDebug

# 构建 Release APK（开启 R8 压缩与资源裁剪，约 177 KB）
./gradlew assembleRelease
```

构建产物位置：
- Debug：`app/build/outputs/apk/debug/app-debug.apk`
- Release：`app/build/outputs/apk/release/app-release.apk`

> **说明**：`app/build.gradle.kts` 中已关闭 `check*AarMetadata` 任务，用于兼容 `io.github.libxposed:service:102.0.0` AAR 元数据中声明的 `minCompileSdk=37`（实际仅使用 API ≤ 27）。Release 默认复用 debug 签名便于直接测试安装，正式分发前请在 `signingConfigs` 中替换为自己的签名证书。
