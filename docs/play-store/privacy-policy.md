# DeviceAtlas 隐私政策

- **生效日期**　{{EFFECTIVE_DATE}}
- **开发者**　{{DEVELOPER_NAME}}
- **联系邮箱**　{{CONTACT_EMAIL}}

本政策适用于 Google Play 分发的 DeviceAtlas。应用提供只读的 Android 设备诊断。我们没有用于接收诊断数据的开发者服务器。应用无需注册账号，未集成广告、分析或应用内崩溃上报服务。

## 本机诊断与前台定位

应用在设备上读取并显示可用的硬件和系统信息，包括型号、系统版本、处理器、内存、存储、温度、电池、传感器和网络状态。标准模式无需 Root 或 Shizuku。若你选择使用设备已有的额外权限并授权，应用可能读取更多系统和硬件指标。这些诊断数据用于本机显示和生成你主动请求的报告。

你可以在网络与定位页选择授予前台定位权限。应用会读取 Android 提供的最近一次可用位置，按系统授权和可用性显示大致或精确坐标及精度等信息。定位权限也可能影响 Android 是否提供 Wi‑Fi 名称等诊断项目。设备坐标在本机显示和比较。应用没有后台定位，也不通过在线服务把设备坐标转换为街道地址。若你点击「在地图中打开」，应用会将当前坐标交给 Android 打开的地图应用，后续处理适用该地图应用的隐私政策。

## 公网 IP 和连接质量检测

你在网络与定位页确认开始检测后，应用发起第三方公网 IP 查询和连接质量测量。查询服务可看到请求的公网 IP、应用版本和常规请求元数据，主查询还包含用于返回本地化结果的语言参数。结果可能包括公网 IPv4 或 IPv6、大致地理区域、网络运营商和时区。应用使用 HTTPS 与 ipwho.is、ipinfo.io、api.ip.sb 和 api6.ipify.org 交换查询数据。

网络质量检测也会调用系统的 DNS 解析器查询 www.gstatic.com，并对解析端点和 1.1.1.1 发起 TCP/443 连接以测量时延和连接成功率。DNS 解析器或远端服务可以看到相关的查询或连接信息，包括适用的来源 IP。检测不会上传设备定位坐标、Wi‑Fi 名称、硬件诊断报告或其他本机诊断内容。各第三方按照其自身条款和隐私政策处理请求及可能的日志。

## 报告、保留和删除

报告在本机生成。默认脱敏会遮盖公网 IP，并将设备坐标舍入到小数点后两位。报告仍可包含城市、运营商、设备型号及诊断结果。你可以在复制或通过 Android 分享菜单发送前检查内容。剪贴板、你选定的接收应用及其转发服务可能保留副本，需要在那里管理。

应用在运行期间将诊断和检测结果保留在内存中，并在本机保存语言、外观和模式等偏好设置。清除应用数据或卸载可以清除应用本机保存的信息。已发出的第三方请求及外部副本适用对应服务的保留和删除规则。隐私问题可联系 {{CONTACT_EMAIL}}。本页会随处理方式变化更新生效日期。

---

# DeviceAtlas Privacy Policy

- **Effective date**　{{EFFECTIVE_DATE}}
- **Developer**　{{DEVELOPER_NAME}}
- **Contact email**　{{CONTACT_EMAIL}}

This policy applies to DeviceAtlas distributed through Google Play. DeviceAtlas provides read-only Android diagnostics. We do not operate a server that receives diagnostic data. The app requires no account and includes no advertising, analytics, or in-app crash reporting service.

## On-device diagnostics and foreground location

DeviceAtlas reads and displays available hardware and system information on your device, including its model, system version, processor, memory, storage, temperature, battery, sensors, and network status. Standard mode works without root or Shizuku. If you select and grant an additional access method already available on your device, the app may read more system and hardware metrics. These diagnostics are used for on-device display and to generate reports you request.

You can grant foreground location permission on the Network & Location screen. The app reads the latest available location from Android and displays approximate or precise coordinates and associated details such as accuracy, depending on your permission and device availability. Location permission can also affect whether Android makes Wi‑Fi names available for diagnostics. Device coordinates are displayed and compared on your device. The app has no background location access and does not use an online service to turn device coordinates into street addresses. If you select “Open in Maps,” the app passes the current coordinates to the map app opened by Android. That app’s privacy policy governs further handling.

## Public IP and connection quality tests

After you confirm a test on the Network & Location screen, DeviceAtlas contacts third-party public IP services and connection test endpoints. Lookup services can see your request’s public IP address, app version, and ordinary request metadata. The primary lookup also receives a language setting for localized results. Results may include a public IPv4 or IPv6 address, approximate region, network provider, and time zone. The app uses HTTPS for lookups with ipwho.is, ipinfo.io, api.ip.sb, and api6.ipify.org.

The connection test also uses the system DNS resolver to look up www.gstatic.com and opens TCP connections on port 443 to the resolved endpoint and 1.1.1.1 to measure latency and connection success. DNS resolvers and remote services can see relevant query or connection metadata, including the source IP where applicable. The test does not upload your device’s location coordinates, Wi‑Fi names, hardware report, or other local diagnostic content. Each provider handles requests and any logs under its own terms and privacy policy.

## Reports, retention, and deletion

Reports are generated on your device. By default, the report masks public IP addresses and rounds device coordinates to two decimal places. It may still include the city, network provider, device model, and diagnostic readings. Review the report before copying it or sending it through the Android share sheet. The clipboard, the app you select, and its delivery services may keep copies that you can manage with them.

Diagnostic and test results are kept in app memory while it runs. Preferences such as language, appearance, and mode are stored on your device. Clearing app data or uninstalling clears data stored by DeviceAtlas on your device. The relevant services’ retention and deletion practices apply to third-party requests and external copies. For privacy questions, contact {{CONTACT_EMAIL}}. The effective date on this page will be updated when our handling practices change.
