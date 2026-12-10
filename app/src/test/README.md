# DeviceAtlas 单元测试说明（`app/src/test`）

## 运行方式

配置 JDK 17 和 Android SDK 36，见[构建说明](../../../README.md#构建与测试)。

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

## 测试覆盖范围

| 测试类 | 覆盖模块 | 生产代码对接方式 |
|---|---|---|
| `TelemetrySectionsAndKvTest` | `===SECTION:...===` 分帧、KV 解析、边界字符与前导噪声过滤 | `TelemetryParserAdapter` 直接调用生产解析函数 |
| `ThermalAndGpuParserTest` | 温区毫度/摄氏度换算、5..115°C 边界过滤、语义去重、降序 Top 10、GPU 频点/降频、SM8650 簇标签 | 直接调用生产解析函数 |
| `AppOpsAndTopProcsParserTest` | 系统 AppOps 解析/排序/25 条上限；`TOP_PROCS` 热点进程解析与异常行过滤 | 直接调用生产解析函数 |
| `CpuBatteryStorageFixtureTest` | CPU 8 核频点与 `/proc/stat` 两次采样差分负载、电池 μA/mA & μV/mV 归一化与实时功率、ZRAM 压缩比、`df -k` 分区映射去重、UFS 调度器 | 基于合成样本验证解析契约 |
| `PublicContractsAndExporterTest` | `IpGeoClient.haversineKm`、`PreferredPrivilege.fromKey`、6 国语言 `ReportExporter.toMarkdown`、`ThermalDiagState` 数据契约 | 直接调用公开生产 API |
| `data/parse/TelemetryParseTest` | 研发/产品研发共用的 Section/KV/Process 解析回归用例 | 直接调用生产解析函数 |
| `data/ReportExporterTest` | 6 语言默认脱敏（坐标 2 位小数、IP 打码）与显式关闭脱敏校验 | 直接调用 `ReportExporter.toMarkdown` |

## 解析器对接

测试适配层负责加载样本并调用 `data/parse/` 的生产函数。发版脚本运行 `:app:testReleaseUnitTest`。新增用例还覆盖遥测调用超时、前台取消和不同固件的电池数据单位。

## 合成测试样本（`app/src/test/resources/fixtures/`）

- `synthetic_sm8650_dynamic.txt` / `synthetic_sm8650_static.txt`：覆盖 SM8650 的处理器簇、GPU 功耗等级、ZRAM、电池单位及重复挂载路径。
- `dynamic_root_pjd110.txt`：合成扩展 Root 动态样本（覆盖满 10 温区与 `charge_guard=1`）。
- `dynamic_shizuku_pjd110.txt`：模拟 Shizuku Binder `readFastDynamic` 的输出（含部分受限字段 `-1`/`-` 与 GPU 降频状态）。
- `static_root_pjd110.txt`：合成静态采集样本（`DF` / `UFS` / `NET` / `DISPLAY` / `SYSROOT` / `MODULES` / `APPOPS`）。
- `edge_cases.txt`：畸形输入、超界温度、非法数字、孤立 AppOps、截断进程行等边界用例。
