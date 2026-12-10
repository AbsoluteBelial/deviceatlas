# DeviceAtlas

DeviceAtlas 是一个面向 Android 的设备诊断工具，在 OnePlus 12 上开发。它用 Jetpack Compose 展示硬件、系统、温度、电池和网络状态。需要 Android 10（API 29）或更新版本，当前打包目标架构为 ARM64。可在设置中切换简体中文、繁體中文、English、日本語、한국어和 Español。

## 功能

- 查看处理器频率和负载、GPU、内存和 ZRAM、存储、电池状态及传感器信息。
- 查看温度曲线、充放电功率和可用的 GPU 降频数据。
- 检查 Wi-Fi 和蜂窝网络参数，并测量公网 IP、DNS、TCP 延迟和抖动。
- 生成本地 Markdown 诊断报告，支持复制或用 Android 分享菜单发送。

## 权限模式

| 模式 | 所需权限 | 读取范围 |
| --- | --- | --- |
| 标准（免 Root） | Android 公开 API | 查看型号、系统、内存、电池等可用指标。网络名称和设备位置受 Android 授权限制。 |
| Shizuku（免 Root） | 安装并启动 Shizuku，再在 DeviceAtlas 内授权 | 通过 Shizuku 读取系统 Shell 有权访问的硬件和系统指标。 |
| Root | 已具备 Root 的设备，且用户授予 DeviceAtlas `su` 权限 | 读取更多内核、温度、供电和硬件指标，范围取决于设备及系统。 |

Play 版默认使用标准模式。侧载版可使用自动选择模式。两版都可以手动选择诊断模式，设备或授权不支持的指标会显示为不可用。

## 构建与测试

使用 JDK 17 和 Android SDK Platform 36。将 `JAVA_HOME` 和 `ANDROID_HOME` 指向本机安装目录，或让 Android Studio 管理项目的 JDK 和 SDK。首次运行 Gradle Wrapper 会下载构建工具和依赖。

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

Debug APK 输出到 `app/build/outputs/apk/debug/`，由 Android 构建工具使用本地调试密钥签名。默认侧载构建使用 `com.atlas.deviceinfo`。Play 构建使用 `-PatlasDistribution=play`，应用 ID 为 `io.github.absolutebelial.deviceatlas`，需要独立的 Play 上传密钥。签名参数、AAB 验证和打包命令见 [Google Play 发版指南](docs/play-store/release.md)。功耗采样见 [测试说明](docs/qa/README.md)。

## 隐私

诊断数据主要用于本机显示和生成用户主动请求的报告。Play 版在用户确认检测后查询第三方 IP 服务并发起网络质量探测。侧载版进入网络页时可自动发起网络检测。Play 版使用前台定位权限，设备坐标在本机显示，用户选择地图操作时才交给地图应用。侧载版还可通过系统地理编码器查询位置名称。

报告默认遮盖公网 IP，并将设备坐标舍入至小数点后两位。设备型号、城市和运营商仍可能出现在报告中，请在分享前检查内容。Play 版数据处理细节见 [公开隐私政策](https://absolutebelial.github.io/io.github.absolutebelial.deviceatlas/privacy-policy.html)。

## 许可协议

DeviceAtlas 源码采用 [Apache License 2.0](LICENSE)。第三方组件的许可说明见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
