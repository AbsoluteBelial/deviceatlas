# 功耗采样

在 Windows PowerShell 中运行 `scripts/power-bench.ps1`。安装 Android SDK Platform Tools，连接已开启 USB 调试的测试设备并授权 ADB。脚本读取系统统计，前台采样要求屏幕解锁且应用可见，后台采样要求应用进程存活。

```powershell
.\scripts\power-bench.ps1 -Phase both -DurationSeconds 60
```

默认目标为侧载包 `com.atlas.deviceinfo`。测量 Play 包时传入 `-PackageName io.github.absolutebelial.deviceatlas`。多台设备连接时用 `-Serial` 选择目标设备。

采样明细和汇总默认保存在本地 `diagnostics/power-bench/`。共享结果前检查并移除设备标识、精确时间、网络标识及其他可关联个人的数据。
