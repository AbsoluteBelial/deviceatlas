# DeviceAtlas 商店素材清单

按 Play 正式构建取材。主语言可设为简体中文，同时添加英语（美国）本地化。两套截图使用对应语言的应用界面，保持画面、页序和尺寸一致。[创建商店详情](https://support.google.com/googleplay/android-developer/answer/9859152) · [图片规格](https://support.google.com/googleplay/android-developer/answer/9866151)

| 素材 | 交付规格 | 内容 |
| --- | --- | --- |
| 应用图标 | 512 × 512 px，32 位 PNG，最大 1,024 KB | 从现有启动图标设计导出清晰的店铺图标，边缘留出裁切空间。 |
| 置顶大图 | 1024 × 500 px，JPEG 或无透明通道的 24 位 PNG | 沿用应用配色，展示设备状态仪表和温度曲线。主元素放在中间，四周留空。 |
| 手机截图 | 2–8 张，PNG 或 JPEG，每张 ≤ 8 MB，边长 320–3840 px。建议 1080 × 1920 px，9:16。 | 建议 5 张，页面顺序见下。每张可填一段简短的本地化替代文字。 |
| 商店文字 | 名称 ≤ 30 字符，简短简介 ≤ 80 字符，完整说明 ≤ 4000 字符 | 使用下方草稿。在 Console 复查计数和预览。 |
| 联系方式和隐私政策 | 可接收支持邮件的邮箱，公开 HTTPS 隐私页 | 邮箱、开发者名称和隐私页保持一致。 |

### 手机截图顺序

| 顺序 | 页面 | 画面要点 |
| --- | --- | --- |
| 1 | 总览 | 标准模式，主要硬件、温度和电池一屏可见。 |
| 2 | 计算 | CPU 核心、可用 GPU 指标、内存占用。 |
| 3 | 存储与电池 | 存储用量、电量、温度和充放电指标。 |
| 4 | 发热 | 电池温度历史或受支持硬件的温度曲线。 |
| 5 | 网络与定位 | 延迟、抖动、DNS 耗时。实拍前关闭定位或使用经授权的测试环境，处理 IP、SSID 和坐标。 |

截图取自可供审核员使用的标准模式。上传素材前检查状态栏通知、网络名称、公开 IP 和位置坐标。商店文案把 TCP 连接质量与设备报告写成可见功能，避开下载吞吐量、系统提速、安全认证和厂商背书等承诺。

## zh-CN

**名称**　DeviceAtlas

**简短简介**　免 Root 查看 Android 硬件、电池、发热和网络状态，生成默认脱敏的诊断报告。

**完整说明**

DeviceAtlas 把 Android 手机的硬件、温度、电池、存储和网络信息汇集在一个只读面板中。标准模式免 Root，打开应用即可查看设备提供的基础指标。

- **硬件与系统**　查看处理器、内存、存储、屏幕、镜头规格、传感器和 Android 系统信息。
- **电池与发热**　查看电量、温度、充放电状态和前台温度趋势。可用读数因机型和系统版本而异。
- **网络质量**　按需查看公网 IP 和大致归属地，测量 DNS 耗时、TCP 连接延迟与抖动。开启前台定位后，可查看 Android 提供的最近位置。
- **诊断报告**　在本机生成报告，按需复制或分享。报告默认遮盖公网 IP，并降低坐标精度。

无需注册账号。适用于兼容的 Android 10 及以上 64 位 ARM 手机。

## en-US

**App name**　DeviceAtlas

**Short description**　Read-only Android hardware, battery, heat and network checks. No root needed.

**Full description**

DeviceAtlas brings Android hardware, temperature, battery, storage, and network readings together in a read-only dashboard. Standard mode works without root. Open the app to see the basic metrics available on your device.

- **Hardware and system** — Check processor, memory, storage, display, camera specifications, sensors, and Android system details.
- **Battery and temperature** — View charge level, temperature, charging status, and temperature trends while the app is open. Readings vary by device and Android version.
- **Network quality** — Check your public IP and its approximate region on demand. Measure DNS timing, TCP connection latency, and jitter. With foreground location permission, view the latest available location from Android.
- **Diagnostic reports** — Generate a report on your device and copy or share it when you choose. Reports mask public IP addresses and reduce coordinate precision by default.

No account is required. Compatible with supported 64-bit ARM phones running Android 10 and later.
