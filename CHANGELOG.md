# 更新日志（CHANGELOG）

本项目变更记录遵循 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/) 约定，版本号遵循语义化版本（SemVer）。

---

## [2.2.0] - 规划发布中（versionCode 5）

> 本版本围绕 **提性能、降发热、保安全、强测试、稳发版** 五大目标推进，由架构性能、产品交互、测试发版三条线并行落地后统一合入。

### 新增（Added）
- **「发热诊断」视图**：支持 2 s 周期采样、保留 5/15 分钟历史曲线（带温度阈值色带与前后台切换断档标记 `gapBefore`）、实时整机充放电功率（W）、GPU 降频状态与 Top 5 热点进程。
- **统一空态与授权引导组件**：标准模式或权限受限场景下提供明确原因说明、一键发起 Root/Shizuku/系统权限授权或跳转设置入口。
- **报告导出隐私脱敏**：支持脱敏开关（GNSS 坐标保留 2 位小数、公网 IP 打码），复制报告至剪贴板时自动附加 `ClipDescription.EXTRA_IS_SENSITIVE` 敏感标记。
- **自动化测试与验收体系**：
  - 新增 `app/src/test/**` JUnit 单元测试套件与合成遥测样本（覆盖 CPU、GPU、内存/ZRAM、温控、电池、存储分区、AppOps 与边界异常）。
  - 新增 `scripts/power-bench.ps1` 自动化前后台 60 s 功耗验收脚本（采集 App CPU、Root shell CPU、壳温、内存与 `dumpsys batterystats` 并输出结构化 CSV）。
- **标准化发版流水线**：新增 `scripts/release.ps1`，从 `app/build.gradle.kts` 单一来源读取版本号，自动执行单测、Release 构建、保护 `v2.1.0` 基线包不被覆盖、生成 `.sha256` 校验文件、校验证书指纹与 v2/v3 签名、检查包体瘦身项并输出 `--user 0` 安全安装命令。
- **统一调试日志 `AtlasLog`**：Debug 构建通过 `Atlas` 标签输出采集通道与耗时打点，Release 构建由 R8 `-assumenosideeffects` 自动剥离。

### 优化与变更（Changed）
- **生命周期驱动采集与分级节流**：界面退至后台后停止周期采集（后台采集归零）；前台按页面分级节流（概览/计算 2 s、存储电量 5 s、网络地理/系统页进入时采一次），省电模式或高温下自动降频。
- **Root / Shizuku 通道稳定性**：为常驻 Root shell 与 Shizuku 调用增加约 3 s 超时与自动销毁重建机制；首次 Root 探测移出采集路径；`refreshAll()` 增加并发去重、网络测速增加冷却、`pgrep` 结果缓存、进程 Top 降频为 30 s 且仅在相关页面采集。
- **状态流与页面模块化拆分**：拆分大 `DeviceSnapshot` 为动态/静态/网络/审计/发热诊断独立 StateFlow，历史改用环形缓冲，拆分原 1096 行 `AtlasApp.kt` 减少无谓全量重组。
- **交互与视觉精进**：精简顶栏操作（复制/分享收进导出菜单、语言移入设置）、启动窗口背景跟随系统浅/深色模式、支持 Material You 动态取色，并完成无障碍检查。
- **构建瘦身与 R8 收紧**：
  - 移除过宽的 `-keep class com.atlas.deviceinfo.model.** { *; }`，仅精准保留枚举名称、Shizuku AIDL 接口与 `ShizukuTelemetryService` 反射入口；
  - 开启 `abiFilters("arm64-v8a")` 移除 `armeabi-v7a` / `x86` / `x86_64` 原生库；
  - 打包排除 `DebugProbesKt.bin`、`kotlin-tooling-metadata.json` 等调试与冗余元数据，关闭 `dependenciesInfo`。
- **隐私边界收紧**：GNSS 使用 Android 授权的定位数据及系统模拟位置标记。

### 安全与工程化（Security）
- **签名密钥外置与 v3 签名**：密钥保存在仓库外，通过本机 Gradle 配置或环境变量提供签名参数。APK 使用 v2 和 v3 签名。
- 引入 Git 版本控制、`.gitignore` 与 Gradle Wrapper，实现可复现构建。

---

## [2.1.0] - 2026-12-09（交接基线，versionCode 4）

> 基线安装包：`dist/DeviceAtlas-v2.1.0-release.apk`（2,131,280 bytes / 2.03 MB，仅 v2 签名，保留归档绝不覆盖）

### 主要特性
- **6 国语言全栈本地化**：支持简体中文、繁體中文、English、日本語、한국어、Español 一键切换，消除数据层硬编码。
- **网络类型与质量深度解析**：多点 TCP/443 RTT、抖动、DNS 解析耗时、丢包率与 S/A/B/C/D 综合评分；识别机房/家宽/移动/教育出口 IP 类型、IPv4/IPv6 双栈与时区一致性；支持 Wi-Fi 4/5/6/6E/7 与频段带宽解析。
- **Obsidian Minimal UI**：青色渐变 Hero 主卡、5 指标网络质量仪表条与页面过渡动画。
- **三模高速引擎与权限审计**：常驻单管道 Root shell、官方 Shizuku Binder UserService 与标准 Android API 兜底，内置本机调用审计与系统 AppOps 监控。

### 交接体检记录的已知基线问题（已纳入 v2.2.0 治理）
- 退至后台后 1.8 s 轮询未停止（实测后台 30 s 仍消耗约 0.41 s App CPU，另含常驻 root shell 周期脚本开销）。
- 常驻 Root shell `readLine()` 缺少超时保护，授权挂起或命令卡死可能阻塞后续采集。
- 缺少自动化单测、功耗对比验收脚本与发布校验流程；APK 包含 4 种 ABI 与调试元数据。

---

## 历史归档版本
- **v2.0.0**（2026-12-09）：引入网络质量与多模块全景监控能力，基线归档包 `dist/DeviceAtlas-v2.0.0-release.apk`（1,947,000 bytes）。
- **v1.0.1**（2026-12-09）：修复 Root 通道阻塞卡死等问题，基线归档包 `dist/DeviceAtlas-v1.0.1-release.apk`（1,815,700 bytes）。
- **v1.0.0**（2026-12-09）：首个 OnePlus 12 原生设备全景监控发行版，基线归档包 `dist/DeviceAtlas-v1.0.0-release.apk`（1,815,696 bytes）。
